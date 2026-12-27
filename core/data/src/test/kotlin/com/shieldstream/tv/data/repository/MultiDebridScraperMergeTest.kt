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
    fun mergeDebridDuplicatesKeepsSameHashForDifferentServicesAndPrefersCachedWithinService() {
        val raw = source("release", "AllDebrid", false)
        val alldebridCached = source("release-ad-cached", "AllDebrid", true)
        val torbox = source("release-torbox", "TorBox", true)

        val result = mergeDebridDuplicates(listOf(raw, alldebridCached, torbox))

        assertEquals(2, result.size)
        assertTrue(result.single { it.debrid == "AllDebrid" }.isCached)
        assertTrue(result.single { it.debrid == "TorBox" }.isCached)
    }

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
            configuredServices = listOf(DebridService.ALLDEBRID, DebridService.PREMIUMIZE, DebridService.TORBOX),
        )

        assertEquals(2, result.size)
        val premiumize = result.single { it.debrid == "Premiumize" }
        val torbox = result.single { it.debrid == "TorBox" }
        assertEquals(bridged.resolveUrl, premiumize.resolveUrl)
        assertEquals(raw.id, premiumize.id)
        assertEquals(raw.title, premiumize.title)
        assertTrue(premiumize.isCached)
        assertTrue(torbox.isCached)
        assertEquals(null, torbox.resolveUrl)
    }


    @Test
    fun keepsEveryCachedTorrentioAccountVariantForTheSameHash() {
        val raw = source("scraper-release")
        val realDebrid = source("rd-result", "Real-Debrid", true)
        val allDebrid = source("ad-result", "AllDebrid", true)

        val result = mergeScraperDebridResults(
            rawSources = listOf(raw),
            bridged = listOf(realDebrid, allDebrid),
            torboxCached = emptySet(),
            premiumizeCached = emptySet(),
            offcloudCached = emptySet(),
            preferredFallback = DebridService.ALLDEBRID,
            configuredServices = listOf(DebridService.REAL_DEBRID, DebridService.ALLDEBRID),
        )

        assertEquals(setOf("Real-Debrid", "AllDebrid"), result.mapNotNull { it.debrid }.toSet())
        assertEquals(2, result.size)
        assertTrue(result.all { it.isCached })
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
    fun moriaHosterLinksCreateOnlySupportedHosterResolverVariants() {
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

        assertEquals(listOf("Real-Debrid", "Premiumize", "AllDebrid", "Debrid-Link", "Offcloud"), variants.map { it.debrid })
        assertEquals(listOf("RD", "PM", "AD", "DL", "OC"), variants.map { it.id.substringAfterLast(':') })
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
    fun moriaHosterLinksAreOmittedWhenOnlyUncachedTorBoxIsConfigured() {
        val original = source("moria-host").copy(debridLinkUrl = "https://hoster.example/video")
        val variants = hosterDebridVariants(
            original,
            listOf(DebridService.TORBOX),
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
