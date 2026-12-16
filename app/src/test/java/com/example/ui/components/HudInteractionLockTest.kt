package com.example.ui.components

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.example.data.preferences.UserPreferencesRepository
import com.example.service.HudDisplayGeometry
import com.example.service.HudOrientation
import com.example.service.HudOverlayProfile
import com.example.service.HudPositioningEngine
import com.example.service.OverlayService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class HudInteractionLockTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private class TestHudInteractionHarness(
        initialBounds: HudWindowBounds,
        var geometry: HudDisplayGeometry
    ) {
        var windowBounds: HudWindowBounds = initialBounds
            private set
        var tapResyncCount: Int = 0
            private set
        var tripleTapLaunchCount: Int = 0
            private set
        var commitCount: Int = 0
            private set
        var committedOrientations = mutableListOf<HudOrientation>()

        val holdController = HudHoldGestureController(touchSlopPx = 24f)
        val tripleTapDetector = HudTripleTapDetector(tapTouchSlopPx = 16f)
        val coordinator = HudDragTransactionCoordinator(
            holdController = holdController,
            readBounds = { windowBounds },
            applyDragBounds = { target ->
                val resolved = HudPositioningEngine.resolveBounds(
                    profile = HudOverlayProfile(target.x, target.y, target.width, target.height),
                    geometry = geometry
                )
                windowBounds = HudWindowBounds(
                    x = resolved.x,
                    y = resolved.y,
                    width = resolved.widthPx,
                    height = resolved.effectiveHeightPx
                )
            },
            restoreBounds = { snapshot ->
                windowBounds = snapshot
            },
            commitBounds = { orientation, _ ->
                commitCount++
                committedOrientations.add(orientation)
            },
            onTapAction = { tapResyncCount++ }
        )

        fun simulateNormalTap(rawX: Float, rawY: Float, pointerId: Int, downTimeMs: Long, upTimeMs: Long) {
            if (coordinator.onNormalDown(rawX, rawY, pointerId)) {
                tripleTapDetector.onDown(rawX, rawY, pointerId, downTimeMs)
                if (coordinator.onNormalUp() == HudHoldGestureController.UpResult.TRIGGER_TAP) {
                    if (!coordinator.isClickThroughEnabled &&
                        tripleTapDetector.onUp(pointerId, upTimeMs)
                    ) {
                        tripleTapLaunchCount++
                    }
                }
            }
        }
    }

    private fun createRepo(name: String): UserPreferencesRepository {
        val file = tempFolder.newFile("$name.preferences_pb")
        val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        val dataStore = PreferenceDataStoreFactory.create(scope = scope, produceFile = { file })
        return UserPreferencesRepository(dataStore)
    }

    private fun portraitGeometry() = HudDisplayGeometry(
        windowWidthPx = 1080,
        windowHeightPx = 2400,
        density = 2.75f,
        navBottomPx = 132,
        statusTopPx = 84
    )

    private fun landscapeGeometry() = HudDisplayGeometry(
        windowWidthPx = 2400,
        windowHeightPx = 1080,
        density = 2.75f,
        cutoutLeftPx = 88,
        navBottomPx = 66,
        statusTopPx = 66
    )

    @Test
    fun `interaction lock prevents dragging and resizing while preserving tap resync and triple-tap launch`() {
        val initial = HudWindowBounds(x = 100, y = 240, width = 800, height = 160)
        val harness = TestHudInteractionHarness(initial, portraitGeometry())

        harness.coordinator.setInteractionLocked(true)
        assertTrue(harness.coordinator.isInteractionLocked)

        // Attempt 1s hold-to-reposition while locked -> must not enter reposition or move bounds
        assertTrue(harness.coordinator.onNormalDown(300f, 300f, pointerId = 0))
        assertFalse(harness.coordinator.onHoldTimeout(HudOrientation.PORTRAIT, elapsedMs = 1000L))
        assertFalse(
            harness.coordinator.onNormalDragMove(450f, 450f) { b, dx, dy ->
                HudBoundsCalculator.computeNormalMoveBounds(b, dx, dy, null)
            }
        )
        assertEquals(HudHoldGestureController.UpResult.NONE, harness.coordinator.onNormalUp())
        assertEquals(initial, harness.windowBounds)
        assertEquals(0, harness.commitCount)
        assertEquals("Long hold while locked must not trigger accidental tap", 0, harness.tapResyncCount)

        // Attempt edit-mode drag/resize while locked -> must be rejected
        assertNull(harness.coordinator.onEditDown(HudOrientation.PORTRAIT, 300f, 300f))
        assertFalse(
            harness.coordinator.onEditMove(500f, 500f) { b, dx, dy ->
                HudBoundsCalculator.computeEditMoveBounds(b, dx, dy, TouchTarget.RESIZE_BR, null)
            }
        )
        assertFalse(harness.coordinator.onEditUp())
        assertEquals(initial, harness.windowBounds)

        // Short single-tap resync and triple-tap app launch remain functional while locked
        harness.simulateNormalTap(300f, 300f, pointerId = 0, downTimeMs = 100L, upTimeMs = 180L)
        assertEquals(1, harness.tapResyncCount)
        assertEquals(0, harness.tripleTapLaunchCount)

        harness.simulateNormalTap(302f, 301f, pointerId = 0, downTimeMs = 260L, upTimeMs = 330L)
        harness.simulateNormalTap(299f, 300f, pointerId = 0, downTimeMs = 410L, upTimeMs = 480L)
        assertEquals(3, harness.tapResyncCount)
        assertEquals(1, harness.tripleTapLaunchCount)
    }

    @Test
    fun `unlocking restores normal hold-drag and edit-mode resize without triggering tap`() {
        val initial = HudWindowBounds(x = 100, y = 240, width = 800, height = 160)
        val harness = TestHudInteractionHarness(initial, portraitGeometry())

        harness.coordinator.setInteractionLocked(true)
        assertNull(harness.coordinator.onEditDown(HudOrientation.PORTRAIT, 200f, 200f))

        // Unlock -> both normal hold-drag and edit resize work again
        harness.coordinator.setInteractionLocked(false)

        assertTrue(harness.coordinator.onNormalDown(200f, 200f, pointerId = 0))
        assertTrue(harness.coordinator.onHoldTimeout(HudOrientation.PORTRAIT, elapsedMs = 1000L))
        assertTrue(
            harness.coordinator.onNormalDragMove(280f, 320f) { b, dx, dy ->
                HudBoundsCalculator.computeNormalMoveBounds(b, dx, dy, null)
            }
        )
        assertEquals(HudHoldGestureController.UpResult.COMMIT_REPOSITION, harness.coordinator.onNormalUp())
        assertEquals(1, harness.commitCount)
        assertEquals(0, harness.tapResyncCount)
        assertEquals(180, harness.windowBounds.x)

        // Edit resize while unlocked does not trigger tap
        assertNotNull(harness.coordinator.onEditDown(HudOrientation.PORTRAIT, 980f, 400f))
        assertTrue(
            harness.coordinator.onEditMove(1030f, 450f) { b, dx, dy ->
                HudBoundsCalculator.computeEditMoveBounds(b, dx, dy, TouchTarget.RESIZE_BR, null)
            }
        )
        assertTrue(harness.coordinator.onEditUp())
        assertEquals(2, harness.commitCount)
        assertEquals(0, harness.tapResyncCount)
        assertTrue(harness.windowBounds.width > 800)
    }

    @Test
    fun `enabling interaction lock during active edit rolls back drag and clears persisted edit mode`() = runBlocking {
        val repo = createRepo("lock_during_edit")
        val initial = HudWindowBounds(x = 100, y = 240, width = 800, height = 160)
        val harness = TestHudInteractionHarness(initial, portraitGeometry())

        // Start edit drag
        repo.setDragRepositionMode(true)
        assertTrue(repo.userPreferencesFlow.first().isDragRepositionMode)
        assertNotNull(harness.coordinator.onEditDown(HudOrientation.PORTRAIT, 200f, 200f))
        assertTrue(
            harness.coordinator.onEditMove(320f, 360f) { b, dx, dy ->
                HudBoundsCalculator.computeEditMoveBounds(b, dx, dy, TouchTarget.MOVE, null)
            }
        )
        assertTrue(harness.windowBounds.x != initial.x)

        // Enabling interaction lock rolls back uncommitted drag and persists lock=true, dragMode=false
        assertTrue(harness.coordinator.setInteractionLocked(true))
        assertEquals(initial, harness.windowBounds)
        assertFalse(harness.coordinator.isTransactionActive)

        repo.setHudInteractionLocked(true)
        val prefs = repo.userPreferencesFlow.first()
        assertTrue(prefs.hudInteractionLocked)
        assertFalse(prefs.isDragRepositionMode)
        assertFalse(
            OverlayService.resolveEffectiveDragMode(
                dragModeRequested = true,
                clickThroughEnabled = false,
                interactionLocked = prefs.hudInteractionLocked
            )
        )

        // Attempting to re-enable drag mode while locked is ignored
        repo.setDragRepositionMode(true)
        assertFalse(repo.userPreferencesFlow.first().isDragRepositionMode)
    }

    @Test
    fun `click-through takes precedence over lock, drag, and tap gestures`() {
        val initial = HudWindowBounds(x = 100, y = 240, width = 800, height = 160)
        val harness = TestHudInteractionHarness(initial, portraitGeometry())

        harness.coordinator.setClickThroughEnabled(true)
        assertFalse(harness.coordinator.onNormalDown(200f, 200f, pointerId = 0))
        assertNull(harness.coordinator.onEditDown(HudOrientation.PORTRAIT, 200f, 200f))
        assertEquals(0, harness.tapResyncCount)
        assertEquals(0, harness.tripleTapLaunchCount)
        assertFalse(
            OverlayService.resolveEffectiveDragMode(
                dragModeRequested = true,
                clickThroughEnabled = true,
                interactionLocked = false
            )
        )
    }

    @Test
    fun `multi-pointer gesture cancels pending hold and invalidates triple-tap without triggering tap`() {
        val initial = HudWindowBounds(x = 100, y = 240, width = 800, height = 160)
        val harness = TestHudInteractionHarness(initial, portraitGeometry())

        assertTrue(harness.coordinator.onNormalDown(200f, 200f, pointerId = 0))
        harness.tripleTapDetector.onDown(200f, 200f, pointerId = 0, timestampMs = 100L)

        // Secondary pointer down cancels pending hold and invalidates triple-tap
        assertTrue(harness.coordinator.onNormalMultiPointerDown())
        harness.tripleTapDetector.onMultiPointerDown()

        assertEquals(HudHoldGestureController.UpResult.NONE, harness.coordinator.onNormalUp())
        assertFalse(harness.tripleTapDetector.onUp(pointerId = 0, timestampMs = 180L))
        assertEquals(0, harness.tapResyncCount)
        assertEquals(0, harness.tripleTapLaunchCount)
    }

    @Test
    fun `drag beyond slop does not trigger tap or triple-tap and preserves orientation positioning`() {
        val initial = HudWindowBounds(x = 120, y = 160, width = 900, height = 150)
        val harness = TestHudInteractionHarness(initial, landscapeGeometry())

        // Drag movement beyond slop cancels pending hold and does not trigger tap
        assertTrue(harness.coordinator.onNormalDown(300f, 300f, pointerId = 0))
        harness.tripleTapDetector.onDown(300f, 300f, pointerId = 0, timestampMs = 100L)
        assertTrue(harness.coordinator.onNormalMovePending(360f, 300f))
        harness.tripleTapDetector.onMove(360f, 300f, pointerId = 0)
        assertEquals(HudHoldGestureController.UpResult.NONE, harness.coordinator.onNormalUp())
        assertFalse(harness.tripleTapDetector.onUp(pointerId = 0, timestampMs = 180L))
        assertEquals(0, harness.tapResyncCount)

        // Valid hold-drag in landscape commits with LANDSCAPE orientation
        assertTrue(harness.coordinator.onNormalDown(300f, 300f, pointerId = 0))
        assertTrue(harness.coordinator.onHoldTimeout(HudOrientation.LANDSCAPE, elapsedMs = 1000L))
        assertTrue(
            harness.coordinator.onNormalDragMove(420f, 350f) { b, dx, dy ->
                HudBoundsCalculator.computeNormalMoveBounds(b, dx, dy, null)
            }
        )
        assertEquals(HudHoldGestureController.UpResult.COMMIT_REPOSITION, harness.coordinator.onNormalUp())
        assertEquals(listOf(HudOrientation.LANDSCAPE), harness.committedOrientations)
    }
}
