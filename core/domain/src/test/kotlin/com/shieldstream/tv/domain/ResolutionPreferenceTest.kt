package com.shieldstream.tv.domain

import com.shieldstream.tv.model.Quality
import org.junit.Assert.assertEquals
import org.junit.Test

class ResolutionPreferenceTest {
    @Test
    fun automaticUsesDetectedDisplayMaximum() {
        assertEquals(Quality.FHD_1080, ResolutionPreference.AUTO.effectiveQuality(Quality.FHD_1080))
    }

    @Test
    fun manualQualityAboveDisplayIsClampedForPrioritization() {
        assertEquals(Quality.FHD_1080, ResolutionPreference.UHD_4K.effectiveQuality(Quality.FHD_1080))
        assertEquals(Quality.UHD_2160, ResolutionPreference.UHD_4K.requestedQuality())
    }

    @Test
    fun manualQualityBelowDisplayIsPreserved() {
        assertEquals(Quality.HD_720, ResolutionPreference.HD_720.effectiveQuality(Quality.UHD_2160))
    }

    @Test
    fun standardDefinitionCanBeSelected() {
        assertEquals(Quality.SD, ResolutionPreference.SD.effectiveQuality(Quality.FHD_1080))
    }
}
