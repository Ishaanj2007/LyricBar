package com.example.ui.components

import com.example.domain.lyricsengine.LyricsTimingEngine
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.pow

/**
 * Pure-Kotlin timing, monotonic playback reconciliation, and frame-rate-independent
 * smoothing helpers for the floating lyrics HUD.
 *
 * Keeping this math pure and deterministic eliminates multi-driver animation contention,
 * refresh-rate-dependent scroll speed drift (60/90/120Hz), and micro backward IPC jitter
 * without introducing artificial sync lag.
 */
object HudAnimationTiming {

    /**
     * Exponential decay time constant calibrated so a 60 Hz frame (~16.67 ms) yields
     * an interpolation factor of ~0.16 (`1 - exp(-16.67 / 96)`), while 90/120 Hz and
     * variable-refresh (LTPO) displays converge along the identical real-time curve.
     */
    const val SCROLL_TIME_CONSTANT_MS: Float = 96f

    /** Maximum frame delta clamped to prevent huge catch-up jumps after frame hitches. */
    const val MAX_FRAME_DELTA_MS: Float = 64f

    /** Snap threshold below which subpixel scroll delta settles cleanly to target. */
    const val SCROLL_SNAP_EPSILON_PX: Float = 0.25f

    /**
     * Maximum minor backward clock/IPC overshoot (ms) smoothed monotonically instead of
     * stepping karaoke fill and auto-scroll backward. Larger jumps are treated as genuine seeks.
     */
    const val BACKWARD_JITTER_GUARD_MS: Long = 250L

    /** Position delta above which a playback update is treated as a seek/jump. */
    const val SEEK_JUMP_THRESHOLD_MS: Long = 1500L

    data class PlaybackSyncSnapshot(
        val isPlaying: Boolean = false,
        val anchorPositionMs: Long = 0L,
        val reportedPositionMs: Long = 0L,
        val playbackSpeed: Float = 1.0f,
        val anchorTimestampMs: Long = 0L,
        val lastReportedTimestampMs: Long = 0L
    )

    data class PlaybackReconcileResult(
        val changed: Boolean,
        val isSeeking: Boolean,
        val snapshot: PlaybackSyncSnapshot
    )

    fun sanitizeSpeed(speed: Float): Float {
        return if (speed.isFinite() && speed > 0f) speed else 1.0f
    }

    fun calculatePositionMs(
        isPlaying: Boolean,
        anchorPositionMs: Long,
        playbackSpeed: Float,
        anchorTimestampMs: Long,
        nowMs: Long
    ): Long {
        if (!isPlaying) return anchorPositionMs
        val elapsed = (nowMs - anchorTimestampMs).coerceAtLeast(0L)
        return anchorPositionMs + (elapsed * sanitizeSpeed(playbackSpeed)).toLong()
    }

    /**
     * Computes the HUD playback position already projected onto the synchronized lyric timeline
     * using the same offset adjustment helper as line activation.
     */
    fun calculateLyricPositionMs(
        isPlaying: Boolean,
        anchorPositionMs: Long,
        playbackSpeed: Float,
        anchorTimestampMs: Long,
        nowMs: Long,
        lyricsOffsetMs: Long = 0L,
        trackOffsetMs: Long = 0L
    ): Long {
        val rawPosMs = calculatePositionMs(
            isPlaying = isPlaying,
            anchorPositionMs = anchorPositionMs,
            playbackSpeed = playbackSpeed,
            anchorTimestampMs = anchorTimestampMs,
            nowMs = nowMs
        )
        return LyricsTimingEngine.adjustPositionForLyrics(
            positionMs = rawPosMs,
            lyricsOffsetMs = lyricsOffsetMs,
            trackOffsetMs = trackOffsetMs
        )
    }

