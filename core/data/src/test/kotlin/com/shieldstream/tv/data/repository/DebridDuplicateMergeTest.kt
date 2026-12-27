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

        assertEquals(1, merged.size)
        assertEquals("TorBox", merged.single().debrid)
        assertEquals("https://torrentio.example/resolve/TorBox", merged.single().resolveUrl)
        assertTrue(merged.single().isCached)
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

}
