package com.shieldstream.tv.domain

/** Estado de la base local de Moria. */
data class MoriaDatabaseStatus(
    val installed: Boolean = false,
    val movieCount: Long = 0,
    val seriesCount: Long = 0,
    val message: String? = null,
    val busy: Boolean = false,
    val lastUpdatedAt: String? = null,
)

/** Imports a local SQLite database or updates the catalogue remotely. */
interface MoriaDatabaseManager {
    suspend fun status(): MoriaDatabaseStatus
    suspend fun importFromUri(uri: String): MoriaDatabaseStatus
    suspend fun updateFromRemote(): MoriaDatabaseStatus
    suspend fun checkForUpdatesAutomatically(): MoriaDatabaseStatus
}
