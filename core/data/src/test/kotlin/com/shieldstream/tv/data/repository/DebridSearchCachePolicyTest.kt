package com.shieldstream.tv.data.repository

import com.shieldstream.tv.domain.DebridService
import com.shieldstream.tv.model.HdrType
import com.shieldstream.tv.model.Quality
import com.shieldstream.tv.model.StreamSource
import org.junit.Assert.assertEquals
import org.junit.Test

class DebridSearchCachePolicyTest {
    private fun source(id: String, cached: Boolean) = StreamSource(
        id = id,
        title = id,
        infoHash = id.padEnd(40, 'a').take(40),
        fileIdx = 0,
        magnet = "magnet:?xt=urn:btih:${id.padEnd(40, 'a').take(40)}",
        quality = Quality.fromName("1080p"),
        hdrType = HdrType.fromName(""),
        sizeBytes = 1L,
        seeders = 1,
        isCached = cached,
    )

    @Test
    fun everyProviderKeepsUncachedAlternativesForItsNativeDownloader() {
        val cached = source("cached", true)
        val uncached = source("uncached", false)
        val results = listOf(cached, uncached)

        listOf(DebridService.TORBOX, DebridService.PREMIUMIZE, DebridService.OFFCLOUD).forEach { service ->
            assertEquals(service.title, results, results.filterForDebridCachePolicy(service))
        }
    }

    @Test
    fun allDebridProvidersKeepUncachedAlternatives() {
        val results = listOf(source("cached", true), source("uncached", false))

        assertEquals(results, results.filterForDebridCachePolicy(DebridService.REAL_DEBRID))
        assertEquals(results, results.filterForDebridCachePolicy(DebridService.ALLDEBRID))
        assertEquals(results, results.filterForDebridCachePolicy(DebridService.DEBRID_LINK))
    }
}
