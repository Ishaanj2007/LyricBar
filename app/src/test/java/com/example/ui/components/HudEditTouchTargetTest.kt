package com.example.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HudEditTouchTargetTest {

    @Test
    fun `corner and edge touch targets scale consistently across 1x, 2x, 3x, and 4x densities`() {
        val densities = listOf(1f, 2f, 3f, 4f)
        for (density in densities) {
            val width = (300f * density).toInt()
            val height = (120f * density).toInt()

            // Touching at 20dp inside each corner must still hit the corner handle at every density
            val cornerProbe = 20f * density
            assertEquals(
                "Top-left corner at ${density}x",
                TouchTarget.RESIZE_TL,
                MinimalOverlayView.resolveEditTouchTarget(cornerProbe, cornerProbe, width, height, density)
            )
            assertEquals(
                "Top-right corner at ${density}x",
                TouchTarget.RESIZE_TR,
                MinimalOverlayView.resolveEditTouchTarget(width - cornerProbe, cornerProbe, width, height, density)
            )
            assertEquals(
                "Bottom-left corner at ${density}x",
                TouchTarget.RESIZE_BL,
                MinimalOverlayView.resolveEditTouchTarget(cornerProbe, height - cornerProbe, width, height, density)
            )
            assertEquals(
                "Bottom-right corner at ${density}x",
                TouchTarget.RESIZE_BR,
                MinimalOverlayView.resolveEditTouchTarget(width - cornerProbe, height - cornerProbe, width, height, density)
            )

            // Touching at 14dp inside each edge center must hit the edge handle at every density
            val edgeProbe = 14f * density
            assertEquals(
                "Top edge at ${density}x",
                TouchTarget.RESIZE_TOP,
                MinimalOverlayView.resolveEditTouchTarget(width / 2f, edgeProbe, width, height, density)
            )
            assertEquals(
                "Bottom edge at ${density}x",
                TouchTarget.RESIZE_BOTTOM,
                MinimalOverlayView.resolveEditTouchTarget(width / 2f, height - edgeProbe, width, height, density)
            )
            assertEquals(
                "Left edge at ${density}x",
                TouchTarget.RESIZE_LEFT,
                MinimalOverlayView.resolveEditTouchTarget(edgeProbe, height / 2f, width, height, density)
            )
            assertEquals(
                "Right edge at ${density}x",
                TouchTarget.RESIZE_RIGHT,
                MinimalOverlayView.resolveEditTouchTarget(width - edgeProbe, height / 2f, width, height, density)
            )

            // Center always resolves to MOVE
            assertEquals(
                "Center move at ${density}x",
                TouchTarget.MOVE,
                MinimalOverlayView.resolveEditTouchTarget(width / 2f, height / 2f, width, height, density)
            )
        }
    }

    @Test
    fun `compact HUD prevents overlapping opposite handles and preserves center MOVE zone`() {
        val density = 4f
        // Compact 140dp x 52dp HUD at 4x density = 560px x 208px
        val width = 560
        val height = 208

        assertEquals(
            TouchTarget.RESIZE_TL,
            MinimalOverlayView.resolveEditTouchTarget(12f, 12f, width, height, density)
        )
        assertEquals(
            TouchTarget.RESIZE_BL,
            MinimalOverlayView.resolveEditTouchTarget(12f, height - 12f, width, height, density)
        )
        assertEquals(
            TouchTarget.RESIZE_TOP,
            MinimalOverlayView.resolveEditTouchTarget(width / 2f, 10f, width, height, density)
        )
        assertEquals(
            TouchTarget.RESIZE_BOTTOM,
            MinimalOverlayView.resolveEditTouchTarget(width / 2f, height - 10f, width, height, density)
        )
        assertEquals(
            TouchTarget.MOVE,
            MinimalOverlayView.resolveEditTouchTarget(width / 2f, height / 2f, width, height, density)
        )
        assertEquals(
            TouchTarget.NONE,
            MinimalOverlayView.resolveEditTouchTarget(10f, 10f, 0, height, density)
        )
    }

    @Test
    fun `resolved corner and edge targets resize bounds correctly via HudBoundsCalculator`() {
        val initial = HudWindowBounds(x = 100, y = 200, width = 800, height = 300)
        val density = 4f

        val brTarget = MinimalOverlayView.resolveEditTouchTarget(
            x = initial.width - 20f * density,
            y = initial.height - 20f * density,
            width = initial.width,
            height = initial.height,
            density = density
        )
        assertEquals(TouchTarget.RESIZE_BR, brTarget)
        val resizedBr = HudBoundsCalculator.computeEditMoveBounds(initial, dx = 60, dy = 40, target = brTarget, constraints = null)
        assertTrue(resizedBr.width > initial.width)
        assertTrue(resizedBr.height > initial.height)

        val topTarget = MinimalOverlayView.resolveEditTouchTarget(
            x = initial.width / 2f,
            y = 14f * density,
            width = initial.width,
            height = initial.height,
            density = density
        )
        assertEquals(TouchTarget.RESIZE_TOP, topTarget)
        val resizedTop = HudBoundsCalculator.computeEditMoveBounds(initial, dx = 0, dy = -30, target = topTarget, constraints = null)
        assertTrue(resizedTop.height > initial.height)
    }
}
