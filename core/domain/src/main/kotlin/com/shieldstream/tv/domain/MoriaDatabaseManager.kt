package com.shieldstream.tv.domain

/** Estado de la base local de Moria. */
data class MoriaDatabaseStatus(
    val installed: Boolean = false,
    val movieCount: Long = 0,
    val seriesCount: Long = 0,
    val message: String? = null,
    val busy: Boolean = false,
)

/** Importa una SQLite elegida por el usuario al almacenamiento privado de Bambi. */
interface MoriaDatabaseManager {
    suspend fun status(): MoriaDatabaseStatus
    suspend fun importFromUri(uri: String): MoriaDatabaseStatus
}
