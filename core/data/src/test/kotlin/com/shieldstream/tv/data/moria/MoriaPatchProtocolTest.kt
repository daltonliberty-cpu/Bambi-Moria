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
        val sql = "INSERT OR REPLACE INTO pelis VALUES(1, 'uno; dos', 'dijo ''hola''');" +
            "DELETE FROM version WHERE version < 563.1;"
        assertEquals(2, MoriaPatchProtocol.splitStatements(sql).size)
    }

    @Test
    fun rejectsStatementsOutsideMoriaTables() {
        assertThrows(IllegalArgumentException::class.java) {
            MoriaPatchProtocol.validateStatements(listOf("ATTACH DATABASE '/tmp/x' AS x"))
        }
    }

    @Test
    fun allowsCurrentMoriaPatchOperations() {
        MoriaPatchProtocol.validateStatements(
            listOf(
                "INSERT OR REPLACE INTO pelis VALUES(1, 'x')",
                "INSERT OR REPLACE INTO series VALUES(2, 'y')",
                "DELETE FROM version WHERE version < 563.1",
            ),
        )
    }

    private fun encodeP3(sql: String): ByteArray {
        val encoded = Base64.getEncoder().encode(sql.toByteArray(StandardCharsets.UTF_8))
        val quarter = encoded.size / 4
        val withoutPadding = encoded.filter { it != '='.code.toByte() }.toByteArray()
        return withoutPadding.take(quarter).reversed().toByteArray() +
            withoutPadding.drop(quarter).reversed().toByteArray()
    }
}
