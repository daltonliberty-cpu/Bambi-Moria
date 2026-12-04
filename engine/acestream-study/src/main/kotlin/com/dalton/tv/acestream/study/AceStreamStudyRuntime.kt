package com.dalton.tv.acestream.study

import android.content.Context
import java.io.File

/**
 * Study-only integration boundary for the official Ace Stream embedded engine.
 *
 * Public engine sources require separately supplied private ARMv7 runtime resources
 * and libpyembedded.so. This class prepares/checks the expected runtime layout without
 * downloading, fabricating, or redistributing those private components.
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
        val nativeRoot = File(context.applicationInfo.nativeLibraryDir)
        val runtimeRoot = File(context.filesDir, "acestream")
        return PayloadStatus(
            nativeLibraryPresent = File(nativeRoot, "libpyembedded.so").exists(),
            pythonRuntimePresent = File(runtimeRoot, "python/bin/python").exists(),
            engineEntrypointPresent = File(runtimeRoot, "main.py").exists(),
            maintenanceRuntimePresent = File(runtimeRoot, "maintain/maintain.py").exists(),
        )
    }

    /**
     * Extracts authorized runtime files packaged under app/src/main/assets/acestream.
     * Returns false when no private runtime payload has been supplied.
     */
    fun preparePackagedRuntime(context: Context): Boolean {
        val assetRoot = "acestream"
        val names: Array<String> = runCatching {
            context.assets.list(assetRoot) ?: emptyArray()
        }.getOrDefault(emptyArray())
        if (names.isEmpty()) return false
        val destination = File(context.filesDir, assetRoot)
        return runCatching {
            copyAssetTree(context, assetRoot, destination)
            inspect(context).pythonRuntimePresent &&
                inspect(context).engineEntrypointPresent &&
                inspect(context).maintenanceRuntimePresent
        }.getOrDefault(false)
    }

    /**
     * Loads the native bridge only when the authorized ARMv7 library is packaged.
     * The embedded engine service still needs its matching authorized Java/Python payload.
     */
    fun loadNativeBridge(context: Context): Boolean {
        if (!File(context.applicationInfo.nativeLibraryDir, "libpyembedded.so").exists()) return false
        return runCatching {
            System.loadLibrary("pyembedded")
            true
        }.getOrDefault(false)
    }

    private fun copyAssetTree(context: Context, assetPath: String, destination: File) {
        destination.mkdirs()
        val children = context.assets.list(assetPath).orEmpty()
        if (children.isEmpty()) {
            context.assets.open(assetPath).use { input ->
                destination.outputStream().use { output -> input.copyTo(output) }
            }
        } else {
            children.forEach { child ->
                copyAssetTree(context, "$assetPath/$child", File(destination, child))
            }
        }
    }

    fun statusMessage(status: PayloadStatus): String =
        if (status.ready) {
            "Componentes privados detectados. Falta validar el arranque real del servicio embebido."
        } else {
            "Puente de integración de estudio preparado; faltan los componentes privados ARMv7 autorizados de Ace Stream."
        }
}
