package com.example.ui.components

import com.example.data.model.LyricLine
import com.example.data.model.ParsedLyrics
import com.example.data.model.WordTiming
import com.example.domain.lyricsengine.LyricsTimingEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertTrue
import org.junit.Test

class IdenticalLyricTransitionTest {

    @Test
    fun `consecutive identical text lines with different timestamps are treated as distinct entries`() {
        val first = LyricLine(timeMs = 10_000L, text = "Yeah, yeah", endTimeMs = 13_000L)
        val second = LyricLine(timeMs = 14_000L, text = "Yeah, yeah", endTimeMs = 17_000L)

        assertFalse(
            "Consecutive identical lines with different timestamps must trigger transition",
            MinimalOverlayView.isSameLyricEntry(first, second, first.text, second.text)
        )
    }

    @Test
    fun `repeated chorus lines in ParsedLyrics resolve as separate LyricLine identities`() {
        val chorus1 = LyricLine(timeMs = 20_000L, text = "Shine bright", endTimeMs = 24_000L)
        val chorus2 = LyricLine(timeMs = 24_500L, text = "Shine bright", endTimeMs = 28_500L)
        val parsed = ParsedLyrics(
            title = "Chorus Test",
            artist = "Artist",
            isSynced = true,
            lines = listOf(chorus1, chorus2),
            plainText = "Shine bright\nShine bright",
            source = "Test"
        )

        val active1 = parsed.getActiveLyricLine(21_000L)
        val active2 = parsed.getActiveLyricLine(25_000L)

        assertEquals(chorus1, active1)
        assertEquals(chorus2, active2)
        assertNotSame(active1, active2)
        assertFalse(MinimalOverlayView.isSameLyricEntry(active1, active2, active1!!.text, active2!!.text))
    }

    @Test
    fun `word-level karaoke timings differ between consecutive identical lines and are detected as new entry`() {
        val line1 = LyricLine(
            timeMs = 10_000L,
            text = "Hello world",
            endTimeMs = 12_000L,
            isWordSynced = true,
            words = listOf(
                WordTiming("Hello", 10_000L, 11_000L),
                WordTiming("world", 11_000L, 12_000L)
            )
        )
        val line2 = LyricLine(
            timeMs = 15_000L,
            text = "Hello world",
            endTimeMs = 17_000L,
            isWordSynced = true,
            words = listOf(
                WordTiming("Hello", 15_000L, 16_000L),
                WordTiming("world", 16_000L, 17_000L)
            )
        )

        assertFalse(MinimalOverlayView.isSameLyricEntry(line1, line2, line1.text, line2.text))
    }

    @Test
    fun `repeated emission of the exact same lyric entry does not restart transition`() {
        val line = LyricLine(
            timeMs = 10_000L,
            text = "Same chorus",
            endTimeMs = 14_000L,
            isWordSynced = true,
            words = listOf(WordTiming("Same", 10_000L, 12_000L), WordTiming("chorus", 12_000L, 14_000L))
        )
        val identicalCopy = line.copy()

        assertTrue(
            "Repeated emission of the same lyric entry must not restart transition or reset scroll",
            MinimalOverlayView.isSameLyricEntry(line, identicalCopy, line.text, identicalCopy.text)
        )
    }

    @Test
    fun `normal different-text transitions and null-to-nonnull transitions trigger transition`() {
        val lineA = LyricLine(timeMs = 1_000L, text = "Line A")
        val lineB = LyricLine(timeMs = 5_000L, text = "Line B")

        assertFalse(MinimalOverlayView.isSameLyricEntry(lineA, lineB, lineA.text, lineB.text))
        assertFalse(MinimalOverlayView.isSameLyricEntry(null, lineA, "", lineA.text))
        assertFalse(MinimalOverlayView.isSameLyricEntry(lineA, null, lineA.text, ""))
        assertTrue(MinimalOverlayView.isSameLyricEntry(null, null, "", ""))
    }

    @Test
    fun `scroll progress and word progress reset cleanly for consecutive identical lines`() {
        val line1Word = WordTiming("Echo", startMs = 10_000L, endMs = 12_000L)
        val line2Word = WordTiming("Echo", startMs = 14_000L, endMs = 16_000L)
        val line1 = LyricLine(timeMs = 10_000L, text = "Echo", endTimeMs = 13_000L, isWordSynced = true, words = listOf(line1Word))
        val line2 = LyricLine(timeMs = 14_000L, text = "Echo", endTimeMs = 17_000L, isWordSynced = true, words = listOf(line2Word))

        assertEquals(1f, LyricsTimingEngine.calculateWordProgress(line1Word, currentPositionMs = 12_500L), 0.001f)
        assertEquals(
            1f,
            LyricsTimingEngine.calculateAdaptiveScrollProgress(line1.timeMs, line2.timeMs, 30_000L, currentPositionMs = 14_000L),
            0.001f
        )

        // At start of second identical line, both word and scroll progress must start fresh at 0f
        assertEquals(0f, LyricsTimingEngine.calculateWordProgress(line2Word, currentPositionMs = line2.timeMs), 0.001f)
        assertEquals(
            0f,
            LyricsTimingEngine.calculateAdaptiveScrollProgress(line2.timeMs, null, 30_000L, currentPositionMs = line2.timeMs),
            0.001f
        )

        // Midpoint of second line advances independently
        assertEquals(0.5f, LyricsTimingEngine.calculateWordProgress(line2Word, currentPositionMs = 15_000L), 0.001f)
        assertEquals(
            0.5f,
            LyricsTimingEngine.calculateAdaptiveScrollProgress(line2.timeMs, null, 30_000L, currentPositionMs = 16_000L),
            0.001f
        )
    }
}
