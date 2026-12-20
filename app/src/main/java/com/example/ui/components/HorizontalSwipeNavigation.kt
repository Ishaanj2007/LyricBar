package com.example.ui.components

import com.example.AppTab
import kotlin.math.abs

enum class HorizontalSwipeDirection {
    NEXT,
    PREVIOUS
}

data class SwipeNavigationResolution(
    val targetTab: AppTab,
    val navigated: Boolean,
    val hitBoundary: Boolean,
    val direction: HorizontalSwipeDirection?
)

/**
 * Pure navigation, threshold, boundary, and safe-zone rules for horizontal swipe navigation
 * across primary [AppTab] destinations. Uses the authoritative [AppTab.entries] order without
 * wrapping around at either boundary.
 */
object HorizontalSwipeNavigation {

    const val MIN_HORIZONTAL_DOMINANCE_RATIO: Float = 1.5f
    const val MIN_SYSTEM_EDGE_EXCLUSION_DP: Float = 28f
    const val BOTTOM_NAV_CLEARANCE_DP: Float = 84f
    const val SWIPE_THRESHOLD_WIDTH_FRACTION: Float = 0.16f
    const val MIN_SWIPE_THRESHOLD_DP: Float = 56f
    const val MAX_SWIPE_THRESHOLD_DP: Float = 112f
    const val BOUNDARY_NUDGE_DP: Float = 10f

    fun resolveTabSwipe(
        currentTab: AppTab,
        direction: HorizontalSwipeDirection
    ): SwipeNavigationResolution {
        val entries = AppTab.entries
        val currentIndex = entries.indexOf(currentTab).coerceIn(0, entries.lastIndex)
        return when (direction) {
            HorizontalSwipeDirection.NEXT -> {
                if (currentIndex < entries.lastIndex) {
                    SwipeNavigationResolution(
                        targetTab = entries[currentIndex + 1],
                        navigated = true,
                        hitBoundary = false,
                        direction = direction
                    )
                } else {
                    SwipeNavigationResolution(
                        targetTab = currentTab,
                        navigated = false,
                        hitBoundary = true,
                        direction = direction
                    )
                }
            }
            HorizontalSwipeDirection.PREVIOUS -> {
                if (currentIndex > 0) {
                    SwipeNavigationResolution(
                        targetTab = entries[currentIndex - 1],
                        navigated = true,
                        hitBoundary = false,
                        direction = direction
                    )
                } else {
                    SwipeNavigationResolution(
                        targetTab = currentTab,
                        navigated = false,
                        hitBoundary = true,
                        direction = direction
                    )
                }
            }
        }
    }

    /**
     * Classifies a completed drag delta into a navigation direction only when horizontal distance
     * meets [thresholdPx] and clearly dominates vertical movement by [minHorizontalDominanceRatio].
     */
    fun classifyHorizontalSwipe(
        totalDragX: Float,
        totalDragY: Float,
        thresholdPx: Float,
        minHorizontalDominanceRatio: Float = MIN_HORIZONTAL_DOMINANCE_RATIO
    ): HorizontalSwipeDirection? {
        if (thresholdPx <= 0f) return null
        val absX = abs(totalDragX)
        val absY = abs(totalDragY)
        if (absX < thresholdPx) return null
        if (absX < absY * minHorizontalDominanceRatio) return null
        return if (totalDragX < 0f) HorizontalSwipeDirection.NEXT else HorizontalSwipeDirection.PREVIOUS
    }

    /**
     * Returns true when a gesture clearly favours vertical scrolling and should be abandoned early
     * so vertical lists and scroll containers stay completely responsive.
     */
    fun isVerticalScrollIntent(
        totalDragX: Float,
        totalDragY: Float,
        touchSlopPx: Float
    ): Boolean {
        val absX = abs(totalDragX)
        val absY = abs(totalDragY)
        return absY > touchSlopPx && absY >= absX
    }

    fun isWithinAppSwipeRegion(
        startX: Float,
        startY: Float,
        widthPx: Float,
        heightPx: Float,
        leftExclusionPx: Float,
        rightExclusionPx: Float,
        topExclusionPx: Float,
        bottomExclusionPx: Float
    ): Boolean {
        if (widthPx <= 0f || heightPx <= 0f) return false
        val safeLeft = leftExclusionPx.coerceAtLeast(0f)
        val safeRight = (widthPx - rightExclusionPx.coerceAtLeast(0f)).coerceAtLeast(safeLeft)
        val safeTop = topExclusionPx.coerceAtLeast(0f)
        val safeBottom = (heightPx - bottomExclusionPx.coerceAtLeast(0f)).coerceAtLeast(safeTop)
        return startX in safeLeft..safeRight && startY in safeTop..safeBottom
    }

    fun computeSwipeThresholdPx(containerWidthPx: Float, density: Float): Float {
        val safeDensity = density.coerceAtLeast(0.5f)
        val minPx = MIN_SWIPE_THRESHOLD_DP * safeDensity
        val maxPx = MAX_SWIPE_THRESHOLD_DP * safeDensity
        return (containerWidthPx.coerceAtLeast(0f) * SWIPE_THRESHOLD_WIDTH_FRACTION)
            .coerceIn(minPx, maxPx)
    }

    fun computeBoundaryNudgePx(direction: HorizontalSwipeDirection, density: Float): Float {
        val distance = BOUNDARY_NUDGE_DP * density.coerceAtLeast(0.5f)
        return if (direction == HorizontalSwipeDirection.NEXT) -distance else distance
    }
}
