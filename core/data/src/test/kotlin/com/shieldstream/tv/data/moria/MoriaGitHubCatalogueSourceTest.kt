package com.shieldstream.tv.data.moria

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MoriaGitHubCatalogueSourceTest {

    private val source = MoriaGitHubCatalogueSource()

    @Test
    fun calculatesGitBlobSha1IncludingGitHeader() {
        val bytes = "hello world\n".toByteArray(Charsets.UTF_8)

        assertEquals(
            "3b18e512dba79e4c8300dd08aeb37f8e728b8dad",
            source.gitBlobSha1(bytes),
        )
    }

    @Test
    fun comparesMoriaVersionsNumerically() {
        assertTrue(source.compareVersions("3.3.11", "3.3.10") > 0)
        assertTrue(source.compareVersions("3.3.10", "3.3.9") > 0)
        assertEquals(0, source.compareVersions("3.3.11", "3.3.11.0"))
        assertTrue(source.compareVersions("3_3_11", "3_3_10") > 0)
        assertEquals(0, source.compareVersions("3_3_11", "3.3.11"))
    }
}
