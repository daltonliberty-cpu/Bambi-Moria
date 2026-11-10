package com.shieldstream.tv.data.moria

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import com.shieldstream.tv.domain.MoriaDatabaseManager
import com.shieldstream.tv.domain.MoriaDatabaseStatus
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

/** Copia y valida la base elegida antes de sustituir la instalada. Nunca consulta la tabla keys. */
@Singleton
class MoriaDatabaseManagerImpl @Inject constructor(
    @ApplicationContext private val context: Context,
) : MoriaDatabaseManager {
    private val target get() = File(context.filesDir, DB_NAME)

    override suspend fun status(): MoriaDatabaseStatus = withContext(Dispatchers.IO) {
        if (!target.isFile) return@withContext MoriaDatabaseStatus(message = "Todavía no hay una base Moria instalada")
        runCatching { inspect(target) }.fold(
            onSuccess = { (movies, series) -> MoriaDatabaseStatus(true, movies, series, "Base Moria instalada y verificada") },
            onFailure = { MoriaDatabaseStatus(message = "La base instalada no supera la comprobación: ${it.message}") },
        )
    }

    override suspend fun importFromUri(uri: String): MoriaDatabaseStatus = withContext(Dispatchers.IO) {
        val temp = File(context.filesDir, "$DB_NAME.importing")
        val backup = File(context.filesDir, "$DB_NAME.previous")
        try {
            val parsed = Uri.parse(uri)
            val input = context.contentResolver.openInputStream(parsed)
                ?: throw IOException("No se pudo abrir el archivo seleccionado")
            input.use { source ->
                temp.outputStream().buffered().use { destination ->
                    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                    var total = 0L
                    while (true) {
                        val read = source.read(buffer)
                        if (read < 0) break
                        total += read
                        if (total > MAX_DATABASE_BYTES) throw IOException("La base supera el límite de 512 MB")
                        destination.write(buffer, 0, read)
                    }
                    destination.flush()
                    if (total < MIN_DATABASE_BYTES) throw IOException("El archivo está vacío o es demasiado pequeño")
                }
            }

            val counts = inspect(temp) // quick_check + tablas/columnas antes de tocar la base anterior
            if (backup.exists() && !backup.delete()) throw IOException("No se pudo limpiar la copia temporal anterior")
            val hadPrevious = target.exists()
            if (hadPrevious && !target.renameTo(backup)) throw IOException("No se pudo proteger la base Moria anterior")
            if (!temp.renameTo(target)) {
                if (hadPrevious) backup.renameTo(target)
                throw IOException("No se pudo instalar la nueva base Moria")
            }
            backup.delete()
            MoriaDatabaseStatus(true, counts.first, counts.second, "Base Moria importada y verificada correctamente")
        } catch (e: Exception) {
            temp.delete()
            if (!target.exists() && backup.exists()) backup.renameTo(target)
            MoriaDatabaseStatus(
                installed = target.isFile,
                message = "No se ha instalado la base: ${e.message ?: "error desconocido"}",
            )
        }
    }

    private fun inspect(file: File): Pair<Long, Long> {
        if (!file.isFile || file.length() < MIN_DATABASE_BYTES) throw IOException("Archivo SQLite no válido")
        val db = SQLiteDatabase.openDatabase(file.absolutePath, null, SQLiteDatabase.OPEN_READONLY)
        try {
            db.rawQuery("PRAGMA quick_check", null).use { cursor ->
                if (!cursor.moveToFirst() || cursor.getString(0) != "ok") throw IOException("SQLite quick_check no ha devuelto OK")
            }
            REQUIRED_COLUMNS.forEach { (table, columns) ->
                val actual = mutableSetOf<String>()
                db.rawQuery("PRAGMA table_info($table)", null).use { cursor ->
                    val nameIndex = cursor.getColumnIndexOrThrow("name")
                    while (cursor.moveToNext()) actual += cursor.getString(nameIndex)
                }
                val missing = columns - actual
                if (missing.isNotEmpty()) throw IOException("Faltan columnas en $table: ${missing.joinToString()}")
            }
            val movies = count(db, "pelis")
            val series = count(db, "series")
            return movies to series
        } finally {
            db.close()
        }
    }

    private fun count(db: SQLiteDatabase, table: String): Long =
        db.rawQuery("SELECT COUNT(*) FROM $table", null).use { cursor ->
            if (cursor.moveToFirst()) cursor.getLong(0) else 0L
        }

    private companion object {
        const val DB_NAME = "moria.cm3"
        const val MIN_DATABASE_BYTES = 100L
        const val MAX_DATABASE_BYTES = 512L * 1024L * 1024L
        val REQUIRED_COLUMNS = mapOf(
            "pelis" to setOf("tmdb", "titulo", "plot", "poster", "fondo", "categoria", "genero", "duration", "updated", "mpaa", "fecha", "trailer", "clearlogo", "rating"),
            "series" to setOf("tmdb", "titulo", "plot", "poster", "fondo", "categoria", "genero", "updated", "mpaa", "fecha", "trailer", "clearlogo", "rating"),
            "enlaces_pelis" to setOf("link", "tmdb", "calidad", "audio", "info", "updated"),
            "enlaces_series" to setOf("link", "tmdb", "temporada", "episodio", "calidad", "audio", "info", "updated"),
        )
    }
}
