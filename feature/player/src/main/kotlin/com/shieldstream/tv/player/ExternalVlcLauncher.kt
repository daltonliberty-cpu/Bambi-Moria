package com.shieldstream.tv.player

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri

/**
 * Sends an already-resolved stream URL to the user's external VLC installation.
 *
 * Ace Stream resolution is deliberately kept separate: this class does not treat an
 * acestream:// content id as a playable media URL. The caller must pass the HTTP/HLS
 * playback URL returned by the Ace Stream engine.
 */
object ExternalVlcLauncher {
    fun open(context: Context, playbackUrl: String): Result {
        val uri = playbackUrl.trim().toUriOrNull()
            ?: return Result.InvalidUrl

        val vlcIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "video/*")
            setPackage(VLC_PACKAGE)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

        return try {
            context.startActivity(vlcIntent)
            Result.LaunchedVlc
        } catch (_: ActivityNotFoundException) {
            val fallback = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "video/*")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            try {
                context.startActivity(Intent.createChooser(fallback, "Reproducir emisión"))
                Result.LaunchedChooser
            } catch (_: ActivityNotFoundException) {
                Result.NoCompatiblePlayer
            }
        } catch (_: SecurityException) {
            Result.NoCompatiblePlayer
        }
    }

    private fun String.toUriOrNull(): Uri? {
        if (isBlank()) return null
        val parsed = runCatching { Uri.parse(this) }.getOrNull() ?: return null
        val scheme = parsed.scheme?.lowercase() ?: return null
        if (scheme !in setOf("http", "https")) return null
        if (parsed.host.isNullOrBlank()) return null
        return parsed
    }

    sealed interface Result {
        data object LaunchedVlc : Result
        data object LaunchedChooser : Result
        data object InvalidUrl : Result
        data object NoCompatiblePlayer : Result
    }

    private const val VLC_PACKAGE = "org.videolan.vlc"
}
