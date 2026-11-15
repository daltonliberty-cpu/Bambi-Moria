package com.shieldstream.tv.data.moria

import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/** Datos de catálogo leídos de la base Moria. No contienen credenciales ni datos de la tabla keys. */
data class MoriaCatalogEntry(
    val tmdbId: Long,
    val title: String,
    val overview: String,
    val posterUrl: String?,
    val backdropUrl: String?,
    val category: String?,
    val genres: String?,
    val collection: String?,
    val durationMinutes: Int?,
    val mpaa: String?,
    val releaseDate: String?,
    val trailerUrl: String?,
    val clearLogoUrl: String?,
    val rating: Float?,
    val updated: String?,
)

data class MoriaStreamLink(
    val tmdbId: Long,
    val url: String,
    val quality: String?,
    val audio: String?,
    val info: String?,
    val season: Int? = null,
    val episode: Int? = null,
    val updated: String?,
)

/**
 * Lector de la SQLite de Moria en modo estrictamente solo lectura.
 * La instancia abre y cierra la base en cada operación para no retener descriptores.
 * Nunca consulta la tabla `keys`.
 */
@Singleton
class MoriaDatabaseReader @Inject constructor(
    @ApplicationContext context: Context,
) {
    /** La base se instala en files/moria.cm3; nunca se escribe ni modifica desde el lector. */
    private val databaseFile: File = File(context.filesDir, "moria.cm3")

    fun isAvailable(): Boolean = databaseFile.isFile && databaseFile.canRead()

    fun integrityCheck(): String = readDatabase { db ->
        db.rawQuery("PRAGMA quick_check", null).use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else "no result"
        }
    }

    fun movieCount(): Long = count("pelis")

    fun seriesCount(): Long = count("series")

    fun searchMovies(query: String, limit: Int = DEFAULT_PAGE_SIZE, offset: Int = 0): List<MoriaCatalogEntry> =
        searchCatalog("pelis", query, limit, offset, hasCollection = true)

    fun searchSeries(query: String, limit: Int = DEFAULT_PAGE_SIZE, offset: Int = 0): List<MoriaCatalogEntry> =
        searchCatalog("series", query, limit, offset, hasCollection = false)

    /** Selección aleatoria para la portada; solo devuelve metadatos del catálogo, nunca enlaces. */
    fun randomMovies(limit: Int = 50): List<MoriaCatalogEntry> =
        randomCatalog("pelis", limit, hasCollection = true)

    fun randomSeries(limit: Int = 50): List<MoriaCatalogEntry> =
        randomCatalog("series", limit, hasCollection = false)

    private fun randomCatalog(table: String, limit: Int, hasCollection: Boolean): List<MoriaCatalogEntry> {
        require(table == "pelis" || table == "series")
        val safeLimit = limit.coerceIn(1, MAX_PAGE_SIZE)
        val collection = if (hasCollection) "coleccion" else "NULL AS coleccion"
        val duration = if (table == "pelis") "duration" else "NULL AS duration"
        return readDatabase { db ->
            db.rawQuery(
                """SELECT tmdb, titulo, plot, poster, fondo, categoria, genero, $collection,
                   $duration, mpaa, fecha, trailer, clearlogo, rating, updated
                   FROM $table ORDER BY RANDOM() LIMIT $safeLimit""".trimIndent(),
                null,
            ).use { cursor -> cursor.mapCatalogEntries() }
        }
    }

    fun movie(tmdbId: Long): MoriaCatalogEntry? = catalogEntry("pelis", tmdbId, hasCollection = true)

    fun series(tmdbId: Long): MoriaCatalogEntry? = catalogEntry("series", tmdbId, hasCollection = false)

    fun movieLinks(tmdbId: Long, limit: Int = DEFAULT_LINK_LIMIT): List<MoriaStreamLink> =
        readLinks("enlaces_pelis", tmdbId, limit, includeEpisode = false)

    fun episodeLinks(tmdbId: Long, season: Int, episode: Int, limit: Int = DEFAULT_LINK_LIMIT): List<MoriaStreamLink> =
        readLinks("enlaces_series", tmdbId, limit, includeEpisode = true, season = season, episode = episode)

    private fun count(table: String): Long {
        require(table == "pelis" || table == "series")
        return readDatabase { db ->
            db.rawQuery("SELECT COUNT(*) FROM $table", null).use { cursor ->
                if (cursor.moveToFirst()) cursor.getLong(0) else 0L
            }
        }
    }

    private fun searchCatalog(
        table: String,
        query: String,
        limit: Int,
        offset: Int,
        hasCollection: Boolean,
    ): List<MoriaCatalogEntry> {
        require(table == "pelis" || table == "series")
        val safeLimit = limit.coerceIn(1, MAX_PAGE_SIZE)
        val safeOffset = offset.coerceAtLeast(0)
        val selection = if (query.isBlank()) null else "titulo LIKE ?"
        val args = if (selection == null) null else arrayOf("%${query.trim().take(120)}%")
        val collection = if (hasCollection) "coleccion" else "NULL AS coleccion"
        val duration = if (table == "pelis") "duration" else "NULL AS duration"
        return readDatabase { db ->
            db.rawQuery(
                """SELECT tmdb, titulo, plot, poster, fondo, categoria, genero, $collection,
                   $duration, mpaa, fecha, trailer, clearlogo, rating, updated
                   FROM $table ${if (selection != null) "WHERE $selection" else ""}
                   ORDER BY updated DESC LIMIT $safeLimit OFFSET $safeOffset""".trimIndent(),
                args,
            ).use { cursor -> cursor.mapCatalogEntries() }
        }
    }

    private fun catalogEntry(table: String, tmdbId: Long, hasCollection: Boolean): MoriaCatalogEntry? {
        require(table == "pelis" || table == "series")
        val collection = if (hasCollection) "coleccion" else "NULL AS coleccion"
        val duration = if (table == "pelis") "duration" else "NULL AS duration"
        return readDatabase { db ->
            db.rawQuery(
                """SELECT tmdb, titulo, plot, poster, fondo, categoria, genero, $collection,
                   $duration, mpaa, fecha, trailer, clearlogo, rating, updated
                   FROM $table WHERE tmdb = ? LIMIT 1""".trimIndent(),
                arrayOf(tmdbId.toString()),
            ).use { cursor -> if (cursor.moveToFirst()) cursor.catalogEntry() else null }
        }
    }

    private fun readLinks(
        table: String,
        tmdbId: Long,
        limit: Int,
        includeEpisode: Boolean,
        season: Int? = null,
        episode: Int? = null,
    ): List<MoriaStreamLink> {
        require(table == "enlaces_pelis" || table == "enlaces_series")
        require(!includeEpisode || (season != null && episode != null))
        val safeLimit = limit.coerceIn(1, MAX_LINK_LIMIT)
        val where = if (includeEpisode) "tmdb = ? AND temporada = ? AND episodio = ?" else "tmdb = ?"
        val args = if (includeEpisode) arrayOf(tmdbId.toString(), season.toString(), episode.toString())
                   else arrayOf(tmdbId.toString())
        return readDatabase { db ->
            db.rawQuery(
                """SELECT tmdb, link, calidad, audio, info,
                   ${if (includeEpisode) "temporada, episodio" else "NULL AS temporada, NULL AS episodio"}, updated
                   FROM $table WHERE $where ORDER BY updated DESC LIMIT $safeLimit""".trimIndent(),
                args,
            ).use { cursor ->
                buildList {
                    while (cursor.moveToNext()) {
                        add(
                            MoriaStreamLink(
                                tmdbId = cursor.getLong("tmdb"),
                                url = cursor.getString("link"),
                                quality = cursor.stringOrNull("calidad"),
                                audio = cursor.stringOrNull("audio"),
                                info = cursor.stringOrNull("info"),
                                season = cursor.intOrNull("temporada"),
                                episode = cursor.intOrNull("episodio"),
                                updated = cursor.stringOrNull("updated"),
                            ),
                        )
                    }
                }
            }
        }
    }

    private fun <T> readDatabase(block: (SQLiteDatabase) -> T): T {
        check(isAvailable()) { "La base de datos de Moria no existe o no se puede leer: ${databaseFile.path}" }
        val db = SQLiteDatabase.openDatabase(databaseFile.absolutePath, null, SQLiteDatabase.OPEN_READONLY)
        return try {
            block(db)
        } finally {
            db.close()
        }
    }

    private fun Cursor.mapCatalogEntries(): List<MoriaCatalogEntry> = buildList {
        while (moveToNext()) add(catalogEntry())
    }

    private fun Cursor.catalogEntry() = MoriaCatalogEntry(
        tmdbId = getLong("tmdb"),
        title = getString("titulo"),
        overview = stringOrNull("plot").orEmpty(),
        posterUrl = stringOrNull("poster"),
        backdropUrl = stringOrNull("fondo"),
        category = stringOrNull("categoria"),
        genres = stringOrNull("genero"),
        collection = stringOrNull("coleccion"),
        durationMinutes = intOrNull("duration"),
        mpaa = stringOrNull("mpaa"),
        releaseDate = stringOrNull("fecha"),
        trailerUrl = stringOrNull("trailer"),
        clearLogoUrl = stringOrNull("clearlogo"),
        rating = stringOrNull("rating")?.toFloatOrNull(),
        updated = stringOrNull("updated"),
    )

    private fun Cursor.getLong(column: String): Long = getLong(getColumnIndexOrThrow(column))
    private fun Cursor.getString(column: String): String = getString(getColumnIndexOrThrow(column))
    private fun Cursor.stringOrNull(column: String): String? {
        val index = getColumnIndexOrThrow(column)
        return if (isNull(index)) null else getString(index)
    }
    private fun Cursor.intOrNull(column: String): Int? {
        val index = getColumnIndexOrThrow(column)
        return if (isNull(index)) null else getInt(index)
    }

    private companion object {
        const val DEFAULT_PAGE_SIZE = 50
        const val MAX_PAGE_SIZE = 200
        const val DEFAULT_LINK_LIMIT = 100
        const val MAX_LINK_LIMIT = 500
    }
}
