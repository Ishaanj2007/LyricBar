package com.example.ui.screens

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricsResumeLiveButtonTest {

    @Test
    fun visibleOnlyWhenSyncedUserScrolledAwayAndActiveIndexInBounds() {
        assertTrue(
            shouldShowResumeLiveLyricsButton(
                userScrolledAway = true,
                isSynced = true,
                activeIndex = 3,
                lineCount = 10
            )
        )
        assertFalse(
            shouldShowResumeLiveLyricsButton(
                userScrolledAway = false,
                isSynced = true,
                activeIndex = 3,
                lineCount = 10
            )
        )
        assertFalse(
            shouldShowResumeLiveLyricsButton(
                userScrolledAway = true,
                isSynced = false,
                activeIndex = 3,
                lineCount = 10
            )
        )
        assertFalse(
            shouldShowResumeLiveLyricsButton(
                userScrolledAway = true,
                isSynced = true,
                activeIndex = -1,
                lineCount = 10
            )
        )
        assertFalse(
            shouldShowResumeLiveLyricsButton(
                userScrolledAway = true,
                isSynced = true,
                activeIndex = 10,
                lineCount = 10
            )
        )
    }
}
