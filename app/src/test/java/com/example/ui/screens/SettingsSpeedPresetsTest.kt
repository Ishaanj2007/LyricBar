package com.example.ui.screens

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsSpeedPresetsTest {

    @Test
    fun allFourSpeedPresetsHaveCompleteUnabbreviatedLabels() {
        assertEquals(4, ANIMATION_SPEED_PRESETS.size)
        assertEquals(listOf("0.5×", "0.7×", "1.0×", "1.5×"), ANIMATION_SPEED_PRESETS.map { it.speedLabel })
        assertEquals(listOf("Slow", "Relaxed", "Normal", "Fast"), ANIMATION_SPEED_PRESETS.map { it.title })
        assertEquals(listOf(0.5f, 0.7f, 1.0f, 1.5f), ANIMATION_SPEED_PRESETS.map { it.speed })
    }

    @Test
    fun narrowScreensAndLargeFontScalesWrapIntoTwoByTwoGrid() {
        assertFalse(shouldWrapAnimationSpeedPresets(availableWidthDp = 340f, fontScale = 1.0f))
        assertTrue(shouldWrapAnimationSpeedPresets(availableWidthDp = 280f, fontScale = 1.0f))
        assertTrue(shouldWrapAnimationSpeedPresets(availableWidthDp = 360f, fontScale = 1.35f))
    }
}
