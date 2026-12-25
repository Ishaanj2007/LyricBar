package com.example.updater

import com.example.data.updater.ReleaseInfo
import com.example.data.updater.ReleaseNotesParser
import com.example.data.updater.UpdateNotifier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReleaseNotesAndNotificationTest {

    private fun release(tag: String = "v2.9.0", body: String): ReleaseInfo = ReleaseInfo(
        tagName = tag,
        name = "LyricBar $tag",
        publishedAt = "2026-12-24T00:00:00Z",
        body = body,
        htmlUrl = "https://github.com/Ishaanj2007/LyricBar/releases/tag/$tag",
        isDraft = false,
        isPrerelease = false
    )

    @Test
    fun `parses Added Improved and Fixed sections into structured release notes`() {
        val md = """
            ### Added
            - **Expanded Ambient Glow**: Wider, smoother diffusion behind album artwork.
            - **Outlined Branding**: Refined outlined LyricBar vector mark.
            - **Compact Update Notes**: Shows highlights right in the notification.

            ### Fixed
            - **Download Cancellation**: Stops active network calls immediately.
            - **Atomic Font Registry**: Prevents losing fonts on failed writes.
            - **Extreme LRC Offsets**: Rejects out-of-range header offsets.

            ### Compatibility
            - Android 8.0+ required.
        """.trimIndent()

        val rel = release("v2.9.0", md)
        val notes = rel.structuredNotes

        assertEquals("2.9.0", notes.cleanVersionName)
        assertEquals(3, notes.newItems.size)
        assertEquals("Expanded Ambient Glow", notes.newItems[0])
        assertEquals(3, notes.fixedItems.size)
        assertEquals("Download Cancellation", notes.fixedItems[0])
        assertEquals(1, notes.otherItems.size)
        assertEquals(md, notes.fullMarkdown)
    }

    @Test
    fun `notification limits highlights and renders both New and Fixed sections`() {
        val md = """
            ### Added
            - **Feature One**: First addition.
            - **Feature Two**: Second addition.
            - **Feature Three**: Should be excluded from notification summary.

            ### Fixed
            - **Fix One**: First bug fix.
            - **Fix Two**: Second bug fix.
            - **Fix Three**: Should be excluded from notification summary.
        """.trimIndent()

        val content = UpdateNotifier.buildNotificationContent(release("v2.9.0", md))

        assertEquals(UpdateNotifier.MAX_NEW_HIGHLIGHTS, content.highlightNew.size)
        assertEquals(UpdateNotifier.MAX_FIXED_HIGHLIGHTS, content.highlightFixed.size)
        assertTrue(content.collapsedText.contains("2.9.0"))
        assertTrue(content.collapsedText.contains("Feature One"))
        assertTrue(content.expandedText.contains("New\n"))
        assertTrue(content.expandedText.contains("Fixed\n"))
        assertTrue(content.expandedText.contains("Feature One"))
        assertTrue(content.expandedText.contains("Fix One"))
        assertFalse(content.expandedText.contains("Feature Three"))
        assertFalse(content.expandedText.contains("Fix Three"))
    }

    @Test
    fun `omits empty New or Fixed headings`() {
        val newOnly = UpdateNotifier.buildNotificationContent(
            release("v2.9.1", "### Added\n- **Dark Polish**: Refined contrast.")
        )
        assertTrue(newOnly.expandedText.contains("New\n"))
        assertFalse("Must not show empty Fixed heading", newOnly.expandedText.contains("Fixed"))

        val fixedOnly = UpdateNotifier.buildNotificationContent(
            release("v2.9.2", "### Fixed\n- **Crash Guard**: Handled missing artwork safely.")
        )
        assertFalse("Must not show empty New heading", fixedOnly.expandedText.contains("New"))
        assertTrue(fixedOnly.expandedText.contains("Fixed\n"))
    }

    @Test
    fun `falls back gracefully when release notes are empty or missing`() {
        val fallback = "LyricBar v2.9.3 is now available. Tap to see what's new."
        val content = UpdateNotifier.buildNotificationContent(
            release = release("v2.9.3", "   "),
            fallbackMessage = fallback
        )

        assertEquals(fallback, content.collapsedText)
        assertEquals(fallback, content.expandedText)
        assertTrue(content.highlightNew.isEmpty())
        assertTrue(content.highlightFixed.isEmpty())
    }

    @Test
    fun `long bullet descriptions are cleanly truncated for notifications`() {
        val veryLongBullet = "Implemented a significantly improved atmospheric backdrop rendering pipeline with extended diffusion margins and soft transitions"
        val summary = ReleaseNotesParser.toSummaryItem(veryLongBullet)

        assertTrue(summary.length <= ReleaseNotesParser.MAX_SUMMARY_CHARS)
        assertTrue(summary.endsWith("…"))
    }

    @Test
    fun `parses Bug Fixes and Improved aliases and strips markdown links`() {
        val md = """
            ### Improved
            - **Smooth Glow**: See [details](https://example.com/glow) for more.

            ### Bug Fixes
            - Fixed [offset overflow](https://example.com/pr) when headers are extreme.
        """.trimIndent()

        val notes = ReleaseNotesParser.parse("v2.8.1", md)
        assertEquals(listOf("Smooth Glow"), notes.newItems)
        assertEquals(listOf("Fixed offset overflow when headers are extreme"), notes.fixedItems)
    }
}
