package com.shieldstream.tv.data.moria

import android.content.Context
import android.content.SharedPreferences
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import com.shieldstream.tv.domain.MoriaDatabaseManager
import com.shieldstream.tv.domain.MoriaDatabaseStatus
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/** Copia, actualiza y valida Moria antes de sustituir la base instalada. Nunca consulta la tabla keys. */
@Singleton
class MoriaDatabaseManagerImpl @Inject constructor(
    @ApplicationContext private val context: Context,
) : MoriaDatabaseManager {
    private val target get() = File(context.filesDir, DB_NAME)
    private val operationMutex = Mutex()
    private val remoteSource by lazy { MoriaGitHubCatalogueSource() }
    private val preferences by lazy {
        context.getSharedPreferences("moria_updates", Context.MODE_PRIVATE)
    }

    override suspend fun status(): MoriaDatabaseStatus = withContext(Dispatchers.IO) {
        currentStatus()
    }

    override suspend fun importFromUri(uri: String): MoriaDatabaseStatus =
        withContext(Dispatchers.IO) {
            operationMutex.withLock {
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
                    val counts = inspect(temp)
                    installValidated(temp, backup, counts)
                    MoriaDatabaseStatus(true, counts.first, counts.second, "Base Moria importada y verificada correctamente")
                } catch (e: Exception) {
                    temp.delete()
                    if (!target.exists() && backup.exists()) backup.renameTo(target)
                    currentStatus("No se ha instalado la base: ${e.message ?: "error desconocido"}")
                }
            }
        }

    /** Descarga un snapshot verificado y aplica, en orden, los .upN posteriores a su fecha. */
    /** Comprueba novedades sin descargar la base completa si no hay cambios. */
    override suspend fun checkForUpdatesAutomatically(): MoriaDatabaseStatus =
        withContext(Dispatchers.IO) {
            val now = System.currentTimeMillis()
            val hasValidDatabase = target.isFile && runCatching { inspect(target) }.isSuccess
            val lastCheck = preferences.getLong(KEY_LAST_CHECK, 0L)

            if (hasValidDatabase && now - lastCheck < AUTO_CHECK_INTERVAL_MS) {
                return@withContext currentStatus()
            }

            try {
                val fingerprint = remoteSource.remoteFingerprint()
                val installedFingerprint =
                    preferences.getString(KEY_REMOTE_FINGERPRINT, null)

                if (hasValidDatabase && fingerprint == installedFingerprint) {
                    preferences.edit().putLong(KEY_LAST_CHECK, now).apply()
                    currentStatus()
                } else {
                    val result = updateFromRemote()
                    val confirmedFingerprint =
                        preferences.getString(KEY_REMOTE_FINGERPRINT, null)

                    if (confirmedFingerprint == fingerprint) {
                        preferences.edit().putLong(KEY_LAST_CHECK, now).apply()
                    }
                    result
                }
            } catch (e: Exception) {
                currentStatus("No se pudo comprobar Moria: ${e.message ?: "error desconocido"}")
            }
        }
    override suspend fun updateFromRemote(): MoriaDatabaseStatus = withContext(Dispatchers.IO) {
        operationMutex.withLock {
            val snapshotArchive = File(context.filesDir, "$DB_NAME.snapshot.tmp")
            val tempDatabase = File(context.filesDir, "$DB_NAME.remote.tmp")
            val backup = File(context.filesDir, "$DB_NAME.previous")
            try {
                snapshotArchive.delete()
                tempDatabase.delete()

                val catalogue = remoteSource.discover()
                val snapshotDate = catalogue.snapshot.modifiedAt
                if (!ISO_UTC_DATE.matches(snapshotDate)) {
                    throw IOException("GitHub ha devuelto una fecha de snapshot no válida")
                }

                remoteSource.downloadSnapshot(catalogue.snapshot, snapshotArchive)
                snapshotArchive.inputStream().buffered().use { input ->
                    MoriaSnapshotProtocol.extractDatabase(input, tempDatabase)
                }
                inspect(tempDatabase)

                val applicablePatches = catalogue.patches
                    .filter { patch ->
                        if (!ISO_UTC_DATE.matches(patch.modifiedAt)) {
                            throw IOException("Fecha no válida para el parche ${patch.name}")
                        }
                        patch.modifiedAt > snapshotDate
                    }
                    .sortedBy { it.number ?: throw IOException("Parche sin número: ${it.name}") }

                val numbers = applicablePatches.map { it.number!! }
                if (numbers.distinct().size != numbers.size) {
                    throw IOException("GitHub publica números de parche Moria duplicados")
                }
                for (index in 1 until numbers.size) {
                    if (numbers[index] != numbers[index - 1] + 1) {
                        throw IOException("Falta un parche Moria entre up${numbers[index - 1]} y up${numbers[index]}; se cancela la actualización")
                    }
                }

                if (applicablePatches.isNotEmpty()) {
                    val database = SQLiteDatabase.openDatabase(
                        tempDatabase.absolutePath,
                        null,
                        SQLiteDatabase.OPEN_READWRITE,
                    )
                    try {
                        applicablePatches.forEach { patch ->
                            val sql = MoriaPatchProtocol.decode(remoteSource.downloadPatch(patch))
                            val statements = MoriaPatchProtocol.splitStatements(sql)
                            MoriaPatchProtocol.validateStatements(statements)
                            database.beginTransaction()
                            try {
                                statements.forEach { statement -> database.execSQL(statement) }
                                database.setTransactionSuccessful()
                            } finally {
                                database.endTransaction()
                            }
                        }
                    } finally {
                        database.close()
                    }
                }

                val counts = inspect(tempDatabase)
                installValidated(tempDatabase, backup, counts)
                preferences.edit()
                    .putString(KEY_REMOTE_FINGERPRINT, remoteSource.buildFingerprint(catalogue.snapshot, catalogue.patches))
                    .putString(KEY_LAST_UPDATED_AT, System.currentTimeMillis().toString())
                    .apply()
                MoriaDatabaseStatus(
                    installed = true,
                    movieCount = counts.first,
                    seriesCount = counts.second,
                    message = if (applicablePatches.isEmpty()) {
                        "Catálogo Moria descargado y verificado; no había parches posteriores"
                    } else {
                        "Moria actualizado y verificado correctamente (${applicablePatches.size} parches)"
                    },
                )
            } catch (e: Exception) {
                tempDatabase.delete()
                currentStatus("No se ha actualizado Moria: ${e.message ?: "error desconocido"}")
            } finally {
                snapshotArchive.delete()
                tempDatabase.delete()
            }
        }
    }

    /** Solo se elimina la copia anterior después de validar también la base ya instalada. */
    private fun installValidated(temp: File, backup: File, expected: Pair<Long, Long>) {
        if (backup.exists() && !backup.delete()) {
            throw IOException("No se pudo limpiar la copia de seguridad anterior")
        }
        val hadPrevious = target.exists()
        if (hadPrevious && !target.renameTo(backup)) {
            throw IOException("No se pudo proteger la base Moria anterior")
        }
        if (!temp.renameTo(target)) {
            if (hadPrevious) backup.renameTo(target)
            throw IOException("No se pudo instalar la nueva base Moria")
        }
        try {
            val installedCounts = inspect(target)
            if (installedCounts != expected) throw IOException("La base instalada no coincide con la base validada")
        } catch (error: Exception) {
            target.delete()
            if (hadPrevious && !backup.renameTo(target)) {
                throw IOException("Falló la validación y tampoco se pudo restaurar la base anterior", error)
            }
            throw error
        }
        if (backup.exists()) backup.delete()
    }

    private fun currentStatus(message: String? = null): MoriaDatabaseStatus {
        if (!target.isFile) {
            return MoriaDatabaseStatus(message = message ?: "Todavía no hay una base Moria instalada")
        }
        return runCatching { inspect(target) }.fold(
            onSuccess = { (movies, series) ->
                MoriaDatabaseStatus(
                    installed = true,
                    movieCount = movies,
                    seriesCount = series,
                    message = message ?: "Base Moria instalada y verificada",
                    lastUpdatedAt = preferences.getString(KEY_LAST_UPDATED_AT, null),
                )
            },
            onFailure = {
                MoriaDatabaseStatus(
                    message = message ?: "La base instalada no supera la comprobación: ${it.message}",
                )
            },
        )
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
        const val KEY_LAST_UPDATED_AT = "last_updated_at"
        const val KEY_REMOTE_FINGERPRINT = "remote_fingerprint"
        const val KEY_LAST_CHECK = "last_check"
        const val AUTO_CHECK_INTERVAL_MS = 6 * 60 * 60 * 1000L
        const val DB_NAME = "moria.cm3"
        const val MIN_DATABASE_BYTES = 100L
        const val MAX_DATABASE_BYTES = 512L * 1024L * 1024L
        val ISO_UTC_DATE = Regex("^\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}Z$")
        val REQUIRED_COLUMNS = mapOf(
            "pelis" to setOf("tmdb", "titulo", "plot", "poster", "fondo", "categoria", "genero", "duration", "updated", "mpaa", "fecha", "trailer", "clearlogo", "rating"),
            "series" to setOf("tmdb", "titulo", "plot", "poster", "fondo", "categoria", "genero", "updated", "mpaa", "fecha", "trailer", "clearlogo", "rating"),
            "enlaces_pelis" to setOf("link", "tmdb", "calidad", "audio", "info", "updated"),
            "enlaces_series" to setOf("link", "tmdb", "temporada", "episodio", "calidad", "audio", "info", "updated"),
        )
    }
}
