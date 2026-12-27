package com.shieldstream.tv.domain

import com.shieldstream.tv.model.tr
import com.shieldstream.tv.model.RdTorrentFile
import com.shieldstream.tv.model.RdTorrentInfo
import com.shieldstream.tv.model.StreamSource
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withContext

/**
 * Resuelve una fuente a una URL directa para ExoPlayer, emitiendo el progreso.
 *
 * Los resolvers nativos de cada proveedor se encargan de la caché y, si falta, de iniciar la descarga.
 */
class ResolveStreamUseCase(
    private val realDebrid: RealDebridRepository,
    private val torrentio: TorrentioLinkResolver,
    private val allDebrid: AllDebridLinkResolver,
    private val allDebridMagnets: AllDebridMagnetResolver,
    private val premiumize: PremiumizeLinkResolver,
    private val torbox: TorBoxLinkResolver,
    private val offcloud: OffcloudLinkResolver,
    private val debridLink: DebridLinkMagnetResolver? = null,
) {
    operator fun invoke(source: StreamSource): Flow<ResolveState> = flow {
        // Los proveedores nativos pueden añadir y descargar el torrent si no está cacheado.

        if (source.debrid.equals("Debrid-Link", ignoreCase = true) && source.debridLinkUrl == null) {
            val resolver = debridLink ?: error(tr("Debrid-Link no está disponible. Comprueba su clave API.", "Debrid-Link is unavailable. Check its API key."))
            emit(ResolveState.Progress(tr("Enviando torrent a Debrid-Link…", "Sending torrent to Debrid-Link…")))
            emit(ResolveState.Ready(resolver.resolve(source)))
            return@flow
        }

        source.directUrl?.let {
            emit(ResolveState.Ready(it))
            return@flow
        }

        source.pelisPlayUrl?.let { url ->
            // PeLis 3.x elige y desbloquea con los servicios de su propia configuración.
            // D+ solo sigue su endpoint /play; no sustituye el proveedor que PeLis ya seleccionó.
            emit(ResolveState.Progress(tr("Abriendo enlace de PeLis…", "Opening PeLis link…")))
            when (val link = torrentio.resolve(url, "PeLis")) {
                is DebridLink.Ready -> emit(ResolveState.Ready(link.url))
                is DebridLink.Problem -> emit(ResolveState.Failed(link.message, notCached = link.notCached))
            }
            return@flow
        }

        // Una URL /resolve/ de Torrentio conserva prioridad: ya identifica inequívocamente la cuenta.
        source.resolveUrl?.let { url ->
            val service = source.debrid ?: tr("el servicio debrid", "the debrid service")
            emit(ResolveState.Progress(tr("Pidiendo el enlace a $service…", "Requesting the link from $service…")))
            when (val link = torrentio.resolve(url, service)) {
                is DebridLink.Ready -> {
                    emit(ResolveState.Ready(link.url))
                    return@flow
                }
                is DebridLink.Problem -> when {
                    source.debrid.equals("Real-Debrid", ignoreCase = true) -> {
                        // La resolución nativa de abajo añade el magnet a la cuenta si Torrentio no lo pudo resolver.
                        emit(ResolveState.Progress(tr("Torrentio no lo ha resuelto; probando descarga nativa en Real-Debrid…", "Torrentio could not resolve it; trying native Real-Debrid download…")))
                    }
                    source.debrid.equals("AllDebrid", ignoreCase = true) -> {
                        emit(ResolveState.Progress(tr("Añadiendo el magnet a AllDebrid…", "Adding the magnet to AllDebrid…")))
                        emit(ResolveState.Ready(allDebridMagnets.resolve(source)))
                        return@flow
                    }
                    source.debrid.equals("TorBox", ignoreCase = true) -> {
                        emit(ResolveState.Progress(tr("Descargando el torrent con TorBox…", "Downloading the torrent with TorBox…")))
                        emit(ResolveState.Ready(torbox.resolve(source)))
                        return@flow
                    }
                    source.debrid.equals("Premiumize", ignoreCase = true) -> {
                        emit(ResolveState.Progress(tr("Descargando el torrent con Premiumize…", "Downloading the torrent with Premiumize…")))
                        emit(ResolveState.Ready(premiumize.resolve(source)))
                        return@flow
                    }
                    source.debrid.equals("Offcloud", ignoreCase = true) -> {
                        emit(ResolveState.Progress(tr("Descargando el torrent con Offcloud…", "Downloading the torrent with Offcloud…")))
                        emit(ResolveState.Ready(offcloud.resolve(source)))
                        return@flow
                    }
                    else -> {
                        emit(ResolveState.Failed(link.message, notCached = link.notCached))
                        return@flow
                    }
                }
            }
        }

        // Moria devuelve enlaces de hosters, no magnets. Resolverlos con la cuenta exacta
        // que generó la variante evita etiquetar todas las fuentes como AllDebrid.
        source.debridLinkUrl?.let { url ->
            when {
                source.debrid.equals("Real-Debrid", ignoreCase = true) -> {
                    emit(ResolveState.Progress(tr("Desbloqueando enlace con Real-Debrid…", "Unlocking link with Real-Debrid…")))
                    emit(ResolveState.Ready(realDebrid.unrestrict(url)))
                }
                source.debrid.equals("AllDebrid", ignoreCase = true) -> {
                    emit(ResolveState.Progress(tr("Desbloqueando enlace con AllDebrid…", "Unlocking link with AllDebrid…")))
                    emit(ResolveState.Ready(allDebrid.resolve(url)))
                }
                source.debrid.equals("TorBox", ignoreCase = true) -> {
                    emit(ResolveState.Progress(tr("Comprobando caché hoster de TorBox…", "Checking TorBox hoster cache…")))
                    emit(ResolveState.Ready(torbox.resolveHoster(url, source)))
                }
                source.debrid.equals("Premiumize", ignoreCase = true) -> {
                    emit(ResolveState.Progress(tr("Desbloqueando enlace con Premiumize…", "Unlocking link with Premiumize…")))
                    emit(ResolveState.Ready(premiumize.resolveHoster(url, source)))
                }
                source.debrid.equals("Offcloud", ignoreCase = true) -> {
                    emit(ResolveState.Progress(tr("Descargando enlace con Offcloud…", "Downloading link with Offcloud…")))
                    emit(ResolveState.Ready(offcloud.resolveHoster(url, source)))
                }
                source.debrid.equals("Debrid-Link", ignoreCase = true) -> {
                    emit(ResolveState.Progress(tr("Desbloqueando enlace con Debrid-Link…", "Unlocking link with Debrid-Link…")))
                    val resolver = debridLink ?: error(tr("Debrid-Link no está disponible. Comprueba su clave API.", "Debrid-Link is unavailable. Check its API key."))
                    emit(ResolveState.Ready(resolver.resolveHoster(url, source)))
                }
                else -> emit(ResolveState.Failed(
                    tr("No hay un desbloqueador de hosters compatible para ${source.debrid ?: "este proveedor"}.", "There is no compatible hoster unlocker for ${source.debrid ?: "this provider"}."),
                    notCached = false,
                ))
            }
            return@flow
        }

        // TorBox comprueba la caché y, si falta, crea el torrent y espera a que termine la descarga.
        if (source.debrid.equals("TorBox", ignoreCase = true)) {
            emit(ResolveState.Progress(tr("Comprobando caché de TorBox…", "Checking TorBox cache…")))
            emit(ResolveState.Ready(torbox.resolve(source)))
            return@flow
        }

        // Premiumize usa directdl si está cacheado; si no, crea una transferencia y espera a que termine.
        if (source.debrid.equals("Premiumize", ignoreCase = true)) {
            emit(ResolveState.Progress(tr("Comprobando caché de Premiumize…", "Checking Premiumize cache…")))
            emit(ResolveState.Ready(premiumize.resolve(source)))
            return@flow
        }

        // Offcloud usa la caché si existe y, si no, encola el magnet en Cloud y espera al archivo.
        if (source.debrid.equals("Offcloud", ignoreCase = true)) {
            emit(ResolveState.Progress(tr("Comprobando caché de Offcloud…", "Checking Offcloud cache…")))
            emit(ResolveState.Ready(offcloud.resolve(source)))
            return@flow
        }

        // Una fuente etiquetada explícitamente como AllDebrid debe usar esa cuenta aunque proceda
        // de otro buscador. Peerflix/TPB mantienen AllDebrid como ruta heredada si no hay proveedor.
        val scraperNeedsAllDebrid = source.sourceProvider == "PEERFLIX" || source.sourceProvider == "THEPIRATEBAY"
        if (source.debrid.equals("AllDebrid", ignoreCase = true) ||
            (source.debrid.isNullOrBlank() && scraperNeedsAllDebrid)
        ) {
            emit(ResolveState.Progress(tr("Comprobando torrent con AllDebrid…", "Checking torrent with AllDebrid…")))
            emit(ResolveState.Ready(allDebridMagnets.resolve(source)))
            return@flow
        }

        if (!source.debrid.isNullOrBlank() &&
            !source.debrid.equals("Real-Debrid", ignoreCase = true)
        ) {
            emit(ResolveState.Failed(
                tr("La fuente pertenece a ${source.debrid}, pero no incluye un enlace de resolución compatible.", "This source belongs to ${source.debrid}, but has no compatible resolver URL."),
                notCached = false,
            ))
            return@flow
        }

        emit(ResolveState.Progress(tr("Buscando en tu librería de Real-Debrid…", "Looking in your Real-Debrid library…")))
        val existingId = realDebrid.findDownloaded(source.infoHash)
        if (existingId != null) {
            val info = realDebrid.torrentInfo(existingId)
            val link = pickFile(info.files, source)?.let { info.linkFor(it) }
            if (link != null) {
                emit(ResolveState.Progress(tr("Desbloqueando enlace…", "Unrestricting link…")))
                emit(ResolveState.Ready(realDebrid.unrestrict(link)))
                return@flow
            }
        }

        emit(ResolveState.Progress(tr("Añadiendo a Real-Debrid…", "Adding to Real-Debrid…")))
        val torrentId = realDebrid.addMagnet(source.magnet)
        var keep = false
        try {
            val converted = poll(torrentId, MAGNET_TIMEOUT_MS) {
                it.status == RdTorrentInfo.STATUS_WAITING_SELECTION ||
                    it.status == RdTorrentInfo.STATUS_DOWNLOADED
            } ?: error(tr("Real-Debrid no pudo leer el magnet", "Real-Debrid couldn't read the magnet"))

            if (converted.status == RdTorrentInfo.STATUS_WAITING_SELECTION) {
                val target = pickFile(converted.files, source)
                    ?: error(tr("El torrent no contiene archivos de vídeo", "The torrent has no video files"))
                realDebrid.selectFiles(torrentId, listOf(target.id))
            }

            emit(ResolveState.Progress(tr("Comprobando caché de Real-Debrid…", "Checking Real-Debrid cache…")))
            val ready = poll(torrentId, CACHE_TIMEOUT_MS) { it.status == RdTorrentInfo.STATUS_DOWNLOADED }
            if (ready == null) {
                emit(ResolveState.Failed(tr("Esta fuente no está en la caché de Real-Debrid. Prueba otra.", "This source isn't cached on Real-Debrid. Try another."), notCached = true))
                return@flow
            }

            val link = pickFile(ready.files, source)?.let { ready.linkFor(it) }
                ?: ready.links.firstOrNull()
                ?: error(tr("Real-Debrid no devolvió enlaces", "Real-Debrid returned no links"))

            emit(ResolveState.Progress(tr("Desbloqueando enlace…", "Unrestricting link…")))
            val url = realDebrid.unrestrict(link)
            keep = true
            emit(ResolveState.Ready(url))
        } finally {
            if (!keep) withContext(NonCancellable) { realDebrid.deleteTorrent(torrentId) }
        }
    }.catch { e ->
        emit(
            ResolveState.Failed(
                e.message ?: tr("Error resolviendo la fuente", "Error resolving the source"),
                blocked = e is TorrentBlockedException,
            ),
        )
    }

    private fun pickFile(files: List<RdTorrentFile>, source: StreamSource): RdTorrentFile? {
        val videos = files.filter { it.isVideo }.ifEmpty { files }
        source.fileName?.let { name ->
            videos.firstOrNull { it.name.substringAfterLast('/').equals(name, ignoreCase = true) }
                ?.let { return it }
        }
        if (source.season != null && source.episode != null) {
            val s = source.season
            val e = source.episode
            val exact = Regex("(?i)s0*$s\\W?e0*$e(?!\\d)|(?<!\\d)$s[x.]0*$e(?!\\d)")
            val loose = Regex("(?i)(?:\\be|ep|episode|cap|\\s-\\s)\\.?\\s*0*$e(?!\\d)")
            val names = videos.map { it to it.name.substringAfterLast('/') }
            (names.firstOrNull { exact.containsMatchIn(it.second) } ?: names.takeIf { it.size > 1 }?.firstOrNull { loose.containsMatchIn(it.second) })
                ?.let { return it.first }
        }
        source.fileIdx?.let { idx -> files.firstOrNull { it.id == idx + 1 }?.let { return it } }
        return videos.maxByOrNull { it.sizeBytes }
    }

    private suspend fun poll(torrentId: String, timeoutMs: Long, done: (RdTorrentInfo) -> Boolean): RdTorrentInfo? {
        val attempts = (timeoutMs / POLL_INTERVAL_MS).toInt() + 1
        repeat(attempts) { attempt ->
            if (attempt > 0) delay(POLL_INTERVAL_MS)
            val info = realDebrid.torrentInfo(torrentId)
            if (info.status in RdTorrentInfo.STATUS_FAILED) {
                error(tr("Real-Debrid marcó el torrent como '${info.status}'", "Real-Debrid marked the torrent as '${info.status}'"))
            }
            if (done(info)) return info
        }
        return null
    }

    private companion object {
        const val POLL_INTERVAL_MS = 5_000L
        const val MAGNET_TIMEOUT_MS = 30_000L
        const val CACHE_TIMEOUT_MS = 600_000L
    }
}
