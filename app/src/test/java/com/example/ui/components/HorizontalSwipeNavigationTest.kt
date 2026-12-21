package com.example.ui.components

import com.example.AppTab
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HorizontalSwipeNavigationTest {

    @Test
    fun `swipe left advances through every primary destination in exact order without wrapping`() {
        val order = listOf(AppTab.NOW_PLAYING, AppTab.LYRICS, AppTab.SETTINGS, AppTab.HISTORY)
        assertEquals(order, AppTab.entries.toList())

        var current = AppTab.NOW_PLAYING
        for (expectedNext in order.drop(1)) {
            val result = HorizontalSwipeNavigation.resolveTabSwipe(current, HorizontalSwipeDirection.NEXT)
            assertTrue(result.navigated)
            assertFalse(result.hitBoundary)
            assertEquals(expectedNext, result.targetTab)
            current = result.targetTab
        }

        // At last destination (HISTORY), swipe left must not wrap around.
        val boundary = HorizontalSwipeNavigation.resolveTabSwipe(current, HorizontalSwipeDirection.NEXT)
        assertFalse(boundary.navigated)
        assertTrue(boundary.hitBoundary)
        assertEquals(AppTab.HISTORY, boundary.targetTab)
    }

    @Test
    fun `swipe right moves back through every primary destination without wrapping`() {
        val reverseOrder = listOf(AppTab.HISTORY, AppTab.SETTINGS, AppTab.LYRICS, AppTab.NOW_PLAYING)

        var current = AppTab.HISTORY
        for (expectedPrev in reverseOrder.drop(1)) {
            val result = HorizontalSwipeNavigation.resolveTabSwipe(current, HorizontalSwipeDirection.PREVIOUS)
            assertTrue(result.navigated)
            assertFalse(result.hitBoundary)
            assertEquals(expectedPrev, result.targetTab)
            current = result.targetTab
        }

        // At first destination (NOW_PLAYING), swipe right must not wrap around.
        val boundary = HorizontalSwipeNavigation.resolveTabSwipe(current, HorizontalSwipeDirection.PREVIOUS)
        assertFalse(boundary.navigated)
        assertTrue(boundary.hitBoundary)
        assertEquals(AppTab.NOW_PLAYING, boundary.targetTab)
    }

    @Test
    fun `gesture classifier requires threshold and clear horizontal dominance`() {
        val threshold = 180f

        assertEquals(
            HorizontalSwipeDirection.NEXT,
            HorizontalSwipeNavigation.classifyHorizontalSwipe(totalDragX = -200f, totalDragY = 20f, thresholdPx = threshold)
        )
        assertEquals(
            HorizontalSwipeDirection.PREVIOUS,
            HorizontalSwipeNavigation.classifyHorizontalSwipe(totalDragX = 200f, totalDragY = -10f, thresholdPx = threshold)
        )

        // Below threshold -> no navigation.
        assertNull(
            HorizontalSwipeNavigation.classifyHorizontalSwipe(totalDragX = -120f, totalDragY = 0f, thresholdPx = threshold)
        )
        // Vertical gesture -> no navigation.
        assertNull(
            HorizontalSwipeNavigation.classifyHorizontalSwipe(totalDragX = -20f, totalDragY = 240f, thresholdPx = threshold)
        )
        // Diagonal gesture (ratio < 1.5f) -> no navigation.
        assertNull(
            HorizontalSwipeNavigation.classifyHorizontalSwipe(totalDragX = -200f, totalDragY = 160f, thresholdPx = threshold)
        )
        // Non-positive threshold -> safe no-op.
        assertNull(
            HorizontalSwipeNavigation.classifyHorizontalSwipe(totalDragX = -300f, totalDragY = 0f, thresholdPx = 0f)
        )
    }

    @Test
    fun `vertical scroll intent aborts horizontal tracking early`() {
        val slop = 24f
        assertTrue(HorizontalSwipeNavigation.isVerticalScrollIntent(totalDragX = 8f, totalDragY = 30f, touchSlopPx = slop))
        assertTrue(HorizontalSwipeNavigation.isVerticalScrollIntent(totalDragX = 30f, totalDragY = -30f, touchSlopPx = slop))
        assertFalse(HorizontalSwipeNavigation.isVerticalScrollIntent(totalDragX = 40f, totalDragY = 12f, touchSlopPx = slop))
        assertFalse(HorizontalSwipeNavigation.isVerticalScrollIntent(totalDragX = 0f, totalDragY = 10f, touchSlopPx = slop))
    }

    @Test
    fun `safe swipe region excludes system back edges status bar and bottom navigation`() {
        val width = 1080f
        val height = 2400f
        val leftEx = 90f
        val rightEx = 90f
        val topEx = 120f
        val bottomEx = 300f

        assertTrue(
            HorizontalSwipeNavigation.isWithinAppSwipeRegion(
                startX = 540f, startY = 1200f,
                widthPx = width, heightPx = height,
                leftExclusionPx = leftEx, rightExclusionPx = rightEx,
                topExclusionPx = topEx, bottomExclusionPx = bottomEx
            )
        )
        // Left system Back edge.
        assertFalse(
            HorizontalSwipeNavigation.isWithinAppSwipeRegion(
                startX = 40f, startY = 1200f,
                widthPx = width, heightPx = height,
                leftExclusionPx = leftEx, rightExclusionPx = rightEx,
                topExclusionPx = topEx, bottomExclusionPx = bottomEx
            )
        )
        // Right system Back edge.
        assertFalse(
            HorizontalSwipeNavigation.isWithinAppSwipeRegion(
                startX = 1020f, startY = 1200f,
                widthPx = width, heightPx = height,
                leftExclusionPx = leftEx, rightExclusionPx = rightEx,
                topExclusionPx = topEx, bottomExclusionPx = bottomEx
            )
        )
        // Status bar region.
        assertFalse(
            HorizontalSwipeNavigation.isWithinAppSwipeRegion(
                startX = 540f, startY = 80f,
                widthPx = width, heightPx = height,
                leftExclusionPx = leftEx, rightExclusionPx = rightEx,
                topExclusionPx = topEx, bottomExclusionPx = bottomEx
            )
        )
        // Bottom nav / system gesture region.
        assertFalse(
            HorizontalSwipeNavigation.isWithinAppSwipeRegion(
                startX = 540f, startY = 2200f,
                widthPx = width, heightPx = height,
                leftExclusionPx = leftEx, rightExclusionPx = rightEx,
                topExclusionPx = topEx, bottomExclusionPx = bottomEx
            )
        )
    }

    @Test
    fun `swipe threshold and boundary nudge scale safely with screen width and density`() {
        val density = 3f
        // Narrow container clamps to 56dp * 3 = 168px.
        assertEquals(168f, HorizontalSwipeNavigation.computeSwipeThresholdPx(300f, density), 0.01f)
        // Typical 1080px phone uses 16% = 172.8px.
        assertEquals(172.8f, HorizontalSwipeNavigation.computeSwipeThresholdPx(1080f, density), 0.01f)
        // Wide tablet clamps to 112dp * 3 = 336px.
        assertEquals(336f, HorizontalSwipeNavigation.computeSwipeThresholdPx(3000f, density), 0.01f)

        assertEquals(-30f, HorizontalSwipeNavigation.computeBoundaryNudgePx(HorizontalSwipeDirection.NEXT, density), 0.01f)
        assertEquals(30f, HorizontalSwipeNavigation.computeBoundaryNudgePx(HorizontalSwipeDirection.PREVIOUS, density), 0.01f)
    }

    @Test
    fun `MainActivity integrates swipe navigation with SaveableStateHolder and preserves system Back`() {
        val rootRelative = java.io.File("app/src/main/java/com/example/MainActivity.kt")
        val moduleRelative = java.io.File("src/main/java/com/example/MainActivity.kt")
        val source = (if (rootRelative.exists()) rootRelative else moduleRelative).readText()

        assertTrue(source.contains("rememberSaveableStateHolder()"))
        assertTrue(source.contains("SaveableStateProvider(key = target.name)"))
        assertTrue(source.contains("WindowInsets.systemGestures"))
        assertTrue(
            "DOWN must be observed non-consumingly on Initial so child scroll/click modifiers cannot starve swipe detection",
            source.contains("awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)")
        )
        assertTrue(
            "MOVE/UP must be observed on Final after child controls have had their turn on Main",
            source.contains("awaitPointerEvent(pass = PointerEventPass.Final)")
        )
        assertTrue(source.contains("change.isConsumed"))
        assertFalse("Temporary diagnostic logging must not remain", source.contains("LyricBarSwipe"))
        assertTrue(source.contains("BackHandler(enabled = currentTab != AppTab.NOW_PLAYING)"))
        assertFalse("Must never use system gesture exclusion to capture Back edges", source.contains("systemGestureExclusion"))
        assertTrue(source.contains("slideInHorizontally"))
        assertTrue(source.contains("slideOutHorizontally"))
    }
}