    fun reconcilePlaybackState(
        current: PlaybackSyncSnapshot,
        newPlaying: Boolean,
        newPositionMs: Long,
        newSpeed: Float,
        newUpdatedTimestampMs: Long,
        nowMs: Long
    ): PlaybackReconcileResult {
        val effectiveSpeed = sanitizeSpeed(newSpeed)

        // Skip redundant identical IPC updates so repeated emissions never perturb timers or invalidation loops.
        if (current.isPlaying == newPlaying &&
            current.reportedPositionMs == newPositionMs &&
            current.playbackSpeed == effectiveSpeed &&
            current.lastReportedTimestampMs == newUpdatedTimestampMs
        ) {
            return PlaybackReconcileResult(
                changed = false,
                isSeeking = false,
                snapshot = current
            )
        }

        val currentPredictedMs = calculatePositionMs(
            isPlaying = current.isPlaying,
            anchorPositionMs = current.anchorPositionMs,
            playbackSpeed = current.playbackSpeed,
            anchorTimestampMs = current.anchorTimestampMs,
            nowMs = nowMs
        )
        val incomingNowMs = calculatePositionMs(
            isPlaying = newPlaying,
            anchorPositionMs = newPositionMs,
            playbackSpeed = effectiveSpeed,
            anchorTimestampMs = newUpdatedTimestampMs,
            nowMs = nowMs
        )

        val rawBackwardJump = current.isPlaying && newPlaying &&
            (current.reportedPositionMs - newPositionMs > BACKWARD_JITTER_GUARD_MS)
        val largePositionJump = abs(newPositionMs - current.anchorPositionMs) > SEEK_JUMP_THRESHOLD_MS ||
            abs(incomingNowMs - currentPredictedMs) > SEEK_JUMP_THRESHOLD_MS
        val isSeeking = rawBackwardJump || largePositionJump

        val (resolvedAnchorPos, resolvedAnchorTs) = if (
            current.isPlaying &&
            newPlaying &&
            !isSeeking &&
            incomingNowMs < currentPredictedMs &&
            (currentPredictedMs - incomingNowMs) <= BACKWARD_JITTER_GUARD_MS
        ) {
            // Minor backward IPC delivery jitter: hold the predicted monotonic clock so karaoke sweep
            // and adaptive scroll do not twitch backward and snap forward on the next tick.
            currentPredictedMs to nowMs
        } else {
            newPositionMs to newUpdatedTimestampMs
        }

        return PlaybackReconcileResult(
            changed = true,
            isSeeking = isSeeking,
            snapshot = PlaybackSyncSnapshot(
                isPlaying = newPlaying,
                anchorPositionMs = resolvedAnchorPos,
                reportedPositionMs = newPositionMs,
                playbackSpeed = effectiveSpeed,
                anchorTimestampMs = resolvedAnchorTs,
                lastReportedTimestampMs = newUpdatedTimestampMs
            )
        )
    }

    fun smoothApproach(
        current: Float,
        target: Float,
        dtMs: Float,
        timeConstantMs: Float = SCROLL_TIME_CONSTANT_MS,
        snapEpsilonPx: Float = SCROLL_SNAP_EPSILON_PX
    ): Float {
        if (!current.isFinite() || !target.isFinite()) return 0f
        val diff = target - current
        if (abs(diff) <= snapEpsilonPx) return target

        val clampedDt = if (dtMs.isFinite()) dtMs.coerceIn(0f, MAX_FRAME_DELTA_MS) else 0f
        if (clampedDt <= 0f) return current

        val tau = timeConstantMs.coerceAtLeast(1f)
        val alpha = (1.0 - exp((-clampedDt / tau).toDouble())).toFloat().coerceIn(0f, 1f)
        val next = current + (diff * alpha)
        return if (abs(target - next) <= snapEpsilonPx) target else next
    }

    fun computeDecelerateProgress(
        elapsedNanos: Long,
        durationNanos: Long,
        factor: Float = 1.5f
    ): Float {
        if (durationNanos <= 0L) return 1f
        val raw = (elapsedNanos.toDouble() / durationNanos.toDouble()).toFloat().coerceIn(0f, 1f)
        if (raw <= 0f) return 0f
        if (raw >= 1f) return 1f
        val inverse = (1.0 - raw.toDouble()).coerceIn(0.0, 1.0)
        return (1.0 - inverse.pow((2.0 * factor).coerceAtLeast(0.1))).toFloat().coerceIn(0f, 1f)
    }
}
