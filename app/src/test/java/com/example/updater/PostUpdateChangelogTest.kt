package com.example.updater

import com.example.data.updater.AppInstallMetadata
import com.example.data.updater.PostUpdateChangelogDetector
import com.example.data.updater.PostUpdateDecision
import com.example.data.updater.ReleaseNotesParser
import com.example.ui.screens.resolvePostUpdatePopupContent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PostUpdateChangelogTest {

    @Test
    fun `fresh install initializes tracking silently without showing popup`() {
        val install = AppInstallMetadata(
            currentVersionCode = 18L,
            currentVersionName = "2.8.0",
            firstInstallTimeMs = 1_000_000L,
            lastUpdateTimeMs = 1_000_000L
        )
        val decision = PostUpdateChangelogDetector.evaluate(
            install = install,
            lastSeenVersionCode = -1L,
            hasExistingUserData = false
        )
        assertEquals(PostUpdateDecision.NoPopup(persistVersionCode = 18L), decision)
    }

    @Test
    fun `upgrade from previously seen version triggers popup once`() {
        val install = AppInstallMetadata(
            currentVersionCode = 19L,
            currentVersionName = "2.8.1",
            firstInstallTimeMs = 1_000_000L,
            lastUpdateTimeMs = 2_000_000L
        )
        val decision = PostUpdateChangelogDetector.evaluate(
            install = install,
            lastSeenVersionCode = 18L,
            hasExistingUserData = true
        )
        assertEquals(PostUpdateDecision.ShowPopup(19L, "2.8.1"), decision)
    }

    @Test
    fun `existing pre-F4 install without saved marker triggers popup when updated or has user data`() {
        val updatedInstall = AppInstallMetadata(
            currentVersionCode = 19L,
            currentVersionName = "2.8.1",
            firstInstallTimeMs = 1_000_000L,
            lastUpdateTimeMs = 2_000_000L
        )
        assertEquals(
            PostUpdateDecision.ShowPopup(19L, "2.8.1"),
            PostUpdateChangelogDetector.evaluate(updatedInstall, lastSeenVersionCode = -1L, hasExistingUserData = false)
        )

        val equalTimestampsWithData = updatedInstall.copy(lastUpdateTimeMs = 1_000_000L)
        assertEquals(
            PostUpdateDecision.ShowPopup(19L, "2.8.1"),
            PostUpdateChangelogDetector.evaluate(equalTimestampsWithData, lastSeenVersionCode = -1L, hasExistingUserData = true)
        )
    }

    @Test
    fun `same version reinstall and downgrade never trigger popup`() {
        val install = AppInstallMetadata(
            currentVersionCode = 18L,
            currentVersionName = "2.8.0",
            firstInstallTimeMs = 1_000_000L,
            lastUpdateTimeMs = 3_000_000L
        )
        // Same version (persisted marker takes precedence over newer lastUpdateTimeMs)
        assertEquals(
            PostUpdateDecision.NoPopup(persistVersionCode = null),
            PostUpdateChangelogDetector.evaluate(install, lastSeenVersionCode = 18L, hasExistingUserData = true)
        )
        // Downgrade
        assertEquals(
            PostUpdateDecision.NoPopup(persistVersionCode = null),
            PostUpdateChangelogDetector.evaluate(install, lastSeenVersionCode = 19L, hasExistingUserData = true)
        )
    }

    @Test
    fun `popup content reuses F3 structured notes limits highlights and omits empty sections`() {
        val notes = ReleaseNotesParser.parse(
            versionTag = "v2.9.0",
            markdown = """
                ### Added
                - **Expanded Glow**: Wider diffusion.
                - **Outlined Logo**: Clean vector mark.
                - **Third Feature**: Should be truncated out.

                ### Fixed
                - **Atomic Registry**: Safe font writes.
                - **Download Cancel**: Stops network call.
                - **Third Fix**: Should be truncated out.
            """.trimIndent()
        )
        val content = resolvePostUpdatePopupContent(notes)
        assertNotNull(content)
        assertEquals("2.9.0", content!!.versionName)
        assertEquals(listOf("Expanded Glow", "Outlined Logo"), content.newItems)
        assertEquals(listOf("Atomic Registry", "Download Cancel"), content.fixedItems)

        val newOnly = resolvePostUpdatePopupContent(
            ReleaseNotesParser.parse("v2.9.1", "### Added\n- **Dark Contrast**: Better readability.")
        )
        assertNotNull(newOnly)
        assertEquals(1, newOnly!!.newItems.size)
        assertTrue(newOnly.fixedItems.isEmpty())

        val empty = resolvePostUpdatePopupContent(ReleaseNotesParser.parse("v2.9.2", "   "))
        assertNull("Empty release notes must not show a pointless popup", empty)
    }

    @Test
    fun `invalid or zero versionCode never triggers popup or persists marker`() {
        val invalidInstall = AppInstallMetadata(
            currentVersionCode = 0L,
            currentVersionName = "",
            firstInstallTimeMs = 1_000_000L,
            lastUpdateTimeMs = 2_000_000L
        )
        assertEquals(
            PostUpdateDecision.NoPopup(persistVersionCode = null),
            PostUpdateChangelogDetector.evaluate(invalidInstall, lastSeenVersionCode = -1L)
        )
    }
}
