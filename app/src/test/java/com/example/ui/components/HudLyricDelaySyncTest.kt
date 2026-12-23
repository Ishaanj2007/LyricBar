package com.example.ui.components

import com.example.data.model.LyricLine
import com.example.data.model.ParsedLyrics
import com.example.data.model.WordTiming
import com.example.domain.lyricsengine.LyricsTimingEngine
import com.example.domain.parser.LrcParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HudLyricDelaySyncTest {

    private fun buildWordSyncedLyrics(lyricsOffsetMs: Long = 0L): ParsedLyrics {
        val line1 = LyricLine(
            timeMs = 10_000L,
            endTimeMs = 12_000L,
            text = "Hello world",
            isWordSynced = true,
            words = listOf(
                WordTiming(word = "Hello", startMs = 10_000L, endMs = 11_000L),
                WordTiming(word = "world", startMs = 11_000L, endMs = 12_000L)
            )
        )
        // Instrumental gap from 12_000ms to 20_000ms
        val line2 = LyricLine(
            timeMs = 20_000L,
            endTimeMs = 22_000L,
            text = "Second line",
            isWordSynced = true,
            words = listOf(
                WordTiming(word = "Second", startMs = 20_000L, endMs = 21_000L),
                WordTiming(word = "line", startMs = 21_000L, endMs = 22_000L)
            )
        )
        return ParsedLyrics(
            title = "Test",
            artist = "Artist",
            isSynced = true,
            lines = listOf(line1, line2),
            plainText = "Hello world\nSecond line",
            source = "TestProvider",
            offsetMs = lyricsOffsetMs,
            isWordSynced = true
        )
    }

    private fun hudAdjustedPos(
        rawPosMs: Long,
        lyricsOffsetMs: Long,
        trackOffsetMs: Long
    ): Long = HudAnimationTiming.calculateLyricPositionMs(
        isPlaying = true,
        anchorPositionMs = rawPosMs,
        playbackSpeed = 1.0f,
        anchorTimestampMs = 1_000L,
        nowMs = 1_000L,
        lyricsOffsetMs = lyricsOffsetMs,
        trackOffsetMs = trackOffsetMs
    )

    @Test
    fun zeroDelay_matchesRawTimestampsForBothLineAndWords() {
        val lyrics = buildWordSyncedLyrics(lyricsOffsetMs = 0L)
        val trackOffsetMs = 0L

        assertEquals(-1, lyrics.findActiveIndex(9_999L, trackOffsetMs))
        assertEquals(0, lyrics.findActiveIndex(10_500L, trackOffsetMs))

        val hudPos = hudAdjustedPos(10_500L, lyrics.offsetMs, trackOffsetMs)
        assertEquals(10_500L, hudPos)
        assertEquals(0.5f, LyricsTimingEngine.calculateWordProgress(lyrics.lines[0].words[0], hudPos), 0.001f)
        assertEquals(0.0f, LyricsTimingEngine.calculateWordProgress(lyrics.lines[0].words[1], hudPos), 0.001f)
    }

    @Test
    fun delayedLyrics_minus2000msTrackOffset_activatesAndHighlightsTogetherAt12sInsteadOf10s() {
        val lyrics = buildWordSyncedLyrics(lyricsOffsetMs = 0L)
        // Delaying a 10s lyric line until 12s means adjustedPos = rawPos - 2000ms.
        val trackOffsetMs = -2_000L

        // At 10s raw playback (when provider originally timed line1), neither line nor word should start yet.
        assertEquals(-1, lyrics.findActiveIndex(10_000L, trackOffsetMs))
        val hudAt10s = hudAdjustedPos(10_000L, lyrics.offsetMs, trackOffsetMs)
        assertEquals(8_000L, hudAt10s)
        assertEquals(0.0f, LyricsTimingEngine.calculateWordProgress(lyrics.lines[0].words[0], hudAt10s), 0.001f)

        // At 12s raw playback, line1 activates AND first word starts highlighting together.
        assertEquals(0, lyrics.findActiveIndex(12_000L, trackOffsetMs))
        val hudAt12s = hudAdjustedPos(12_000L, lyrics.offsetMs, trackOffsetMs)
        assertEquals(10_000L, hudAt12s)
        assertEquals(0.0f, LyricsTimingEngine.calculateWordProgress(lyrics.lines[0].words[0], hudAt12s), 0.001f)

        // At 12.5s raw playback, word 1 ("Hello", 10s..11s) is 50% highlighted.
        assertEquals(0, lyrics.findActiveIndex(12_500L, trackOffsetMs))
        val hudAt12_5s = hudAdjustedPos(12_500L, lyrics.offsetMs, trackOffsetMs)
        assertEquals(0.5f, LyricsTimingEngine.calculateWordProgress(lyrics.lines[0].words[0], hudAt12_5s), 0.001f)

        // At 13.5s raw playback, word 1 is 100% and word 2 ("world", 11s..12s) is 50%.
        assertEquals(0, lyrics.findActiveIndex(13_500L, trackOffsetMs))
        val hudAt13_5s = hudAdjustedPos(13_500L, lyrics.offsetMs, trackOffsetMs)
        assertEquals(1.0f, LyricsTimingEngine.calculateWordProgress(lyrics.lines[0].words[0], hudAt13_5s), 0.001f)
        assertEquals(0.5f, LyricsTimingEngine.calculateWordProgress(lyrics.lines[0].words[1], hudAt13_5s), 0.001f)
    }

    @Test
    fun advancedLyrics_plus2000msTrackOffset_activatesAndHighlightsTogetherAt8s() {
        val lyrics = buildWordSyncedLyrics(lyricsOffsetMs = 0L)
        val trackOffsetMs = +2_000L

        // Before 8s raw playback, line1 is inactive and HUD word progress is 0.
        assertEquals(-1, lyrics.findActiveIndex(7_999L, trackOffsetMs))
        val hudBefore8s = hudAdjustedPos(7_999L, lyrics.offsetMs, trackOffsetMs)
        assertEquals(0.0f, LyricsTimingEngine.calculateWordProgress(lyrics.lines[0].words[0], hudBefore8s), 0.001f)

        // At 8.5s raw playback (adjusted = 10.5s), line1 is active and word1 is 50% highlighted.
        assertEquals(0, lyrics.findActiveIndex(8_500L, trackOffsetMs))
        val hudAt8_5s = hudAdjustedPos(8_500L, lyrics.offsetMs, trackOffsetMs)
        assertEquals(10_500L, hudAt8_5s)
        assertEquals(0.5f, LyricsTimingEngine.calculateWordProgress(lyrics.lines[0].words[0], hudAt8_5s), 0.001f)
    }

    @Test
    fun offsetAppliedOnceAcrossRepeatedPlaybackReconciliations() {
        val lyrics = buildWordSyncedLyrics(lyricsOffsetMs = 500L)
        val trackOffsetMs = +1_500L

        var snapshot = HudAnimationTiming.PlaybackSyncSnapshot()
        // Initial playing tick
        snapshot = HudAnimationTiming.reconcilePlaybackState(
            current = snapshot,
            newPlaying = true,
            newPositionMs = 8_000L,
            newSpeed = 1.0f,
            newUpdatedTimestampMs = 1_000L,
            nowMs = 1_000L
        ).snapshot

        // Elapsed 500ms + minor backward IPC jitter tick
        snapshot = HudAnimationTiming.reconcilePlaybackState(
            current = snapshot,
            newPlaying = true,
            newPositionMs = 8_460L,
            newSpeed = 1.0f,
            newUpdatedTimestampMs = 1_500L,
            nowMs = 1_510L
        ).snapshot

        val lineIdx = lyrics.findActiveIndex(
            HudAnimationTiming.calculatePositionMs(
                isPlaying = snapshot.isPlaying,
                anchorPositionMs = snapshot.anchorPositionMs,
                playbackSpeed = snapshot.playbackSpeed,
                anchorTimestampMs = snapshot.anchorTimestampMs,
                nowMs = 1_510L
            ),
            trackOffsetMs = trackOffsetMs
        )
        val hudPos = HudAnimationTiming.calculateLyricPositionMs(
            isPlaying = snapshot.isPlaying,
            anchorPositionMs = snapshot.anchorPositionMs,
            playbackSpeed = snapshot.playbackSpeed,
            anchorTimestampMs = snapshot.anchorTimestampMs,
            nowMs = 1_510L,
            lyricsOffsetMs = lyrics.offsetMs,
            trackOffsetMs = trackOffsetMs
        )

        // Raw predicted playback = 8_510ms; net offset = 500 + 1500 = +2000ms (applied once -> 10_510ms)
        assertEquals(10_510L, hudPos)
        assertEquals(0, lineIdx)
        assertEquals(0.51f, LyricsTimingEngine.calculateWordProgress(lyrics.lines[0].words[0], hudPos), 0.01f)
    }

    @Test
    fun instrumentalGapAndLineTransitions_alignAcrossPositiveAndNegativeOffsets() {
        val lyrics = buildWordSyncedLyrics(lyricsOffsetMs = 0L)

        for (trackOffsetMs in listOf(-2_000L, 0L, +2_000L)) {
            val rawLine1End = 12_000L - trackOffsetMs
            val rawGapMid = 16_000L - trackOffsetMs
            val rawLine2Start = 20_000L - trackOffsetMs
            val rawLine2MidWord1 = 20_500L - trackOffsetMs

            // Right as line1 ends, line activation enters instrumental gap and word2 reaches 1.0f
            val hudAtEnd1 = hudAdjustedPos(rawLine1End, lyrics.offsetMs, trackOffsetMs)
            assertEquals(-1, lyrics.findActiveIndex(rawLine1End, trackOffsetMs))
            assertEquals(1.0f, LyricsTimingEngine.calculateWordProgress(lyrics.lines[0].words[1], hudAtEnd1), 0.001f)

            // Mid instrumental gap: still inactive
            assertEquals(-1, lyrics.findActiveIndex(rawGapMid, trackOffsetMs))

            // Exactly when line2 begins after the gap, line2 activates and word1 starts at 0.0f -> 0.5f
            assertEquals(1, lyrics.findActiveIndex(rawLine2Start, trackOffsetMs))
            val hudAtStart2 = hudAdjustedPos(rawLine2Start, lyrics.offsetMs, trackOffsetMs)
            assertEquals(0.0f, LyricsTimingEngine.calculateWordProgress(lyrics.lines[1].words[0], hudAtStart2), 0.001f)

            assertEquals(1, lyrics.findActiveIndex(rawLine2MidWord1, trackOffsetMs))
            val hudAtMid2 = hudAdjustedPos(rawLine2MidWord1, lyrics.offsetMs, trackOffsetMs)
            assertEquals(0.5f, LyricsTimingEngine.calculateWordProgress(lyrics.lines[1].words[0], hudAtMid2), 0.001f)
        }
    }

    @Test
    fun negativeAdjustedTimeAtTrackStart_doesNotPrematurelyHighlightZeroTimestampWord() {
        val lineAtZero = LyricLine(
            timeMs = 0L,
            endTimeMs = 2_000L,
            text = "Intro word",
            isWordSynced = true,
            words = listOf(WordTiming("Intro", 0L, 1_000L), WordTiming("word", 1_000L, 2_000L))
        )
        val lyrics = ParsedLyrics(
            title = "StartTest",
            artist = "Artist",
            isSynced = true,
            lines = listOf(lineAtZero),
            plainText = "Intro word",
            source = "Test",
            offsetMs = 0L,
            isWordSynced = true
        )
        val trackOffsetMs = -2_000L

        val hudAt500ms = hudAdjustedPos(500L, lyrics.offsetMs, trackOffsetMs)
        assertTrue(hudAt500ms < 0L)
        assertEquals(-1, lyrics.findActiveIndex(500L, trackOffsetMs))
        assertEquals(0.0f, LyricsTimingEngine.calculateWordProgress(lineAtZero.words[0], hudAt500ms), 0.001f)

        val hudAt2500ms = hudAdjustedPos(2_500L, lyrics.offsetMs, trackOffsetMs)
        assertEquals(0, lyrics.findActiveIndex(2_500L, trackOffsetMs))
        assertEquals(0.5f, LyricsTimingEngine.calculateWordProgress(lineAtZero.words[0], hudAt2500ms), 0.001f)
    }

    @Test
    fun adjustPositionForLyrics_saturatesOnPositiveAndNegativeOverflow() {
        assertEquals(
            Long.MAX_VALUE,
            LyricsTimingEngine.adjustPositionForLyrics(Long.MAX_VALUE, 1L, 0L)
        )
        assertEquals(
            Long.MAX_VALUE,
            LyricsTimingEngine.adjustPositionForLyrics(Long.MAX_VALUE, Long.MAX_VALUE, 1L)
        )
        assertEquals(
            Long.MIN_VALUE,
            LyricsTimingEngine.adjustPositionForLyrics(Long.MIN_VALUE, -1L, 0L)
        )
        assertEquals(
            Long.MIN_VALUE,
            LyricsTimingEngine.adjustPositionForLyrics(Long.MIN_VALUE, Long.MIN_VALUE, -1L)
        )
    }

    @Test
    fun adjustPositionForLyrics_preservesExactResultWhenMixedSignsCancelIntermediateOverflow() {
        // Mathematical sum: Long.MAX_VALUE + Long.MAX_VALUE + Long.MIN_VALUE == Long.MAX_VALUE - 1
        assertEquals(
            Long.MAX_VALUE - 1L,
            LyricsTimingEngine.adjustPositionForLyrics(Long.MAX_VALUE, Long.MAX_VALUE, Long.MIN_VALUE)
        )
        assertEquals(
            Long.MAX_VALUE,
            LyricsTimingEngine.adjustPositionForLyrics(Long.MAX_VALUE, 10L, -10L)
        )
        assertEquals(
            Long.MAX_VALUE - 5L,
            LyricsTimingEngine.adjustPositionForLyrics(Long.MAX_VALUE, 10L, -15L)
        )
        assertEquals(
            Long.MIN_VALUE,
            LyricsTimingEngine.adjustPositionForLyrics(Long.MIN_VALUE, -10L, 10L)
        )
        assertEquals(
            Long.MIN_VALUE + 5L,
            LyricsTimingEngine.adjustPositionForLyrics(Long.MIN_VALUE, -10L, 15L)
        )
    }

    @Test
    fun adjustPositionForLyrics_saturatesWhenFinalSumStillOverflowsAfterReordering() {
        // Mathematical sum: Long.MIN_VALUE + Long.MIN_VALUE + Long.MAX_VALUE == Long.MIN_VALUE - 1
        assertEquals(
            Long.MIN_VALUE,
            LyricsTimingEngine.adjustPositionForLyrics(Long.MIN_VALUE, Long.MIN_VALUE, Long.MAX_VALUE)
        )
        assertEquals(
            Long.MAX_VALUE,
            LyricsTimingEngine.adjustPositionForLyrics(Long.MAX_VALUE, 10L, -5L)
        )
        assertEquals(
            Long.MIN_VALUE,
            LyricsTimingEngine.adjustPositionForLyrics(Long.MIN_VALUE, -10L, 5L)
        )
    }

    @Test
    fun adjustPositionForLyrics_normalValuesAndNegativeAdjustedPositionsPreserved() {
        assertEquals(12_500L, LyricsTimingEngine.adjustPositionForLyrics(10_000L, 500L, 2_000L))
        assertEquals(-1_500L, LyricsTimingEngine.adjustPositionForLyrics(500L, -500L, -1_500L))
    }

    @Test
    fun extremeAndMalformedLrcOffsets_doNotWrapParsedTimeline() {
        val baseLrc = "[00:05.00]Intro\n[00:10.00]Verse"
        val adversarialHeaders = listOf(
            "[offset:${Long.MAX_VALUE}]",
            "[offset:${Long.MIN_VALUE}]",
            "[offset:${LrcParser.MAX_OFFSET_MS + 1L}]",
            "[offset:${-(LrcParser.MAX_OFFSET_MS + 1L)}]",
            "[offset:999999999999999999999999999]",
            "[offset:not-a-number]"
        )

        for (header in adversarialHeaders) {
            val parsed = LrcParser.parse("$header\n$baseLrc")
            assertEquals("Ignored header $header should yield 0 offset", 0L, parsed.offsetMs)
            assertEquals(-1, parsed.findActiveIndex(4_999L))
            assertEquals(0, parsed.findActiveIndex(5_000L))
            assertEquals(1, parsed.findActiveIndex(10_000L))
            assertEquals(
                10_000L,
                LyricsTimingEngine.adjustPositionForLyrics(10_000L, parsed.offsetMs, 0L)
            )
        }
    }

    @Test
    fun validOffsetFollowedByOutOfRangeOffset_preservesValidOffset() {
        val lrc = """
            [offset:-500]
            [offset:${Long.MAX_VALUE}]
            [00:10.00]Line
        """.trimIndent()

        val parsed = LrcParser.parse(lrc)
        assertEquals(-500L, parsed.offsetMs)
        assertEquals(-1, parsed.findActiveIndex(10_499L))
        assertEquals(0, parsed.findActiveIndex(10_500L))
    }

    @Test
    fun adjustPositionForLyrics_extremePositionWithMaxAcceptedParserOffset_neverWraps() {
        val maxPos = LrcParser.parse("[offset:+${LrcParser.MAX_OFFSET_MS}]\n[00:01.00]Line")
        val maxNeg = LrcParser.parse("[offset:-${LrcParser.MAX_OFFSET_MS}]\n[00:01.00]Line")

        // Positive boundary: position near MAX_VALUE plus +MAX_OFFSET_MS saturates cleanly
        assertEquals(
            Long.MAX_VALUE,
            LyricsTimingEngine.adjustPositionForLyrics(Long.MAX_VALUE - 100L, maxPos.offsetMs, 0L)
        )
        // Positive boundary with cancelling trackOffsetMs remains exact
        assertEquals(
            Long.MAX_VALUE - 100L,
            LyricsTimingEngine.adjustPositionForLyrics(
                Long.MAX_VALUE - 100L,
                maxPos.offsetMs,
                -maxPos.offsetMs
            )
        )
        // Negative boundary: position near MIN_VALUE plus -MAX_OFFSET_MS saturates cleanly
        assertEquals(
            Long.MIN_VALUE,
            LyricsTimingEngine.adjustPositionForLyrics(Long.MIN_VALUE + 100L, maxNeg.offsetMs, 0L)
        )
        // Negative boundary with cancelling trackOffsetMs remains exact
        assertEquals(
            Long.MIN_VALUE + 100L,
            LyricsTimingEngine.adjustPositionForLyrics(
                Long.MIN_VALUE + 100L,
                maxNeg.offsetMs,
                -maxNeg.offsetMs
            )
        )
    }

    @Test
    fun adjustPositionForLyrics_oppositeSignFirstTwoOperands_overflowsInThirdOperandDirection() {
        assertEquals(
            Long.MAX_VALUE,
            LyricsTimingEngine.adjustPositionForLyrics(Long.MAX_VALUE, -1L, 2L)
        )
        assertEquals(
            Long.MIN_VALUE,
            LyricsTimingEngine.adjustPositionForLyrics(Long.MIN_VALUE, 1L, -2L)
        )
    }
}
