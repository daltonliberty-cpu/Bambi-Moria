package com.shieldstream.tv.domain

import com.shieldstream.tv.model.CatalogItem

data class TelegramCatalogPage(
    val items: List<CatalogItem>,
    val total: Int,
    val offset: Int,
    val limit: Int,
)

interface TelegramCatalogRepository {
    suspend fun catalog(limit: Int = 48, offset: Int = 0, query: String? = null): TelegramCatalogPage
    suspend fun resolvePlayback(itemId: String): String
}
