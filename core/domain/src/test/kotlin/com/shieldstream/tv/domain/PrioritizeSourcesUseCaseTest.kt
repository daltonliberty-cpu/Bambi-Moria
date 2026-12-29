package com.shieldstream.tv.domain

import com.shieldstream.tv.model.HdrType
import com.shieldstream.tv.model.Quality
import com.shieldstream.tv.model.StreamSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PrioritizeSourcesUseCaseTest {
    private fun source(id: String, quality: Quality) = StreamSource(
        id = id,
        title = id,
        infoHash = id.padEnd(40, '0'),
        fileIdx = 0,
        magnet = "magnet:?xt=urn:btih:${id.padEnd(40, '0')}",
        quality = quality,
        hdrType = HdrType.SDR,
        sizeBytes = 1L,
        seeders = 1,
        isCached = true,
        provider = "Torrentio",
    )

    @Test
    fun preferredResolutionIsFirstAndOtherQualitiesRemainAvailable() {
        val sources = listOf(
            source("4k", Quality.UHD_2160),
            source("720", Quality.HD_720),
            source("1080", Quality.FHD_1080),
        )

        val ordered = PrioritizeSourcesUseCase()(
            sources = sources,
            supportedHdr = emptySet(),
            preferredQuality = Quality.FHD_1080,
        )

        assertEquals("1080", ordered.first().id)
        assertEquals(3, ordered.size)
        assertTrue(ordered.any { it.quality == Quality.UHD_2160 })
        assertTrue(ordered.any { it.quality == Quality.HD_720 })
    }

    @Test
    fun automaticDisplayQualityCanBeUsedAsPreferredResolution() {
        val sources = listOf(
            source("4k", Quality.UHD_2160),
            source("1080", Quality.FHD_1080),
        )

        val ordered = PrioritizeSourcesUseCase()(
            sources = sources,
            supportedHdr = emptySet(),
            preferredQuality = Quality.UHD_2160,
        )

        assertEquals("4k", ordered.first().id)
        assertEquals(2, ordered.size)
    }

    @Test
    fun manualResolutionIsClampedToDisplayMaximumWithoutChangingSavedPreference() {
        val effective = ResolutionPreference.UHD_4K.effectiveQuality(Quality.FHD_1080)

        assertEquals(Quality.FHD_1080, effective)
        // La preferencia almacenada sigue siendo 4K; solo cambia la calidad efectiva para ordenar.
        assertEquals(Quality.UHD_2160, ResolutionPreference.UHD_4K.requestedQuality())
    }

    @Test
    fun manualResolutionBelowDisplayMaximumIsPreserved() {
        assertEquals(
            Quality.HD_720,
            ResolutionPreference.HD_720.effectiveQuality(Quality.UHD_2160),
        )
    }

    @Test
    fun automaticResolutionUsesDetectedDisplayMaximum() {
        assertEquals(
            Quality.FHD_1080,
            ResolutionPreference.AUTO.effectiveQuality(Quality.FHD_1080),
        )
    }

}
