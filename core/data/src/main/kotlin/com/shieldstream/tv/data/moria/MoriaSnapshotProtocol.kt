package com.shieldstream.tv.data.moria

import okio.ByteString.Companion.decodeBase64
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.util.zip.ZipFile

/**
 * Reconstruye el contenedor .zm3 de Palantir.
 *
 * El proveedor elimina los primeros 42 bytes de la cabecera local ZIP de
 * settings.xml. Se restaura esa cabecera y se usa el directorio central ZIP
 * para obtener tamaños/CRC reales del archivo descargado.
 */
internal object MoriaSnapshotProtocol {
    private val ZIP_HEADER = requireNotNull(
        "UEsDBBQAAAAIAKJchVngR+RlsfTRAQBwSwUMAAAAc2V0dGluZ3MueG1s".decodeBase64()
    ).toByteArray()

    private val SQLITE_HEADER = "SQLite format 3\u0000".toByteArray(Charsets.US_ASCII)

    /**
     * Reconstruye el ZIP en un temporal y extrae exclusivamente settings.xml.
     * [destination] debe ser un archivo temporal, nunca la base activa.
     */
    fun extractDatabase(source: InputStream, destination: File): Long {
        require(ZIP_HEADER.size == 42) { "Cabecera ZIP Moria inesperada" }
        destination.parentFile?.let {
            if (!it.exists() && !it.mkdirs()) throw IOException("No se pudo crear el directorio temporal")
        }
        val archiveFile = File(destination.parentFile, destination.name + ".zip.tmp")
        destination.delete()
        archiveFile.delete()
        try {
            FileOutputStream(archiveFile).buffered().use { output ->
                output.write(ZIP_HEADER)
                val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                var downloaded = ZIP_HEADER.size.toLong()
                while (true) {
                    val read = source.read(buffer)
                    if (read < 0) break
                    if (read == 0) continue
                    downloaded += read
                    if (downloaded > MAX_ARCHIVE_BYTES) {
                        throw IOException("El snapshot Moria supera el límite de 128 MB")
                    }
                    output.write(buffer, 0, read)
                }
            }

            ZipFile(archiveFile).use { zip ->
                val entries = zip.entries().asSequence().toList()
                if (entries.size != 1 || entries[0].name != "settings.xml" || entries[0].isDirectory) {
                    throw IOException("El snapshot Moria debe contener únicamente settings.xml")
                }
                val entry = entries[0]
                if (entry.size !in MIN_DATABASE_BYTES..MAX_DATABASE_BYTES) {
                    throw IOException("Tamaño de base Moria no válido")
                }
                zip.getInputStream(entry).buffered().use { input ->
                    FileOutputStream(destination).buffered().use { output ->
                        val first = ByteArray(SQLITE_HEADER.size)
                        var firstCount = 0
                        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                        var total = 0L
                        while (true) {
                            val read = input.read(buffer)
                            if (read < 0) break
                            if (read == 0) continue
                            if (total + read > MAX_DATABASE_BYTES) {
                                throw IOException("La base Moria supera el límite de 512 MB")
                            }
                            if (firstCount < first.size) {
                                val copy = minOf(first.size - firstCount, read)
                                buffer.copyInto(first, firstCount, 0, copy)
                                firstCount += copy
                            }
                            output.write(buffer, 0, read)
                            total += read
                        }
                        output.flush()
                        if (firstCount != SQLITE_HEADER.size || !first.contentEquals(SQLITE_HEADER)) {
                            throw IOException("settings.xml no contiene una base SQLite válida")
                        }
                        if (total != entry.size) throw IOException("La base Moria se extrajo incompleta")
                        return total
                    }
                }
            }
        } catch (error: Exception) {
            destination.delete()
            throw error
        } finally {
            archiveFile.delete()
        }
    }

    private const val MIN_DATABASE_BYTES = 100L
    private const val MAX_DATABASE_BYTES = 512L * 1024L * 1024L
    private const val MAX_ARCHIVE_BYTES = 128L * 1024L * 1024L
}
