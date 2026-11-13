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

    private fun remoteFile(
        name: String,
        sha: String,
        number: Int? = null,
    ) = MoriaRemoteFile(name, sha, "", "", number)

    @Test
    fun fingerprintIncludesSnapshotAndPatchHashes() {
        val snapshot = remoteFile("moria_3.3.11.zm3", "snapshot-sha")
        val patch = remoteFile("moria_3.3.11.up1", "patch-sha", 1)

        assertEquals(
            "moria_3.3.11.zm3|snapshot-sha\nmoria_3.3.11.up1|patch-sha",
            source.buildFingerprint(snapshot, listOf(patch)),
        )
    }

    @Test
    fun fingerprintChangesWhenRemoteFilesChange() {
        val snapshot = remoteFile("moria_3.3.11.zm3", "snapshot-sha")
        val patch = remoteFile("moria_3.3.11.up1", "patch-sha", 1)
        val original = source.buildFingerprint(snapshot, listOf(patch))

        val changedSnapshot = remoteFile("moria_3.3.11.zm3", "new-snapshot-sha")
        val changedPatch = remoteFile("moria_3.3.11.up1", "new-patch-sha", 1)
        val newPatch = remoteFile("moria_3.3.11.up2", "patch-2-sha", 2)

        assertTrue(original != source.buildFingerprint(changedSnapshot, listOf(patch)))
        assertTrue(original != source.buildFingerprint(snapshot, listOf(changedPatch)))
        assertTrue(original != source.buildFingerprint(snapshot, listOf(patch, newPatch)))
    }

    @Test
    fun fingerprintSortsPatchesByNumber() {
        val snapshot = remoteFile("moria_3.3.11.zm3", "snapshot-sha")
        val patch1 = remoteFile("moria_3.3.11.up1", "sha-1", 1)
        val patch2 = remoteFile("moria_3.3.11.up2", "sha-2", 2)

        assertEquals(
            source.buildFingerprint(snapshot, listOf(patch1, patch2)),
            source.buildFingerprint(snapshot, listOf(patch2, patch1)),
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
