package com.dalton.tv.acestream.study

import android.content.Context
import java.io.File

/**
 * Study-only integration boundary for the official Ace Stream embedded engine.
 *
 * The public Java/Kotlin engine sources alone are not a runnable engine: the official
 * bootstrap also supplies private ARMv7 Python/runtime resources and libpyembedded.so.
 * This class deliberately reports those missing payloads instead of silently launching
 * an external Ace Stream application or pretending that an acestream:// URI is playable.
 */
object AceStreamStudyRuntime {
    data class PayloadStatus(
        val nativeLibraryPresent: Boolean,
        val pythonRuntimePresent: Boolean,
        val engineEntrypointPresent: Boolean,
        val maintenanceRuntimePresent: Boolean,
    ) {
        val ready: Boolean
            get() = nativeLibraryPresent && pythonRuntimePresent &&
                engineEntrypointPresent && maintenanceRuntimePresent
    }

    fun inspect(context: Context): PayloadStatus {
        val root = File(context.applicationInfo.nativeLibraryDir)
        val assets = context.filesDir
        return PayloadStatus(
            nativeLibraryPresent = File(root, "libpyembedded.so").exists(),
            pythonRuntimePresent = File(assets, "acestream/python/bin/python").exists(),
            engineEntrypointPresent = File(assets, "acestream/main.py").exists(),
            maintenanceRuntimePresent = File(assets, "acestream/maintain/maintain.py").exists(),
        )
    }

    fun statusMessage(status: PayloadStatus): String =
        if (status.ready) {
            "Componentes de estudio presentes. Falta validar el arranque real del motor."
        } else {
            "Integración de estudio preparada; faltan componentes privados ARMv7 autorizados de Ace Stream."
        }
}
