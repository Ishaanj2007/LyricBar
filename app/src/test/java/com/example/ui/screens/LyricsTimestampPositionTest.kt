package com.example.ui.screens

import androidx.compose.ui.text.style.TextAlign
import com.example.data.preferences.LyricsAlignment
import org.junit.Assert.assertEquals
import org.junit.Test

class LyricsTimestampPositionTest {

    @Test
    fun leftAlignmentPositionsActiveTimestampOnRight() {
        assertEquals(ActiveTimestampPosition.RIGHT, resolveActiveTimestampPosition(LyricsAlignment.LEFT))
        assertEquals(ActiveTimestampPosition.RIGHT, resolveActiveTimestampPosition(TextAlign.Start))
        assertEquals(ActiveTimestampPosition.RIGHT, resolveActiveTimestampPosition(TextAlign.Left))
    }

    @Test
    fun rightAlignmentPositionsActiveTimestampOnLeft() {
        assertEquals(ActiveTimestampPosition.LEFT, resolveActiveTimestampPosition(LyricsAlignment.RIGHT))
        assertEquals(ActiveTimestampPosition.LEFT, resolveActiveTimestampPosition(TextAlign.End))
        assertEquals(ActiveTimestampPosition.LEFT, resolveActiveTimestampPosition(TextAlign.Right))
    }

    @Test
    fun centerAlignmentHidesActiveTimestamp() {
        assertEquals(ActiveTimestampPosition.HIDDEN, resolveActiveTimestampPosition(LyricsAlignment.CENTER))
        assertEquals(ActiveTimestampPosition.HIDDEN, resolveActiveTimestampPosition(TextAlign.Center))
    }
}
