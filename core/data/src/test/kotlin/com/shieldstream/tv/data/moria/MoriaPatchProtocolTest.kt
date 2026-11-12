
package com.shieldstream.tv.data.moria

import java.nio.charset.StandardCharsets
import java.util.Base64
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class MoriaPatchProtocolTest {

    @Test
    fun decodesPalantirP3Base64() {
        val sql = "INSERT OR REPLACE INTO pelis VALUES(1, 'Película; sí', '2026-11-10');"
        assertEquals(sql, MoriaPatchProtocol.decode(encodeP3(sql)))
    }

    @Test
    fun acceptsLegacyPlainSql() {
        val sql = "DELETE FROM version WHERE version < 563.1;"
        assertEquals(sql, MoriaPatchProtocol.decode(sql.toByteArray(StandardCharsets.UTF_8)))
    }

    @Test
    fun splitsOnlyAtSqlStatementSeparators() {
        val sql = "INSERT INTO pelis VALUES(1, 'Uno; dos'); DELETE FROM version WHERE version < 2;"
        assertEquals(
            listOf(
                "INSERT INTO pelis VALUES(1, 'Uno; dos')",
                "DELETE FROM version WHERE version < 2"
            ),
            MoriaPatchProtocol.splitStatements(sql)
        )
    }

    @Test
    fun rejectsStatementsOutsideMoriaTables() {
        assertThrows(IllegalArgumentException::class.java) {
            MoriaPatchProtocol.validateStatements(
                listOf("DELETE FROM usuarios WHERE id = 1")
            )
        }
    }

    @Test
    fun allowsCurrentMoriaPatchOperations() {
        MoriaPatchProtocol.validateStatements(
            listOf(
                "INSERT OR REPLACE INTO pelis VALUES(1, 'Película')",
                "INSERT INTO enlaces_pelis VALUES(1, 'enlace')",
                "DELETE FROM version WHERE version < 563.1",
                "DELETE FROM enlaces_pelis WHERE link = \"btofTJDt8URHdmR60LhCjgvRyQTW5T9rY48+CV3Z\""
            )
        )
    }

    @Test
    fun allowsDeletingSpecificMovieLink() {
        MoriaPatchProtocol.validateStatements(
            listOf("DELETE FROM enlaces_pelis WHERE link = 'abc123'")
        )
    }

    @Test
    fun rejectsDeletingAllMovieLinks() {
        assertThrows(IllegalArgumentException::class.java) {
            MoriaPatchProtocol.validateStatements(
                listOf("DELETE FROM enlaces_pelis")
            )
        }
    }

    @Test
    fun rejectsMovieLinkDeleteWithAdditionalCondition() {
        assertThrows(IllegalArgumentException::class.java) {
            MoriaPatchProtocol.validateStatements(
                listOf("DELETE FROM enlaces_pelis WHERE link = 'abc123' OR 1 = 1")
            )
        }
    }

    @Test
    fun rejectsDeleteByAnotherColumn() {
        assertThrows(IllegalArgumentException::class.java) {
            MoriaPatchProtocol.validateStatements(
                listOf("DELETE FROM enlaces_pelis WHERE id = 123")
            )
        }
    }

    private fun encodeP3(sql: String): ByteArray {
        val encoded = Base64.getEncoder().encodeToString(sql.toByteArray(StandardCharsets.UTF_8))
        val splitPoint = (encoded.length + 3) / 4
        val first = encoded.substring(0, splitPoint).reversed()
        val second = encoded.substring(splitPoint).reversed()
        return (first + second).toByteArray(StandardCharsets.US_ASCII)
    }
}
