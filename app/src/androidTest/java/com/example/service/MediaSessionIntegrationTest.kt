package com.example.service

import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.PlaybackState
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Instrumented integration test exercising real Android [MediaSession], [MediaController],
 * [MediaMetadata], [PlaybackState], and [MediaPlaybackManager] attachment/switching.
 */
@RunWith(AndroidJUnit4::class)
class MediaSessionIntegrationTest {

    private fun runOnMainSync(block: () -> Unit) {
        InstrumentationRegistry.getInstrumentation().runOnMainSync(block)
    }

    @Test
    fun switchingBetweenRealAndroidMediaSessionsUpdatesStateAndIgnoresDestroyedSession() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val sessionA = MediaSession(context, "LyricBarTestSessionA")
        val sessionB = MediaSession(context, "LyricBarTestSessionB")

        try {
            val metaA = MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, "Session A Song")
                .putString(MediaMetadata.METADATA_KEY_ARTIST, "Artist A")
                .putString(MediaMetadata.METADATA_KEY_ALBUM, "Album A")
                .putLong(MediaMetadata.METADATA_KEY_DURATION, 210_000L)
                .build()
            val stateAPlaying = PlaybackState.Builder()
                .setState(PlaybackState.STATE_PLAYING, 42_000L, 1.0f)
                .build()
            sessionA.setMetadata(metaA)
            sessionA.setPlaybackState(stateAPlaying)
            sessionA.isActive = true

            val metaB = MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, "Session B Song")
                .putString(MediaMetadata.METADATA_KEY_ARTIST, "Artist B")
                .putString(MediaMetadata.METADATA_KEY_ALBUM, "Album B")
                .putLong(MediaMetadata.METADATA_KEY_DURATION, 195_000L)
                .build()
            val stateBPlaying = PlaybackState.Builder()
                .setState(PlaybackState.STATE_PLAYING, 5_000L, 1.0f)
                .build()
            sessionB.setMetadata(metaB)
            sessionB.setPlaybackState(stateBPlaying)
            sessionB.isActive = true

            val controllerA = MediaController(context, sessionA.sessionToken)
            val controllerB = MediaController(context, sessionB.sessionToken)
            val manager = MediaPlaybackManager.getInstance(context)

            val reevaluationLatch = CountDownLatch(1)
            runOnMainSync {
                manager.onSessionDestroyedListener = {
                    reevaluationLatch.countDown()
                }
                manager.attachMediaController(controllerA)
            }

            assertEquals(sessionA.sessionToken, manager.activeController?.sessionToken)
            assertEquals("Session A Song", manager.playbackState.value.track?.title)
            assertTrue(manager.playbackState.value.isPlaying)

            // Switch to real session B
            runOnMainSync {
                manager.attachMediaController(controllerB)
            }

            assertEquals(sessionB.sessionToken, manager.activeController?.sessionToken)
            assertEquals("Session B Song", manager.playbackState.value.track?.title)
            assertEquals(5_000L, manager.playbackState.value.positionMs)

            // Late metadata/playback update on detached session A must NOT leak onto session B
            val staleMetaA = MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, "Stale Session A Title")
                .putString(MediaMetadata.METADATA_KEY_ARTIST, "Stale Artist")
                .putString(MediaMetadata.METADATA_KEY_ALBUM, "Stale Album")
                .putLong(MediaMetadata.METADATA_KEY_DURATION, 180_000L)
                .build()
            sessionA.setMetadata(staleMetaA)
            InstrumentationRegistry.getInstrumentation().waitForIdleSync()

            assertEquals("Session B Song", manager.playbackState.value.track?.title)
            assertEquals(sessionB.sessionToken, manager.activeController?.sessionToken)

            // Pausing session B preserves track while marking isPlaying = false and triggering re-evaluation
            val stateBPaused = PlaybackState.Builder()
                .setState(PlaybackState.STATE_PAUSED, 9_000L, 0.0f)
                .build()
            sessionB.setPlaybackState(stateBPaused)
            assertTrue(
                "Pausing active controller should notify listener for multi-session re-evaluation",
                reevaluationLatch.await(3, TimeUnit.SECONDS)
            )
            assertFalse(manager.playbackState.value.isPlaying)
            assertNotNull(manager.playbackState.value.track)

            // Clean up
            runOnMainSync {
                manager.onSessionDestroyedListener = null
                manager.handleNoActiveSessions()
            }
            assertNull(manager.playbackState.value.track)
            assertFalse(manager.playbackState.value.hasActiveSession)
        } finally {
            sessionA.release()
            sessionB.release()
        }
    }
}
