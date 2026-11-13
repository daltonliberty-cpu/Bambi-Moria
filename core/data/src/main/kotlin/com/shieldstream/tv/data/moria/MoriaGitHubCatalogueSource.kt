package com.shieldstream.tv.data.moria

import okhttp3.OkHttpClient
import okhttp3.Request
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.URLEncoder
import java.security.MessageDigest

internal data class MoriaRemoteFile(
    val name: String,
    val sha: String,
    val downloadUrl: String,
    val modifiedAt: String,
    val number: Int? = null,
)

internal data class MoriaRemoteCatalogue(
    val snapshot: MoriaRemoteFile,
    val patches: List<MoriaRemoteFile>,
)

/**
 * Descubre y descarga el catálogo público de Mipal2025.
 *
 * No modifica la base instalada: los métodos de descarga solo producen
 * archivos temporales y verifican el Git blob SHA-1 publicado por GitHub.
 */
internal class MoriaGitHubCatalogueSource(
    private val client: OkHttpClient = OkHttpClient(),
) {
    /** Consulta solo los metadatos de GitHub; no descarga snapshots ni parches. */
    fun remoteFingerprint(): String {
        val contents = getJson("$API/repos/$REPOSITORY/contents").jsonArray

        val snapshots = contents.mapNotNull { item ->
            val file = item.jsonObject
            val name = file["name"]?.jsonPrimitive?.content ?: return@mapNotNull null
            val version = SNAPSHOT.matchEntire(name)?.groupValues?.get(1)
                ?: return@mapNotNull null

            MoriaRemoteFile(
                name = name,
                sha = file.required("sha"),
                downloadUrl = "",
                modifiedAt = "",
            ) to version
        }

        val selected = snapshots.maxWithOrNull { left, right ->
            compareVersions(left.second, right.second)
        } ?: throw IOException("GitHub no publica ningún snapshot Moria .zm3")

        val prefix = "moria_${Regex.escape(selected.second)}\\.up(\\d+)".toRegex()

        val patches = contents.mapNotNull { item ->
            val file = item.jsonObject
            val name = file["name"]?.jsonPrimitive?.content ?: return@mapNotNull null
            val match = prefix.matchEntire(name) ?: return@mapNotNull null

            MoriaRemoteFile(
                name = name,
                sha = file.required("sha"),
                downloadUrl = "",
                modifiedAt = "",
                number = match.groupValues[1].toIntOrNull()
                    ?: throw IOException("Número de parche Moria no válido: $name"),
            )
        }.sortedBy { it.number }

        return buildFingerprint(selected.first, patches)
    }

    internal fun buildFingerprint(
        snapshot: MoriaRemoteFile,
        patches: List<MoriaRemoteFile>,
    ): String = buildString {
        append(snapshot.name)
        append('|')
        append(snapshot.sha)

        patches.sortedBy { it.number }.forEach { patch ->
            append('\n')
            append(patch.name)
            append('|')
            append(patch.sha)
        }
    }
    fun discover(): MoriaRemoteCatalogue {
        val contents = getJson("$API/repos/$REPOSITORY/contents").jsonArray
        val snapshots = contents.mapNotNull { item ->
            val file = item.jsonObject
            val name = file["name"]?.jsonPrimitive?.content ?: return@mapNotNull null
            val match = SNAPSHOT.matchEntire(name) ?: return@mapNotNull null
            MoriaRemoteFile(
                name = name,
                sha = file.required("sha"),
                downloadUrl = file.required("download_url"),
                modifiedAt = "",
            ) to match.groupValues[1]
        }
        val selected = snapshots.maxWithOrNull { left, right ->
            compareVersions(left.second, right.second)
        } ?: throw IOException("GitHub no publica ningún snapshot Moria .zm3")

        val snapshotDate = commitDate(selected.first.name)
        val snapshot = selected.first.copy(modifiedAt = snapshotDate)
        val prefix = "moria_${Regex.escape(selected.second)}\\.up(\\d+)".toRegex()
        val patches = contents.mapNotNull { item ->
            val file = item.jsonObject
            val name = file["name"]?.jsonPrimitive?.content ?: return@mapNotNull null
            val match = prefix.matchEntire(name) ?: return@mapNotNull null
            MoriaRemoteFile(
                name = name,
                sha = file.required("sha"),
                downloadUrl = file.required("download_url"),
                modifiedAt = commitDate(name),
                number = match.groupValues[1].toIntOrNull()
                    ?: throw IOException("Número de parche Moria no válido: $name"),
            )
        }.sortedBy { it.number }

        return MoriaRemoteCatalogue(snapshot, patches)
    }

    fun downloadSnapshot(file: MoriaRemoteFile, destination: File) {
        destination.parentFile?.let {
            if (!it.exists() && !it.mkdirs()) throw IOException("No se pudo crear el directorio temporal")
        }
        destination.delete()
        val request = request(file.downloadUrl)
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("Descarga de ${file.name}: HTTP ${response.code}")
            val body = response.body ?: throw IOException("GitHub devolvió el snapshot vacío")
            body.byteStream().use { input ->
                FileOutputStream(destination).buffered().use { output ->
                    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        if (count > 0) output.write(buffer, 0, count)
                    }
                }
            }
        }
        if (!destination.isFile || destination.length() == 0L || gitBlobSha1(destination) != file.sha) {
            destination.delete()
            throw IOException("La verificación SHA de GitHub ha fallado para ${file.name}")
        }
    }

    fun downloadPatch(file: MoriaRemoteFile): ByteArray {
        val bytes = client.newCall(request(file.downloadUrl)).execute().use { response ->
            if (!response.isSuccessful) throw IOException("Descarga de ${file.name}: HTTP ${response.code}")
            response.body?.bytes() ?: throw IOException("GitHub devolvió el parche vacío")
        }
        if (gitBlobSha1(bytes) != file.sha) {
            throw IOException("La verificación SHA de GitHub ha fallado para ${file.name}")
        }
        return bytes
    }

    private fun commitDate(path: String): String {
        val encoded = URLEncoder.encode(path, Charsets.UTF_8.name())
        val commits = getJson("$API/repos/$REPOSITORY/commits?path=$encoded&page=1&per_page=1").jsonArray
        val commit = commits.firstOrNull()?.jsonObject
            ?: throw IOException("GitHub no devuelve la fecha de $path")
        val commitMetadata = commit["commit"]?.jsonObject
            ?: throw IOException("GitHub no incluye los metadatos del commit de $path")
        val committer = commitMetadata["committer"]?.jsonObject
            ?: throw IOException("GitHub no incluye el autor temporal del commit de $path")
        return committer["date"]?.jsonPrimitive?.content
            ?.takeIf { it.isNotBlank() }
            ?: throw IOException("GitHub no incluye la fecha del commit de $path")
    }

    private fun getJson(url: String) = client.newCall(request(url)).execute().use { response ->
        if (!response.isSuccessful) throw IOException("Consulta GitHub fallida: HTTP ${response.code}")
        val text = response.body?.string() ?: throw IOException("GitHub devolvió una respuesta vacía")
        Json.parseToJsonElement(text)
    }

    private fun request(url: String) = Request.Builder()
        .url(url)
        .header("Accept", "application/vnd.github+json")
        .header("User-Agent", "Bambi-Moria-Android")
        .build()

    private fun gitBlobSha1(file: File): String {
        val digest = MessageDigest.getInstance("SHA-1")
        digest.update("blob ${file.length()}\u0000".toByteArray(Charsets.US_ASCII))
        file.inputStream().buffered().use { input ->
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                if (count > 0) digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    internal fun gitBlobSha1(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-1")
        digest.update("blob ${bytes.size}\u0000".toByteArray(Charsets.US_ASCII))
        digest.update(bytes)
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun kotlinx.serialization.json.JsonObject.required(key: String): String =
        this[key]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() }
            ?: throw IOException("GitHub no incluye el campo $key")

    internal fun compareVersions(left: String, right: String): Int {
        val a = left.split(Regex("[._]")).map { it.toIntOrNull() ?: 0 }
        val b = right.split(Regex("[._]")).map { it.toIntOrNull() ?: 0 }
        for (index in 0 until maxOf(a.size, b.size)) {
            val compared = (a.getOrElse(index) { 0 }).compareTo(b.getOrElse(index) { 0 })
            if (compared != 0) return compared
        }
        return 0
    }

    private companion object {
        const val API = "https://api.github.com"
        const val REPOSITORY = "Maniac2017/Mipal2025"
        val SNAPSHOT = Regex("^moria_(\\d+(?:[._]\\d+)+)\\.zm3$")
    }
}
