
package com.shieldstream.tv.data.moria

import okio.ByteString.Companion.decodeBase64
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets

/**
 * Decodificador del formato incremental .upN de Palantir 3.
 *
 * El formato p3b64 no es Base64 convencional: primero aplica percent-decoding,
 * elimina '?', invierte dos segmentos y después decodifica Base64.
 */
internal object MoriaPatchProtocol {

    fun decode(payload: ByteArray): String {
        val decodedUrl = percentDecode(payload)
        var start = 0
        var end = decodedUrl.size
        while (start < end && decodedUrl[start].toInt().toChar().isWhitespace()) start++
        while (end > start && decodedUrl[end - 1].toInt().toChar().isWhitespace()) end--
        val raw = decodedUrl.copyOfRange(start, end)
            .filter { (it.toInt() and 0xff) != '?'.code }
            .toByteArray()
        val plain = String(raw, StandardCharsets.UTF_8).trimStart('\uFEFF', ' ', '\t', '\r', '\n')
        if (PLAIN_SQL_PREFIX.containsMatchIn(plain)) return plain

        val padding = (4 - raw.size % 4) % 4
        val paddedLength = raw.size + padding
        val splitPoint = paddedLength / 4
        val transformed = ByteArray(paddedLength)
        for (index in 0 until splitPoint) {
            transformed[index] = raw[splitPoint - 1 - index]
        }
        for (index in splitPoint until raw.size) {
            transformed[splitPoint + raw.size - 1 - index] = raw[index]
        }
        for (index in 0 until padding) {
            transformed[raw.size + index] = '='.code.toByte()
        }

        val decoded = String(transformed, StandardCharsets.US_ASCII).decodeBase64()
            ?.toByteArray()
            ?: throw IllegalArgumentException("El parche Moria no contiene p3b64 válido")
        val sql = String(decoded, StandardCharsets.UTF_8)
        require(sql.isNotBlank() && sql.length > 10) { "El parche Moria no contiene SQL" }
        return sql
    }

    /**
     * Separa sentencias sin cortar los punto y coma que aparezcan dentro de
     * literales SQL. Admite comillas simples/dobles, backticks y comentarios.
     */
    fun splitStatements(sql: String): List<String> {
        val result = mutableListOf<String>()
        val current = StringBuilder()
        var single = false
        var double = false
        var backtick = false
        var bracket = false
        var lineComment = false
        var blockComment = false
        var index = 0

        while (index < sql.length) {
            val char = sql[index]
            val next = sql.getOrNull(index + 1)

            if (lineComment) {
                current.append(char)
                if (char == '\n') lineComment = false
                index++
                continue
            }
            if (blockComment) {
                current.append(char)
                if (char == '*' && next == '/') {
                    current.append('/')
                    index += 2
                    blockComment = false
                } else index++
                continue
            }
            if (!single && !double && !backtick && !bracket) {
                if (char == '-' && next == '-') {
                    current.append("--")
                    index += 2
                    lineComment = true
                    continue
                }
                if (char == '/' && next == '*') {
                    current.append("/*")
                    index += 2
                    blockComment = true
                    continue
                }
            }

            when {
                single && char == '\'' && next == '\'' -> {
                    current.append("''")
                    index += 2
                    continue
                }
                double && char == '"' && next == '"' -> {
                    current.append("\"\"")
                    index += 2
                    continue
                }
                backtick && char == '`' && next == '`' -> {
                    current.append("``")
                    index += 2
                    continue
                }
                char == '\'' && !double && !backtick && !bracket -> single = !single
                char == '"' && !single && !backtick && !bracket -> double = !double
                char == '`' && !single && !double && !bracket -> backtick = !backtick
                char == '[' && !single && !double && !backtick -> bracket = true
                char == ']' && bracket -> bracket = false
                char == ';' && !single && !double && !backtick && !bracket -> {
                    current.toString().trim().takeIf(String::isNotEmpty)?.let(result::add)
                    current.setLength(0)
                    index++
                    continue
                }
            }
            current.append(char)
            index++
        }

        require(!single && !double && !backtick && !bracket && !blockComment) {
            "El parche Moria contiene una sentencia SQL incompleta"
        }
        current.toString().trim().takeIf(String::isNotEmpty)?.let(result::add)
        return result
    }

    /**
     * Limita las operaciones remotas a las tablas que forman el catálogo Moria.
     * Un parche desconocido se rechaza sin tocar la base instalada.
     */
    fun validateStatements(statements: List<String>) {
        require(statements.isNotEmpty()) { "El parche Moria está vacío" }
        statements.forEach { statement ->
            val normalized = statement.trim().replace(Regex("\\s+"), " ")
            val allowedInsert = INSERT.matches(normalized)
            val allowedVersionDelete = VERSION_DELETE.matches(normalized)
            val allowedLinkDelete = LINK_DELETE.matches(normalized)

            require(allowedInsert || allowedVersionDelete || allowedLinkDelete) {
                "Operación SQL no permitida en el parche Moria: ${normalized.take(80)}"
            }
        }
    }

    private fun percentDecode(input: ByteArray): ByteArray {
        val output = ByteArrayOutputStream(input.size)
        var index = 0
        while (index < input.size) {
            val value = input[index].toInt() and 0xff
            if (value == '%'.code && index + 2 < input.size) {
                val high = input[index + 1].toInt().toChar().digitToIntOrNull(16)
                val low = input[index + 2].toInt().toChar().digitToIntOrNull(16)
                if (high != null && low != null) {
                    output.write((high shl 4) or low)
                    index += 3
                    continue
                }
            }
            output.write(value)
            index++
        }
        return output.toByteArray()
    }

    private val PLAIN_SQL_PREFIX = Regex(
        "(?is)^\\s*(?:INSERT|UPDATE|DELETE|CREATE|ALTER|DROP|REPLACE|BEGIN|WITH)\\s"
    )

    private val INSERT = Regex(
        "(?is)^INSERT\\s+(?:OR\\s+REPLACE\\s+)?INTO\\s+['\"\u0060]?(?:pelis|series|enlaces_pelis|enlaces_series|version)['\"\u0060]?\\b.*"
    )

    private val VERSION_DELETE = Regex(
        "(?is)^DELETE\\s+FROM\\s+['\"\u0060]?version['\"\u0060]?\\s+WHERE\\b.*"
    )

    /**
     * Solo permite eliminar un enlace concreto de películas o series.
     * No permite condiciones adicionales ni borrados generales.
     */
    private val LINK_DELETE = Regex(
        """(?is)^DELETE\s+FROM\s+[`"']?(?:enlaces_pelis|enlaces_series)[`"']?\s+WHERE\s+link\s*=\s*(?:'[^']*'|"[^"]*"|\?)$"""
    )
}
