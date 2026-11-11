package com.shieldstream.tv.data.moria

import okio.ByteString.Companion.decodeBase64
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.SequenceInputStream
import java.util.zip.ZipInputStream

/**
 * Reconstruye el contenedor .zm3 de Palantir.
 *
 * Palantir elimina los primeros 42 bytes de la cabecera local ZIP de
 * settings.xml. Se antepone la cabecera original conocida y se extrae
 * exclusivamente la base SQLite esperada.
 */
internal object MoriaSnapshotProtocol {
    private val ZIP_HEADER = requireNotNull(
        "UEsDBBQAAAAIAKJchVngR+RlsfTRAQBwSwUMAAAAc2V0dGluZ3MueG1s".decodeBase64()
    ).toByteArray()

    private val SQLITE_HEADER = "SQLite format 3\u0000".toByteArray(Charsets.US_ASCII)

    /**
     * Lee el snapshot comprimido desde [source] y escribe settings.xml en [destination].
     * El destino debe ser un archivo temporal, nunca la base activa.
     */
    fun extractDatabase(source: InputStream, destination: File): Long {
        require(ZIP_HEADER.size == 42) { "Cabecera ZIP Moria inesperada" }
        destination.parentFile?.let {
            if (!it.exists() && !it.mkdirs()) throw IOException("No se pudo crear el directorio temporal")
        }
        destination.delete()
        try {
            val reconstructed = SequenceInputStream(ByteArrayInputStream(ZIP_HEADER), source)
            ZipInputStream(reconstructed.buffered()).use { zip ->
                val entry = zip.nextEntry ?: throw IOException("El snapshot Moria no contiene una entrada ZIP")
                if (entry.name != "settings.xml" || entry.isDirectory) {
                    throw IOException("Entrada inesperada en el snapshot Moria")
                }

                var total = 0L
                FileOutputStream(destination).buffered().use { output ->
                    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                    val first = ByteArray(SQLITE_HEADER.size)
                    var firstCount = 0
                    while (true) {
                        val read = zip.read(buffer)
                        if (read < 0) break
                        if (read == 0) continue
                        if (total + read > MAX_DATABASE_BYTES) {
                            throw IOException("La base Moria supera el límite de 512 MB")
                        }
                        var offset = 0
                        if (firstCount < first.size) {
                            val copy = minOf(first.size - firstCount, read)
                            buffer.copyInto(first, firstCount, 0, copy)
                            firstCount += copy
                            offset = copy
                        }
                        output.write(buffer, 0, read)
                        total += read
                    }
                    output.flush()
                    if (firstCount != SQLITE_HEADER.size || !first.contentEquals(SQLITE_HEADER)) {
                        throw IOException("settings.xml no contiene una base SQLite válida")
                    }
                }
                zip.closeEntry()
                if (zip.nextEntry != null) {
                    throw IOException("El snapshot Moria contiene archivos adicionales")
                }
                if (total < MIN_DATABASE_BYTES) {
                    throw IOException("La base Moria extraída está vacía o incompleta")
                }
                return total
            }
        } catch (error: Exception) {
            destination.delete()
            throw error
        }
    }

    private const val MIN_DATABASE_BYTES = 100L
    private const val MAX_DATABASE_BYTES = 512L * 1024L * 1024L
}
