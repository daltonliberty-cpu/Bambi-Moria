package com.shieldstream.tv.data.moria

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class MoriaSnapshotProtocolTest {

    @Test
    fun restoresStrippedZipHeaderAndExtractsSqlitePayload() {
        val sqlite = sqlitePayload()
        val stripped = makeStrippedSnapshot("settings.xml" to sqlite)
        val destination = File.createTempFile("moria-snapshot", ".sqlite")
        try {
            val size = MoriaSnapshotProtocol.extractDatabase(
                ByteArrayInputStream(stripped),
                destination,
            )
            assertEquals(sqlite.size.toLong(), size)
            assertTrue(destination.readBytes().contentEquals(sqlite))
        } finally {
            destination.delete()
        }
    }

    @Test
    fun rejectsUnexpectedEntryAndDeletesPartialOutput() {
        val stripped = makeStrippedSnapshot("../settings.xml" to sqlitePayload())
        val destination = File.createTempFile("moria-snapshot", ".sqlite")
        try {
            runCatching {
                MoriaSnapshotProtocol.extractDatabase(ByteArrayInputStream(stripped), destination)
            }.onSuccess { throw AssertionError("Se esperaba rechazar una ruta ZIP no permitida") }
            assertFalse(destination.exists())
        } finally {
            destination.delete()
        }
    }

    @Test
    fun rejectsAdditionalZipEntries() {
        val stripped = makeStrippedSnapshot(
            "settings.xml" to sqlitePayload(),
            "unexpected.txt" to byteArrayOf(1, 2, 3),
        )
        val destination = File.createTempFile("moria-snapshot", ".sqlite")
        try {
            runCatching {
                MoriaSnapshotProtocol.extractDatabase(ByteArrayInputStream(stripped), destination)
            }.onSuccess { throw AssertionError("Se esperaba rechazar entradas ZIP adicionales") }
            assertFalse(destination.exists())
        } finally {
            destination.delete()
        }
    }

    @Test
    fun rejectsNonSqlitePayload() {
        val stripped = makeStrippedSnapshot("settings.xml" to ByteArray(256) { 7 })
        val destination = File.createTempFile("moria-snapshot", ".sqlite")
        try {
            runCatching {
                MoriaSnapshotProtocol.extractDatabase(ByteArrayInputStream(stripped), destination)
            }.onSuccess { throw AssertionError("Se esperaba rechazar un contenido que no es SQLite") }
            assertFalse(destination.exists())
        } finally {
            destination.delete()
        }
    }

    private fun makeStrippedSnapshot(vararg entries: Pair<String, ByteArray>): ByteArray {
        val archive = ByteArrayOutputStream()
        ZipOutputStream(archive).use { zip ->
            entries.forEach { (name, content) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(content)
                zip.closeEntry()
            }
        }
        val complete = archive.toByteArray()
        assertTrue(complete.size > 42)
        return complete.copyOfRange(42, complete.size)
    }

    private fun sqlitePayload(): ByteArray {
        val header = "SQLite format 3\u0000".toByteArray(Charsets.US_ASCII)
        return header + ByteArray(512) { (it % 251).toByte() }
    }
}
