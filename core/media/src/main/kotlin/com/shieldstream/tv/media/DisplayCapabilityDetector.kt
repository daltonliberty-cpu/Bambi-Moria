package com.shieldstream.tv.media

import android.content.Context
import android.os.Build
import android.view.Display
import android.view.WindowManager
import com.shieldstream.tv.model.HdrType
import com.shieldstream.tv.model.Quality
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Detecta las capacidades HDR/DV del display activo antes de reproducir.
 * No asume que cualquier pantalla soporta HDR.
 */
@Singleton
class DisplayCapabilityDetector @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    /** Estimación de la resolución de salida; no verifica códecs, HDR, HDCP ni decodificación 4K. */
    fun maxDisplayQuality(): Quality {
        val display = defaultDisplay() ?: return Quality.FHD_1080
        val size = android.graphics.Point()
        @Suppress("DEPRECATION")
        display.getRealSize(size)
        val width = maxOf(size.x, size.y)
        return when {
            width >= 3800 -> Quality.UHD_2160
            width >= 2500 -> Quality.QHD_1440
            width >= 1900 -> Quality.FHD_1080
            width >= 1200 -> Quality.HD_720
            else -> Quality.SD
        }
    }

    fun supportedHdrTypes(): Set<HdrType> {
        val display = defaultDisplay() ?: return emptySet()
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return emptySet()
        val types = display.hdrCapabilities?.supportedHdrTypes ?: return emptySet()
        return types.map { it.toHdrType() }.filterNotNull().toSet()
    }

    fun maxLuminance(): Float {
        val display = defaultDisplay() ?: return 0f
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return 0f
        return display.hdrCapabilities?.desiredMaxLuminance ?: 0f
    }

    fun supportsDolbyVision(): Boolean = supportedHdrTypes().contains(HdrType.DOLBY_VISION)

    private fun defaultDisplay(): Display? {
        @Suppress("DEPRECATION")
        val wm = context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager ?: return null
        @Suppress("DEPRECATION")
        return wm.defaultDisplay
    }

    private fun Int.toHdrType(): HdrType? = when (this) {
        Display.HdrCapabilities.HDR_TYPE_DOLBY_VISION -> HdrType.DOLBY_VISION
        Display.HdrCapabilities.HDR_TYPE_HDR10 -> HdrType.HDR10
        Display.HdrCapabilities.HDR_TYPE_HDR10_PLUS -> HdrType.HDR10_PLUS
        Display.HdrCapabilities.HDR_TYPE_HLG -> HdrType.HLG
        else -> null
    }
}
