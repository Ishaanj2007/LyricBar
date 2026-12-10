package com.example.ui.components

import com.example.ui.components.HudAnimationTiming.PlaybackSyncSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class HudAnimationTimingTest {

    @Test
    fun duplicatePlaybackEmission_isIgnoredWithoutStateChurn() {
        val initial = PlaybackSyncSnapshot(
            isPlaying = true,
            anchorPositionMs = 12_000L,
            reportedPositionMs = 12_000L,
            playbackSpeed = 1.0f,
            anchorTimestampMs = 1_000L,
            lastReportedTimestampMs = 1_000L
        )

        val result = HudAnimationTiming.reconcilePlaybackState(
            current = initial,
            newPlaying = true,
            newPositionMs = 12_000L,
            newSpeed = 1.0f,
            newUpdatedTimestampMs = 1_000L,
            nowMs = 1_050L
        )

        assertFalse(result.changed)
        assertFalse(result.isSeeking)
        assertEquals(initial, result.snapshot)
    }

    @Test
    fun minorBackwardIpcJitter_staysMonotonicInsteadOfSteppingBackward() {
        val initial = PlaybackSyncSnapshot(
            isPlaying = true,
            anchorPositionMs = 10_000L,
            reportedPositionMs = 10_000L,
            playbackSpeed = 1.0f,
            anchorTimestampMs = 1_000L,
            lastReportedTimestampMs = 1_000L
        )

        // At nowMs = 1_500, HUD predicts 10_500ms. Player IPC arrives late reporting 10_420ms at ts=1_480
        // (predicted incoming = 10_440ms, 60ms behind current HUD prediction).
        val predictedBefore = HudAnimationTiming.calculatePositionMs(
            isPlaying = initial.isPlaying,
            anchorPositionMs = initial.anchorPositionMs,
            playbackSpeed = initial.playbackSpeed,
            anchorTimestampMs = initial.anchorTimestampMs,
            nowMs = 1_500L
        )
        assertEquals(10_500L, predictedBefore)

        val reconciled = HudAnimationTiming.reconcilePlaybackState(
            current = initial,
            newPlaying = true,
            newPositionMs = 10_420L,
            newSpeed = 1.0f,
            newUpdatedTimestampMs = 1_480L,
            nowMs = 1_500L
        )

        assertTrue(reconciled.changed)
        assertFalse(reconciled.isSeeking)
        val predictedAfter = HudAnimationTiming.calculatePositionMs(
            isPlaying = reconciled.snapshot.isPlaying,
            anchorPositionMs = reconciled.snapshot.anchorPositionMs,
            playbackSpeed = reconciled.snapshot.playbackSpeed,
            anchorTimestampMs = reconciled.snapshot.anchorTimestampMs,
            nowMs = 1_500L
        )
        assertTrue(
            "Predicted HUD position must not step backward on minor IPC latency jitter ($predictedAfter < $predictedBefore)",
            predictedAfter >= predictedBefore
        )
        assertEquals(10_500L, predictedAfter)
    }

    @Test
    fun genuineBackwardAndForwardSeeks_resyncImmediately() {
        val initial = PlaybackSyncSnapshot(
            isPlaying = true,
            anchorPositionMs = 30_000L,
            reportedPositionMs = 30_000L,
            playbackSpeed = 1.0f,
            anchorTimestampMs = 5_000L,
            lastReportedTimestampMs = 5_000L
        )

        // User rewinds 2 seconds
        val rewindResult = HudAnimationTiming.reconcilePlaybackState(
            current = initial,
            newPlaying = true,
            newPositionMs = 28_000L,
            newSpeed = 1.0f,
            newUpdatedTimestampMs = 5_500L,
            nowMs = 5_510L
        )
        assertTrue(rewindResult.changed)
        assertTrue(rewindResult.isSeeking)
        assertEquals(28_000L, rewindResult.snapshot.anchorPositionMs)

        // User seeks forward 10 seconds
        val forwardResult = HudAnimationTiming.reconcilePlaybackState(
            current = initial,
            newPlaying = true,
            newPositionMs = 40_000L,
            newSpeed = 1.0f,
            newUpdatedTimestampMs = 5_500L,
            nowMs = 5_510L
        )
        assertTrue(forwardResult.changed)
        assertTrue(forwardResult.isSeeking)
        assertEquals(40_000L, forwardResult.snapshot.anchorPositionMs)
    }

    @Test
    fun pauseTransition_preservesExactPausePosition() {
        val playing = PlaybackSyncSnapshot(
            isPlaying = true,
            anchorPositionMs = 15_000L,
            reportedPositionMs = 15_000L,
            playbackSpeed = 1.0f,
            anchorTimestampMs = 2_000L,
            lastReportedTimestampMs = 2_000L
        )

        val paused = HudAnimationTiming.reconcilePlaybackState(
            current = playing,
            newPlaying = false,
            newPositionMs = 15_410L,
            newSpeed = 0f,
            newUpdatedTimestampMs = 2_420L,
            nowMs = 2_430L
        )

        assertTrue(paused.changed)
        assertFalse(paused.snapshot.isPlaying)
        assertEquals(
            15_410L,
            HudAnimationTiming.calculatePositionMs(
                isPlaying = paused.snapshot.isPlaying,
                anchorPositionMs = paused.snapshot.anchorPositionMs,
                playbackSpeed = paused.snapshot.playbackSpeed,
                anchorTimestampMs = paused.snapshot.anchorTimestampMs,
                nowMs = 5_000L
            )
        )
    }

    @Test
    fun smoothApproach_isRefreshRateIndependentAcross60Hz90Hz120Hz() {
        fun simulateScroll(target: Float, stepMs: Float, steps: Int): Float {
            var current = 0f
            repeat(steps) {
                current = HudAnimationTiming.smoothApproach(current, target, dtMs = stepMs)
            }
            return current
        }

        val target = 300f
        // Compare ~100ms elapsed wall-clock at 60Hz (6 * 16.667ms), 90Hz (9 * 11.111ms), 120Hz (12 * 8.333ms)
        val at60Hz = simulateScroll(target, stepMs = 100f / 6f, steps = 6)
        val at90Hz = simulateScroll(target, stepMs = 100f / 9f, steps = 9)
        val at120Hz = simulateScroll(target, stepMs = 100f / 12f, steps = 12)

        assertTrue("Expected noticeable progress toward target, got $at60Hz", at60Hz in 180f..210f)
        assertTrue(
            "60Hz ($at60Hz) and 90Hz ($at90Hz) must follow same curve",
            abs(at60Hz - at90Hz) < 0.5f
        )
        assertTrue(
            "60Hz ($at60Hz) and 120Hz ($at120Hz) must follow same curve",
            abs(at60Hz - at120Hz) < 0.5f
        )
    }

    @Test
    fun smoothApproach_clampsFrameHitchAndDoesNotOvershoot() {
        val afterHitch = HudAnimationTiming.smoothApproach(current = 10f, target = 100f, dtMs = 5000f)
        assertTrue("Large dt hitch must stay clamped <= target", afterHitch in 10f..100f)
        assertTrue("Large dt should not jump directly from 10 to 100 in 1 clamped step", afterHitch < 95f)

        val settled = HudAnimationTiming.smoothApproach(current = 99.85f, target = 100f, dtMs = 16.67f)
        assertEquals(100f, settled, 0.0001f)
    }

    @Test
    fun decelerateProgress_isMonotonicAndRespectsBounds() {
        val durationNs = 240_000_000L
        assertEquals(0f, HudAnimationTiming.computeDecelerateProgress(-10_000L, durationNs), 0.0001f)
        assertEquals(0f, HudAnimationTiming.computeDecelerateProgress(0L, durationNs), 0.0001f)
        assertEquals(1f, HudAnimationTiming.computeDecelerateProgress(durationNs, durationNs), 0.0001f)
        assertEquals(1f, HudAnimationTiming.computeDecelerateProgress(durationNs * 2, durationNs), 0.0001f)

        var prev = 0f
        for (ms in 10L..240L step 10L) {
            val current = HudAnimationTiming.computeDecelerateProgress(ms * 1_000_000L, durationNs)
            assertTrue("Decelerate progress must stay monotonic: $prev -> $current", current >= prev)
            prev = current
        }
        // Decelerate curve moves faster than linear at midpoint (t = 0.5 -> 1 - 0.5^3 = 0.875)
        assertEquals(0.875f, HudAnimationTiming.computeDecelerateProgress(durationNs / 2, durationNs), 0.001f)
    }
}
