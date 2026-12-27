package com.shieldstream.tv.data.repository

import com.shieldstream.tv.domain.DebridService
import com.shieldstream.tv.model.HdrType
import com.shieldstream.tv.model.Quality
import com.shieldstream.tv.model.StreamSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MultiDebridScraperMergeTest {
    private val hash = "0123456789012345678901234567890123456789"

    private fun source(
        id: String,
        provider: String? = null,
        cached: Boolean = false,
        hashValue: String = hash,
    ) = StreamSource(
        id = id,
        title = id,
        infoHash = hashValue,
        fileIdx = 0,
        magnet = "magnet:?xt=urn:btih:$hashValue",
        quality = Quality.fromName("1080p"),
        hdrType = HdrType.fromName(""),
        sizeBytes = 1_000L,
        seeders = 12,
        isCached = cached,
        debrid = provider,
        resolveUrl = provider?.let { "https://torrentio.example/resolve/$it" },
    )

    @Test
    fun cachedTorrentioBridgeKeepsExactProviderAndScraperMetadata() {
        val raw = source("scraper-release")
        val bridged = source("torrentio-release", "Premiumize", true, hash.uppercase())

        val result = mergeScraperDebridResults(
            rawSources = listOf(raw),
            bridged = listOf(bridged),
            torboxCached = setOf(hash),
            premiumizeCached = emptySet(),
            offcloudCached = emptySet(),
            preferredFallback = DebridService.ALLDEBRID,
            configuredServices = listOf(DebridService.ALLDEBRID, DebridService.PREMIUMIZE),
        )

        assertEquals(1, result.size)
        assertEquals("Premiumize", result.single().debrid)
        assertEquals(bridged.resolveUrl, result.single().resolveUrl)
        assertEquals(raw.id, result.single().id)
        assertEquals(raw.title, result.single().title)
        assertTrue(result.single().isCached)
    }

    @Test
    fun nativeCacheProvidersAreAssociatedOnlyWhenTheirCacheConfirmsHash() {
        val raw = source("release")
        val result = mergeScraperDebridResults(
            rawSources = listOf(raw),
            bridged = emptyList(),
            torboxCached = emptySet(),
            premiumizeCached = emptySet(),
            offcloudCached = setOf(hash),
            preferredFallback = DebridService.REAL_DEBRID,
            configuredServices = listOf(DebridService.OFFCLOUD, DebridService.REAL_DEBRID),
        )

        assertEquals("Offcloud", result.single().debrid)
        assertTrue(result.single().isCached)
        assertEquals(null, result.single().resolveUrl)
    }

    @Test
    fun uncachedTorrentioBridgeIsKeptBeforeNativeFallback() {
        val raw = source("scraper-release")
        val bridged = source("torrentio-release", "Real-Debrid", false)

        val result = mergeScraperDebridResults(
            rawSources = listOf(raw),
            bridged = listOf(bridged),
            torboxCached = emptySet(),
            premiumizeCached = emptySet(),
            offcloudCached = emptySet(),
            preferredFallback = DebridService.ALLDEBRID,
            configuredServices = listOf(DebridService.ALLDEBRID, DebridService.REAL_DEBRID),
        )

        assertEquals("Real-Debrid", result.single().debrid)
        assertFalse(result.single().isCached)
        assertEquals(bridged.resolveUrl, result.single().resolveUrl)
    }

    @Test
    fun moriaHosterLinksCreateRealDebridAllDebridAndDebridLinkVariants() {
        val original = source("moria-host", provider = null).copy(
            debridLinkUrl = "https://hoster.example/video",
            debrid = null,
        )

        val variants = hosterDebridVariants(
            original,
            listOf(
                DebridService.REAL_DEBRID,
                DebridService.TORBOX,
                DebridService.PREMIUMIZE,
                DebridService.ALLDEBRID,
                DebridService.DEBRID_LINK,
                DebridService.OFFCLOUD,
            ),
        )

        assertEquals(listOf("Real-Debrid", "AllDebrid", "Debrid-Link"), variants.map { it.debrid })
        assertEquals(listOf("RD", "AD", "DL"), variants.map { it.id.substringAfterLast(':') })
        assertTrue(variants.all { it.debridLinkUrl == original.debridLinkUrl })
    }

    @Test
    fun catalogSnapshotKeepsMoriaHosterVariantsForDifferentDebridAccounts() {
        val original = source("moria-host").copy(
            provider = "Moria",
            debridLinkUrl = "https://hoster.example/video",
        )
        val rd = original.copy(id = "moria-host:RD", debrid = "Real-Debrid")
        val ad = original.copy(id = "moria-host:AD", debrid = "AllDebrid")
        val rdDuplicate = rd.copy(title = "duplicate label")

        val result = distinctCatalogStreamSources(listOf(rd, ad, rdDuplicate))

        assertEquals(2, result.size)
        assertEquals(setOf("Real-Debrid", "AllDebrid"), result.mapNotNull { it.debrid }.toSet())
    }

    @Test
    fun torboxHosterVariantIsCreatedOnlyAfterCacheConfirmation() {
        val original = source("moria-host").copy(debridLinkUrl = "https://hoster.example/video")
        val services = listOf(DebridService.REAL_DEBRID, DebridService.ALLDEBRID, DebridService.TORBOX)

        val notCached = hosterDebridVariants(original, services)
        val cached = hosterDebridVariants(original, services, torboxCacheConfirmed = true)

        assertEquals(listOf("Real-Debrid", "AllDebrid"), notCached.map { it.debrid })
        assertEquals(listOf("Real-Debrid", "AllDebrid", "TorBox"), cached.map { it.debrid })
        assertTrue(cached.single { it.debrid == "TorBox" }.isCached)
    }

    @Test
    fun moriaHosterLinksAreOmittedWhenNoSupportedHosterProviderIsConfigured() {
        val original = source("moria-host").copy(debridLinkUrl = "https://hoster.example/video")
        val variants = hosterDebridVariants(
            original,
            listOf(DebridService.TORBOX, DebridService.PREMIUMIZE, DebridService.OFFCLOUD),
        )
        assertTrue(variants.isEmpty())
    }

    @Test
    fun scraperFallbackCanSelectDebridLinkWhenItIsTheConfiguredAccount() {
        val raw = source("release")
        val result = mergeScraperDebridResults(
            rawSources = listOf(raw),
            bridged = emptyList(),
            torboxCached = emptySet(),
            premiumizeCached = emptySet(),
            offcloudCached = emptySet(),
            preferredFallback = DebridService.DEBRID_LINK,
            configuredServices = listOf(DebridService.DEBRID_LINK),
        )

        assertEquals("Debrid-Link", result.single().debrid)
        assertFalse(result.single().isCached)
        assertEquals(null, result.single().resolveUrl)
    }

    @Test
    fun scraperFallbackUsesPreferredAccountAndThenOtherConfiguredAccount() {
        val raw = source("release")
        val alldebridPreferred = mergeScraperDebridResults(
            listOf(raw), emptyList(), emptySet(), emptySet(), emptySet(),
            DebridService.ALLDEBRID,
            listOf(DebridService.REAL_DEBRID, DebridService.ALLDEBRID),
        )
        val realDebridFallback = mergeScraperDebridResults(
            listOf(raw), emptyList(), emptySet(), emptySet(), emptySet(),
            DebridService.ALLDEBRID,
            listOf(DebridService.REAL_DEBRID),
        )
        val anyConfiguredFallback = mergeScraperDebridResults(
            listOf(raw), emptyList(), emptySet(), emptySet(), emptySet(),
            DebridService.REAL_DEBRID,
            listOf(DebridService.TORBOX, DebridService.PREMIUMIZE),
        )

        assertEquals("AllDebrid", alldebridPreferred.single().debrid)
        assertEquals("Real-Debrid", realDebridFallback.single().debrid)
        assertEquals("TorBox", anyConfiguredFallback.single().debrid)
    }
}
