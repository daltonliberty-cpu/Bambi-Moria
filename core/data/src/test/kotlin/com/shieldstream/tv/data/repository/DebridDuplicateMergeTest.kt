package com.shieldstream.tv.data.repository

import com.shieldstream.tv.model.HdrType
import com.shieldstream.tv.model.Quality
import com.shieldstream.tv.model.StreamSource
import com.shieldstream.tv.domain.DebridService
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DebridDuplicateMergeTest {
    private fun source(
        id: String,
        hash: String,
        fileIdx: Int?,
        provider: String,
        cached: Boolean,
    ) = StreamSource(
        id = id,
        title = id,
        infoHash = hash,
        fileIdx = fileIdx,
        magnet = "magnet:?xt=urn:btih:$hash",
        quality = Quality.fromName("1080p"),
        hdrType = HdrType.fromName(""),
        sizeBytes = 1L,
        seeders = 1,
        isCached = cached,
        debrid = provider,
        resolveUrl = "https://torrentio.example/resolve/$provider",
    )

    @Test
    fun duplicateReleaseKeepsCachedAccountAndItsExactResolver() {
        val hash = "0123456789012345678901234567890123456789"
        val merged = mergeDebridDuplicates(
            listOf(
                source("rd", hash, 0, "Real-Debrid", false),
                source("tb", hash.uppercase(), 0, "TorBox", true),
                source("pm", hash, 0, "Premiumize", false),
            ),
        )

        assertEquals(3, merged.size)
        val byService = merged.associateBy { it.debrid }
        assertEquals(setOf("Real-Debrid", "TorBox", "Premiumize"), byService.keys)
        assertEquals("https://torrentio.example/resolve/TorBox", byService["TorBox"]?.resolveUrl)
        assertTrue(byService["TorBox"]?.isCached == true)
        assertEquals("https://torrentio.example/resolve/Real-Debrid", byService["Real-Debrid"]?.resolveUrl)
        assertEquals("https://torrentio.example/resolve/Premiumize", byService["Premiumize"]?.resolveUrl)
    }

    @Test
    fun sameTorrentWithDifferentFileIndexesRemainsSeparate() {
        val hash = "0123456789012345678901234567890123456789"
        val merged = mergeDebridDuplicates(
            listOf(
                source("file-0", hash, 0, "Real-Debrid", true),
                source("file-1", hash, 1, "Real-Debrid", true),
            ),
        )

        assertEquals(2, merged.size)
        assertEquals(setOf(0, 1), merged.mapNotNull { it.fileIdx }.toSet())
    }
    @Test
    fun moriaHosterLinksOnlyIncludeProvidersWithHosterUnlockSupport() {
        val hash = "0123456789012345678901234567890123456789"
        val original = source("moria", hash, 0, "Moria", false).copy(
            debridLinkUrl = "https://hoster.example/file",
        )
        val variants = hosterDebridVariants(
            original,
            listOf(DebridService.REAL_DEBRID, DebridService.PREMIUMIZE, DebridService.ALLDEBRID, DebridService.DEBRID_LINK, DebridService.OFFCLOUD),
        )

        assertEquals(
            setOf("Real-Debrid", "Premiumize", "AllDebrid", "Debrid-Link", "Offcloud"),
            variants.mapNotNull { it.debrid }.toSet(),
        )
        assertTrue(variants.all { it.debridLinkUrl == "https://hoster.example/file" })
    }


    @Test
    fun uncachedScraperTorrentFallsBackToAnyConfiguredDebridAccount() {
        val hash = "0123456789012345678901234567890123456789"
        val raw = source("raw", hash, 0, "Scraper", false).copy(resolveUrl = null)
        val providers = listOf(
            DebridService.TORBOX,
            DebridService.PREMIUMIZE,
            DebridService.DEBRID_LINK,
            DebridService.OFFCLOUD,
        )

        providers.forEach { provider ->
            val merged = mergeScraperDebridResults(
                rawSources = listOf(raw),
                bridged = emptyList(),
                torboxCached = emptySet(),
                premiumizeCached = emptySet(),
                offcloudCached = emptySet(),
                preferredFallback = DebridService.REAL_DEBRID,
                configuredServices = listOf(provider),
            )

            assertEquals("Fallback must use configured " + provider.title, provider.title, merged.single().debrid)
        }
    }

    @Test
    fun scraperKeepsExactNonCachedTorrentioAccountForNativeFallback() {
        val hash = "0123456789012345678901234567890123456789"
        val raw = source("raw", hash, 0, "Scraper", false).copy(resolveUrl = null)
        val bridged = source("bridged", hash, 0, "Premiumize", false)

        val merged = mergeScraperDebridResults(
            rawSources = listOf(raw),
            bridged = listOf(bridged),
            torboxCached = emptySet(),
            premiumizeCached = emptySet(),
            offcloudCached = emptySet(),
            preferredFallback = DebridService.ALLDEBRID,
            configuredServices = listOf(DebridService.ALLDEBRID, DebridService.PREMIUMIZE),
        )

        assertEquals("Premiumize", merged.single().debrid)
        assertEquals(bridged.resolveUrl, merged.single().resolveUrl)
    }

    @Test
    fun torboxHosterVariantIsOnlyPublishedAfterCacheConfirmation() {
        val hash = "0123456789012345678901234567890123456789"
        val original = source("moria", hash, 0, "Moria", false).copy(
            debridLinkUrl = "https://hoster.example/file",
        )

        val unavailable = hosterDebridVariants(
            original,
            listOf(DebridService.TORBOX),
            torboxCacheConfirmed = false,
        )
        val cached = hosterDebridVariants(
            original,
            listOf(DebridService.TORBOX),
            torboxCacheConfirmed = true,
        )

        assertTrue(unavailable.isEmpty())
        assertEquals(1, cached.size)
        assertEquals("TorBox", cached.single().debrid)
        assertTrue(cached.single().isCached)
    }

}
