package com.shieldstream.tv.domain

import com.shieldstream.tv.model.HdrType
import com.shieldstream.tv.model.Quality
import com.shieldstream.tv.model.StreamSource
import com.shieldstream.tv.model.RdTorrentFile
import com.shieldstream.tv.model.RdTorrentInfo
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ResolveStreamUseCaseTest {
    private class FakeRealDebrid : RealDebridRepository {
        var calls = 0
        var unrestrictCalls = 0
        var selectedFileIds: List<Int> = emptyList()
        var unrestrictedLink: String? = null
        var torrentInfos: MutableList<RdTorrentInfo> = mutableListOf()
        override suspend fun validateToken(token: String) = true
        override suspend fun cachedHashes(): Set<String> = emptySet()
        override suspend fun findDownloaded(infoHash: String): String? { calls++; return null }
        override suspend fun addMagnet(magnet: String): String { calls++; return "torrent" }
        override suspend fun torrentInfo(torrentId: String): RdTorrentInfo =
            torrentInfos.removeAt(0)
        override suspend fun selectFiles(torrentId: String, fileIds: List<Int>) {
            selectedFileIds = fileIds
        }
        override fun isBlocked(infoHash: String) = false
        override suspend fun deleteTorrent(torrentId: String) = Unit
        override suspend fun unrestrict(link: String): String {
            unrestrictCalls++
            unrestrictedLink = link
            return "https://rd.example/video.mkv"
        }
    }

    private class FakeTorrentio : TorrentioLinkResolver {
        var calls = 0
        var lastService: String? = null
        var nextResult: DebridLink = DebridLink.Ready("https://cdn.example/video.mkv")
        override suspend fun resolve(url: String, service: String): DebridLink {
            calls++
            lastService = service
            return nextResult
        }
    }

    private class FakeAllDebrid : AllDebridLinkResolver {
        var calls = 0
        override suspend fun resolve(url: String): String { calls++; return "https://alldebrid.example/video.mkv" }
    }

    private class FakeAllDebridMagnets : AllDebridMagnetResolver {
        var calls = 0
        override suspend fun resolve(source: StreamSource): String {
            calls++
            return "https://alldebrid.example/video.mkv"
        }
        override suspend fun resolvePelis(url: String): String = url
    }

    private class FakeTorBox : TorBoxLinkResolver {
        var calls = 0
        var hosterCalls = 0
        override suspend fun cachedHashes(infoHashes: List<String>) = infoHashes.toSet()
        override suspend fun resolve(source: StreamSource): String {
            calls++
            return "https://torbox.example/video.mkv"
        }
        override suspend fun cachedHosterLinks(urls: List<String>) = urls.toSet()
        override suspend fun resolveHoster(url: String, source: StreamSource): String {
            hosterCalls++
            return "https://torbox.example/hoster-video.mkv"
        }
    }

    private class FakePremiumize : PremiumizeLinkResolver {
        var calls = 0
        var hosterCalls = 0
        override suspend fun cachedHashes(infoHashes: List<String>) = infoHashes.toSet()
        override suspend fun resolve(source: StreamSource): String {
            calls++
            return "https://premiumize.example/video.mkv"
        }
        override suspend fun resolveHoster(url: String, source: StreamSource): String {
            hosterCalls++
            return "https://premiumize.example/hoster-video.mkv"
        }
    }


    private class FakeDebridLink : DebridLinkMagnetResolver {
        var calls = 0
        var hosterCalls = 0
        override suspend fun resolve(source: StreamSource): String {
            calls++
            return "https://debridlink.example/video.mkv"
        }
        override suspend fun resolveHoster(url: String, source: StreamSource): String {
            hosterCalls++
            return "https://debridlink.example/hoster-video.mkv"
        }
    }

    private class FakeOffcloud : OffcloudLinkResolver {
        var calls = 0
        var hosterCalls = 0
        override suspend fun cachedHashes(infoHashes: List<String>) = infoHashes.toSet()
        override suspend fun resolve(source: StreamSource): String {
            calls++
            return "https://offcloud.example/video.mkv"
        }
        override suspend fun resolveHoster(url: String, source: StreamSource): String {
            hosterCalls++
            return "https://offcloud.example/hoster-video.mkv"
        }
    }

    private fun useCase(
        rd: FakeRealDebrid = FakeRealDebrid(),
        torrentio: FakeTorrentio = FakeTorrentio(),
        allDebrid: FakeAllDebridMagnets = FakeAllDebridMagnets(),
        premiumize: FakePremiumize = FakePremiumize(),
        torbox: FakeTorBox = FakeTorBox(),
        offcloud: FakeOffcloud = FakeOffcloud(),
        debridLink: FakeDebridLink? = FakeDebridLink(),
    ) = ResolveStreamUseCase(rd, torrentio, FakeAllDebrid(), allDebrid, premiumize, torbox, offcloud, debridLink)

    private fun source(
        provider: String? = null,
        debrid: String? = null,
        resolveUrl: String? = null,
    ) = StreamSource(
        id = "test",
        title = "Test 1080p",
        infoHash = "0123456789012345678901234567890123456789",
        fileIdx = 0,
        magnet = "magnet:?xt=urn:btih:0123456789012345678901234567890123456789",
        quality = Quality.fromName("1080p"),
        hdrType = HdrType.fromName(""),
        sizeBytes = 1L,
        seeders = 1,
        isCached = true,
        resolveUrl = resolveUrl,
        debrid = debrid,
        sourceProvider = provider,
    )

    @Test
    fun realDebridSelectsTorrentioFileIndexFromOriginalFileList() = runBlocking {
        val files = listOf(
            RdTorrentFile(1, "readme.nfo", 10L, false, null),
            RdTorrentFile(2, "Season 01/Episode 01.mkv", 1_000L, false, null),
            RdTorrentFile(3, "Season 01/Episode 02.mkv", 2_000L, false, null),
        )
        val rd = FakeRealDebrid().apply {
            torrentInfos = mutableListOf(
                RdTorrentInfo("torrent", "0123456789012345678901234567890123456789",
                    RdTorrentInfo.STATUS_WAITING_SELECTION, files, emptyList()),
                RdTorrentInfo("torrent", "0123456789012345678901234567890123456789",
                    RdTorrentInfo.STATUS_DOWNLOADED,
                    files.map { it.copy(selected = it.id == 3) },
                    listOf("https://rd.example/episode-02")),
            )
        }

        val states = useCase(rd = rd)
            .invoke(source().copy(fileIdx = 2))
            .toList()

        assertTrue(states.last() is ResolveState.Ready)
        assertEquals(listOf(3), rd.selectedFileIds)
        assertEquals("https://rd.example/episode-02", rd.unrestrictedLink)
    }

    @Test
    fun resolveUrlUsesTaggedDebridBeforeLegacyPeerflixRoute() = runBlocking {
        val rd = FakeRealDebrid()
        val torrentio = FakeTorrentio()
        val allDebrid = FakeAllDebridMagnets()
        val useCase = useCase(rd, torrentio, allDebrid)

        val states = useCase(source(provider = "PEERFLIX", debrid = "TorBox", resolveUrl = "https://torrentio.example/resolve")).toList()

        assertTrue(states.last() is ResolveState.Ready)
        assertEquals(1, torrentio.calls)
        assertEquals("TorBox", torrentio.lastService)
        assertEquals(0, allDebrid.calls)
        assertEquals(0, rd.calls)
    }

    @Test
    fun everyExplicitDebridResolveUrlUsesItsOwnProvider() = runBlocking {
        DebridService.entries.filterNot { it == DebridService.DEBRID_LINK }.forEach { service ->
            val rd = FakeRealDebrid()
            val torrentio = FakeTorrentio()
            val allDebrid = FakeAllDebridMagnets()
            val useCase = useCase(rd, torrentio, allDebrid)

            val states = useCase(
                source(provider = "KNABEN", debrid = service.title, resolveUrl = "https://torrentio.example/resolve"),
            ).toList()

            assertTrue("${service.title} should resolve", states.last() is ResolveState.Ready)
            assertEquals(service.title, torrentio.lastService)
            assertEquals(1, torrentio.calls)
            assertEquals(0, allDebrid.calls)
            assertEquals(0, rd.calls)
        }
    }


    @Test
    fun torrentioFailureFallsBackToNativeTorBoxDownload() = runBlocking {
        val torrentio = FakeTorrentio().apply {
            nextResult = DebridLink.Problem("not cached", notCached = true)
        }
        val torbox = FakeTorBox()
        val states = useCase(torrentio = torrentio, torbox = torbox)
            .invoke(source(provider = "KNABEN", debrid = "TorBox", resolveUrl = "https://torrentio.example/resolve").copy(isCached = false))
            .toList()

        assertTrue(states.last() is ResolveState.Ready)
        assertEquals(1, torrentio.calls)
        assertEquals(1, torbox.calls)
    }

    @Test
    fun torrentioFailureFallsBackToNativeAllDebridMagnetDownload() = runBlocking {
        val torrentio = FakeTorrentio().apply {
            nextResult = DebridLink.Problem("not cached", notCached = true)
        }
        val allDebrid = FakeAllDebridMagnets()
        val states = useCase(torrentio = torrentio, allDebrid = allDebrid)
            .invoke(source(provider = "KNABEN", debrid = "AllDebrid", resolveUrl = "https://torrentio.example/resolve").copy(isCached = false))
            .toList()

        assertTrue(states.last() is ResolveState.Ready)
        assertEquals(1, torrentio.calls)
        assertEquals(1, allDebrid.calls)
    }

    @Test
    fun explicitAllDebridTagIsHonoredForAnyScraper() = runBlocking {
        val rd = FakeRealDebrid()
        val torrentio = FakeTorrentio()
        val allDebrid = FakeAllDebridMagnets()
        val states = useCase(rd, torrentio, allDebrid).invoke(source(provider = "KNABEN", debrid = "AllDebrid")).toList()

        assertTrue(states.last() is ResolveState.Ready)
        assertEquals(1, allDebrid.calls)
        assertEquals(0, rd.calls)
        assertEquals(0, torrentio.calls)
    }

    @Test
    fun pelisPlaybackUsesItsOwnProviderResolutionAndDoesNotOverrideWithDplusKeys() = runBlocking {
        val rd = FakeRealDebrid()
        val torrentio = FakeTorrentio()
        val allDebridMagnets = FakeAllDebridMagnets()
        val states = useCase(rd = rd, torrentio = torrentio, allDebrid = allDebridMagnets)
            .invoke(source().copy(pelisPlayUrl = "https://pelis-addon.com/play/test"))
            .toList()

        assertTrue(states.last() is ResolveState.Ready)
        assertEquals(1, torrentio.calls)
        assertEquals("PeLis", torrentio.lastService)
        assertEquals(0, rd.unrestrictCalls)
        assertEquals(0, allDebridMagnets.calls)
    }

    @Test
    fun cachedMoriaHosterVariantTaggedTorBoxUsesCacheOnlyWebDlResolver() = runBlocking {
        val torbox = FakeTorBox()
        val source = source(debrid = "TorBox").copy(
            debridLinkUrl = "https://hoster.example/video",
            isCached = true,
        )
        val states = useCase(torbox = torbox).invoke(source).toList()

        assertTrue(states.last() is ResolveState.Ready)
        assertEquals(1, torbox.hosterCalls)
        assertEquals(0, torbox.calls)
    }

    @Test
    fun moriaHosterVariantTaggedRealDebridUsesRealDebridUnrestrict() = runBlocking {
        val rd = FakeRealDebrid()
        val torrentio = FakeTorrentio()
        val allDebridLink = FakeAllDebrid()
        val states = ResolveStreamUseCase(
            rd, torrentio, allDebridLink, FakeAllDebridMagnets(),
            FakePremiumize(), FakeTorBox(), FakeOffcloud(),
        ).invoke(source(debrid = "Real-Debrid").copy(debridLinkUrl = "https://hoster.example/video")).toList()

        assertTrue(states.last() is ResolveState.Ready)
        assertEquals(1, rd.unrestrictCalls)
        assertEquals(0, allDebridLink.calls)
        assertEquals(0, torrentio.calls)
    }

    @Test
    fun moriaHosterVariantTaggedAllDebridUsesAllDebridUnlocker() = runBlocking {
        val rd = FakeRealDebrid()
        val torrentio = FakeTorrentio()
        val allDebridLink = FakeAllDebrid()
        val states = ResolveStreamUseCase(
            rd, torrentio, allDebridLink, FakeAllDebridMagnets(),
            FakePremiumize(), FakeTorBox(), FakeOffcloud(),
        ).invoke(source(debrid = "AllDebrid").copy(debridLinkUrl = "https://hoster.example/video")).toList()

        assertTrue(states.last() is ResolveState.Ready)
        assertEquals(1, allDebridLink.calls)
        assertEquals(0, rd.unrestrictCalls)
        assertEquals(0, torrentio.calls)
    }

    @Test
    fun premiumizeMoriaHosterVariantUsesNativeHosterResolver() = runBlocking {
        val premiumize = FakePremiumize()
        val states = useCase(premiumize = premiumize)
            .invoke(source(debrid = "Premiumize").copy(debridLinkUrl = "https://hoster.example/file.mkv")).toList()
        assertTrue(states.last() is ResolveState.Ready)
        assertEquals(1, premiumize.hosterCalls)
    }

    @Test
    fun offcloudMoriaHosterVariantUsesCloudHosterResolver() = runBlocking {
        val offcloud = FakeOffcloud()
        val states = useCase(offcloud = offcloud)
            .invoke(source(debrid = "Offcloud").copy(debridLinkUrl = "https://hoster.example/file.mkv")).toList()
        assertTrue(states.last() is ResolveState.Ready)
        assertEquals(1, offcloud.hosterCalls)
    }

    @Test
    fun debridLinkMoriaHosterVariantUsesDownloaderUnlockEndpoint() = runBlocking {
        val debridLink = FakeDebridLink()
        val states = useCase(debridLink = debridLink)
            .invoke(source(debrid = "Debrid-Link").copy(debridLinkUrl = "https://hoster.example/file.mkv")).toList()
        assertTrue(states.last() is ResolveState.Ready)
        assertEquals(1, debridLink.hosterCalls)
        assertEquals(0, debridLink.calls)
    }

    @Test
    fun premiumizeUsesNativeResolverWhenTorrentioHasNoResolveUrl() = runBlocking {
        val rd = FakeRealDebrid()
        val torrentio = FakeTorrentio()
        val premiumize = FakePremiumize()
        val states = useCase(rd = rd, torrentio = torrentio, premiumize = premiumize)
            .invoke(source(provider = "KNABEN", debrid = "Premiumize")).toList()

        assertTrue(states.last() is ResolveState.Ready)
        assertEquals(1, premiumize.calls)
        assertEquals(0, torrentio.calls)
        assertEquals(0, rd.calls)
    }


    @Test
    fun explicitlyTaggedDebridLinkUsesSeedboxResolverEvenWhenNotCached() = runBlocking {
        val rd = FakeRealDebrid()
        val torrentio = FakeTorrentio()
        val debridLink = FakeDebridLink()
        val states = ResolveStreamUseCase(
            rd, torrentio, FakeAllDebrid(), FakeAllDebridMagnets(),
            FakePremiumize(), FakeTorBox(), FakeOffcloud(), debridLink,
        ).invoke(source(provider = "KNABEN", debrid = "Debrid-Link", resolveUrl = "https://torrentio.example/resolve").copy(isCached = false)).toList()

        assertTrue(states.last() is ResolveState.Ready)
        assertEquals(1, debridLink.calls)
        assertEquals(0, torrentio.calls)
        assertEquals(0, rd.calls)
    }

    @Test
    fun uncachedDebridLinkUsesItsNativeSeedboxResolverInsteadOfTorrentio() = runBlocking {
        val rd = FakeRealDebrid()
        val torrentio = FakeTorrentio()
        val debridLink = FakeDebridLink()
        val states = useCase(rd = rd, torrentio = torrentio, debridLink = debridLink)
            .invoke(source(provider = "KNABEN", debrid = "Debrid-Link", resolveUrl = "https://torrentio.example/resolve").copy(isCached = false))
            .toList()

        assertTrue(states.last() is ResolveState.Ready)
        assertEquals(1, debridLink.calls)
        assertEquals(0, torrentio.calls)
        assertEquals(0, rd.calls)
    }

    @Test
    fun torboxUsesNativeResolverWhenTorrentioHasNoResolveUrl() = runBlocking {
        val rd = FakeRealDebrid()
        val torrentio = FakeTorrentio()
        val torbox = FakeTorBox()
        val states = useCase(rd = rd, torrentio = torrentio, torbox = torbox)
            .invoke(source(provider = "KNABEN", debrid = "TorBox")).toList()

        assertTrue(states.last() is ResolveState.Ready)
        assertEquals(1, torbox.calls)
        assertEquals(0, torrentio.calls)
        assertEquals(0, rd.calls)
    }

    @Test
    fun offcloudUsesNativeResolverWhenTorrentioHasNoResolveUrl() = runBlocking {
        val rd = FakeRealDebrid()
        val torrentio = FakeTorrentio()
        val offcloud = FakeOffcloud()
        val states = useCase(rd = rd, torrentio = torrentio, offcloud = offcloud)
            .invoke(source(provider = "KNABEN", debrid = "Offcloud")).toList()

        assertTrue(states.last() is ResolveState.Ready)
        assertEquals(1, offcloud.calls)
        assertEquals(0, torrentio.calls)
        assertEquals(0, rd.calls)
    }

    @Test
    fun offcloudTaggedResolveUrlUsesItsExactTorrentioResolver() = runBlocking {
        val rd = FakeRealDebrid()
        val torrentio = FakeTorrentio()
        val states = useCase(rd = rd, torrentio = torrentio)
            .invoke(source(provider = "KNABEN", debrid = "Offcloud", resolveUrl = "https://torrentio.example/resolve").copy(isCached = false))
            .toList()

        assertTrue(states.last() is ResolveState.Ready)
        assertEquals(1, torrentio.calls)
        assertEquals("Offcloud", torrentio.lastService)
        assertEquals(0, rd.calls)
    }

    @Test
    fun directUrlsAreAcceptedForResolvedProvidersButNotUsedToBypassDebridLinkSeedbox() = runBlocking {
        listOf("Debrid-Link", "TorBox", "Premiumize", "Offcloud").forEach { provider ->
            val rd = FakeRealDebrid()
            val torrentio = FakeTorrentio()
            val torbox = FakeTorBox()
            val premiumize = FakePremiumize()
            val offcloud = FakeOffcloud()
            val debridLink = FakeDebridLink()
            val states = useCase(
                rd = rd,
                torrentio = torrentio,
                torbox = torbox,
                premiumize = premiumize,
                offcloud = offcloud,
                debridLink = debridLink,
            ).invoke(
                source(provider = "AIOSTREAMS", debrid = provider)
                    .copy(isCached = false, directUrl = "https://cdn.example/uncached.mkv"),
            ).toList()

            if (provider == "Debrid-Link") {
                assertTrue("Debrid-Link must use its seedbox resolver", states.last() is ResolveState.Ready)
            } else {
                assertTrue("$provider already has a resolved direct URL", states.last() is ResolveState.Ready)
            }
            assertEquals(0, rd.calls)
            assertEquals(0, torrentio.calls)
            assertEquals(0, torbox.calls)
            assertEquals(0, premiumize.calls)
            assertEquals(0, offcloud.calls)
            if (provider == "Debrid-Link") assertEquals(1, debridLink.calls)
        }
    }

    @Test
    fun aioStreamsResolvedUrlFollowsAddonRedirectWithoutUsingDplusDebridAccounts() = runBlocking {
        val rd = FakeRealDebrid()
        val torrentio = FakeTorrentio()
        val allDebrid = FakeAllDebridMagnets()
        val torbox = FakeTorBox()
        val premiumize = FakePremiumize()
        val offcloud = FakeOffcloud()
        val debridLink = FakeDebridLink()
        val addonUrl = "https://aio.example/stream/movie/tt1234567"

        val states = useCase(
            rd = rd,
            torrentio = torrentio,
            allDebrid = allDebrid,
            torbox = torbox,
            premiumize = premiumize,
            offcloud = offcloud,
            debridLink = debridLink,
        ).invoke(
            source(provider = "AIOSTREAMS", debrid = "mi-addon", resolveUrl = addonUrl),
        ).toList()

        assertTrue(states.last() is ResolveState.Ready)
        assertEquals(1, torrentio.calls)
        assertEquals("mi-addon", torrentio.lastService)
        assertEquals(0, rd.calls)
        assertEquals(0, allDebrid.calls)
        assertEquals(0, torbox.calls)
        assertEquals(0, premiumize.calls)
        assertEquals(0, offcloud.calls)
        assertEquals(0, debridLink.calls)
    }

    @Test
    fun unknownTaggedDebridDoesNotFallBackToRealDebrid() = runBlocking {
        val rd = FakeRealDebrid()
        val torrentio = FakeTorrentio()
        val states = useCase(rd = rd, torrentio = torrentio)
            .invoke(source(provider = "KNABEN", debrid = "UnknownProvider")).toList()

        assertTrue(states.last() is ResolveState.Failed)
        assertEquals(0, rd.calls)
        assertEquals(0, torrentio.calls)
    }

    @Test
    fun explicitlyTaggedRealDebridUsesRealDebridAndNotAnotherAccount() = runBlocking {
        val rd = FakeRealDebrid()
        val torrentio = FakeTorrentio()
        val allDebrid = FakeAllDebridMagnets()
        val torbox = FakeTorBox()
        val premiumize = FakePremiumize()
        val offcloud = FakeOffcloud()

        val states = useCase(
            rd = rd,
            torrentio = torrentio,
            allDebrid = allDebrid,
            torbox = torbox,
            premiumize = premiumize,
            offcloud = offcloud,
        ).invoke(source(provider = "KNABEN", debrid = "Real-Debrid")).toList()

        // The fake fails after the Real-Debrid lookup/add path; reaching it proves the provider
        // tag was not silently redirected to AllDebrid, Torrentio, TorBox, Premiumize or Offcloud.
        assertTrue(states.last() is ResolveState.Failed)
        assertEquals(2, rd.calls)
        assertEquals(0, torrentio.calls)
        assertEquals(0, allDebrid.calls)
        assertEquals(0, torbox.calls)
        assertEquals(0, premiumize.calls)
        assertEquals(0, offcloud.calls)
    }
    
    @Test
    fun debridLinkDoesNotFallBackToTorrentioWhenItsResolverIsMissing() = runBlocking {
        val rd = FakeRealDebrid()
        val torrentio = FakeTorrentio()
        val states = useCase(rd = rd, torrentio = torrentio, debridLink = null)
            .invoke(source(provider = "KNABEN", debrid = "Debrid-Link", resolveUrl = "https://torrentio.example/resolve"))
            .toList()

        assertTrue(states.last() is ResolveState.Failed)
        assertEquals(0, torrentio.calls)
        assertEquals(0, rd.calls)
    }


}
