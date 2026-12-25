package com.shieldstream.tv.home

import android.content.Context
import org.json.JSONObject
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.security.SecureRandom
import java.util.Collections
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Gestor temporal de IPTV en la red local. No usa nube ni cuentas:
 * la web solo acepta cambios con el PIN efímero mostrado en el televisor.
 */
internal class LocalIptvWebManager(context: Context) {
    data class Session(val url: String, val pin: String)
    data class Config(val pin: String, val server: String, val username: String, val password: String, val playlistUrl: String, val playlistContent: String)

    private val appContext = context.applicationContext
    private val running = AtomicBoolean(false)
    @Volatile private var socket: ServerSocket? = null
    @Volatile private var pending: Config? = null
    @Volatile private var activePin: String? = null

    @Synchronized
    fun start(): Session {
        stop()
        val pin = (100000 + SecureRandom().nextInt(900000)).toString()
        val server = ServerSocket(0)
        server.reuseAddress = true
        // Puerto efímero para evitar colisiones con otras aplicaciones.
        val port = server.localPort
        val address = localAddress() ?: run { server.close(); error("Conecta el televisor a una red Wi-Fi para usar la gestión web.") }
        socket = server
        activePin = pin
        pending = null
        running.set(true)
        Thread({ serve(server, pin) }, "Dplus-IPTV-Web").apply { isDaemon = true; start() }
        return Session("http://$address:$port/", pin)
    }

    fun takePending(): Config? = synchronized(this) {
        val value = pending
        pending = null
        value
    }

    @Synchronized
    fun stop() {
        running.set(false)
        activePin = null
        pending = null
        runCatching { socket?.close() }
        socket = null
    }

    private fun serve(server: ServerSocket, pin: String) {
        while (running.get()) {
            val client = try { server.accept() } catch (_: Exception) { break }
            Thread({ handle(client, pin) }, "Dplus-IPTV-Request").apply { isDaemon = true; start() }
        }
    }

    private fun handle(client: Socket, pin: String) {
        client.use { socket ->
            try {
                socket.soTimeout = 5000
                val input = socket.getInputStream()
                val headerBytes = ArrayList<Byte>()
                var marker = 0
                while (headerBytes.size < 16384 && marker < 4) {
                    val b = input.read()
                    if (b < 0) return
                    headerBytes.add(b.toByte())
                    marker = when {
                        marker == 0 && b == 13 -> 1
                        marker == 1 && b == 10 -> 2
                        marker == 2 && b == 13 -> 3
                        marker == 3 && b == 10 -> 4
                        b == 13 -> 1
                        else -> 0
                    }
                }
                val headers = headerBytes.toByteArray().toString(Charsets.ISO_8859_1)
                val first = headers.lineSequence().firstOrNull().orEmpty()
                val method = first.substringBefore(' ')
                val path = first.split(' ').getOrNull(1).orEmpty()
                val length = headers.lineSequence().firstOrNull { it.startsWith("Content-Length:", true) }
                    ?.substringAfter(':')?.trim()?.toIntOrNull()?.coerceIn(0, 5 * 1024 * 1024) ?: 0
                val body = ByteArray(length)
                var offset = 0
                while (offset < length) {
                    val count = input.read(body, offset, length - offset)
                    if (count < 0) break
                    offset += count
                }
                when {
                    method == "GET" && path == "/" -> respond(socket, 200, "text/html; charset=utf-8", page(pin))
                    method == "POST" && path == "/config" -> {
                        val json = JSONObject(body.toString(Charsets.UTF_8))
                        val submittedPin = json.optString("pin")
                        if (submittedPin != pin || activePin != pin) {
                            respond(socket, 403, "application/json", """{"ok":false,"error":"PIN incorrecto"}""")
                        } else {
                            val config = Config(
                                pin = pin,
                                server = json.optString("server").trim(),
                                username = json.optString("username").trim(),
                                password = json.optString("password"),
                                playlistUrl = json.optString("playlistUrl").trim(),
                                playlistContent = json.optString("playlistContent"),
                            )
                            if (config.playlistUrl.isBlank() && config.playlistContent.isBlank() && (config.server.isBlank() || config.username.isBlank() || config.password.isBlank())) {
                                respond(socket, 400, "application/json", """{"ok":false,"error":"Completa Xtream o una URL M3U"}""")
                            } else {
                                synchronized(this) { pending = config }
                                respond(socket, 200, "application/json", """{"ok":true,"message":"Datos enviados al televisor. Ya puedes cerrar esta página."}""")
                            }
                        }
                    }
                    else -> respond(socket, 404, "text/plain", "No encontrado")
                }
            } catch (_: Exception) {
                runCatching { respond(socket, 400, "text/plain", "Solicitud no válida") }
            }
        }
    }

    private fun respond(socket: Socket, status: Int, type: String, body: String) {
        val bytes = body.toByteArray(Charsets.UTF_8)
        val reason = if (status == 200) "OK" else if (status == 403) "Forbidden" else if (status == 404) "Not Found" else "Bad Request"
        val header = "HTTP/1.1 $status $reason\r\nContent-Type: $type\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\nCache-Control: no-store\r\nAccess-Control-Allow-Origin: *\r\n\r\n"
        socket.getOutputStream().apply { write(header.toByteArray(Charsets.ISO_8859_1)); write(bytes); flush() }
    }

    private fun localAddress(): String? = runCatching {
        Collections.list(NetworkInterface.getNetworkInterfaces()).asSequence()
            .filter { it.isUp && !it.isLoopback }
            // Prioriza Wi-Fi/Ethernet frente a interfaces VPN (tun), para que el móvil
            // pueda abrir la página aunque NordVPN esté instalado en el Fire TV.
            .sortedBy { network ->
                when {
                    network.name.startsWith("wlan", ignoreCase = true) -> 0
                    network.name.startsWith("eth", ignoreCase = true) -> 1
                    network.name.startsWith("en", ignoreCase = true) -> 2
                    else -> 3
                }
            }
            .flatMap { Collections.list(it.inetAddresses).asSequence() }
            .filterIsInstance<Inet4Address>()
            .firstOrNull { address ->
                val ip = address.hostAddress
                !address.isLoopbackAddress &&
                    (ip.startsWith("192.168.") || ip.startsWith("10.") ||
                        ip.matches(Regex("172.(1[6-9]|2[0-9]|3[01]).[0-9]{1,3}.[0-9]{1,3}")))
            }
            ?.hostAddress
    }.getOrNull()

    private fun page(pin: String) = """
<!doctype html><html lang="es"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>D+ · Gestión IPTV</title><style>
*{box-sizing:border-box}body{margin:0;background:#07110f;color:#eef8f4;font:16px system-ui;padding:24px}
main{max-width:560px;margin:auto;background:#12201d;border:1px solid #285247;border-radius:20px;padding:24px}
h1{margin-top:0;color:#48d6b0}p{color:#b4c9c1}label{display:block;margin:16px 0 6px}
input{width:100%;padding:13px;border-radius:10px;border:1px solid #42665c;background:#091512;color:white;font-size:16px}
button{margin-top:20px;width:100%;padding:15px;border:0;border-radius:12px;background:#48d6b0;color:#07110f;font-weight:800;font-size:16px}
small{color:#9bb6ac}.split{border-top:1px solid #315148;margin-top:22px;padding-top:12px}
</style><main><h1>D+ · Gestión IPTV</h1><p>Conectado directamente al televisor en tu red local. No se envían datos a servidores externos.</p>
<p><b>PIN de esta sesión: $pin</b></p><form id="f">
<label>PIN</label><input name="pin" value="$pin" inputmode="numeric" maxlength="6" required>
<div class="split"><b>Acceso Xtream</b><label>Servidor (URL)</label><input name="server" placeholder="http://servidor:puerto">
<label>Usuario</label><input name="username" autocomplete="username">
<label>Contraseña</label><input name="password" type="password" autocomplete="current-password"></div>
<div class="split"><b>O lista M3U</b><label>URL M3U</label><input name="playlistUrl" placeholder="https://.../lista.m3u"><label>O subir archivo M3U</label><input id="file" type="file" accept=".m3u,.m3u8,audio/x-mpegurl,text/plain"></div>
<button>Enviar al televisor</button><p id="msg" aria-live="polite"></p><small>La configuración solo se aplica cuando el televisor la recibe. Mantén esta pantalla abierta hasta confirmar el envío.</small>
</form></main><script>
document.getElementById('f').addEventListener('submit',async e=>{e.preventDefault();let d=Object.fromEntries(new FormData(e.target));let file=document.getElementById('file').files[0];if(file)d.playlistContent=await file.text();let m=document.getElementById('msg');m.textContent='Enviando…';try{let r=await fetch('/config',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify(d)});let j=await r.json();m.textContent=j.message||j.error||'Error';}catch(_){m.textContent='No se pudo contactar con el televisor.'}});
</script></html>
""".trimIndent()
}
