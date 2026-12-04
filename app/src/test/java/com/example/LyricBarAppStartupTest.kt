package com.example

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.example.data.preferences.HudBackdropStyle
import com.example.data.preferences.UserPreferencesRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class LyricBarAppStartupTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `concurrent and repeated migrateLegacyPreferencesIfNeeded calls preserve preferences safely`() = runBlocking {
        val dir = tempFolder.newFolder("migration_ds")
        val dataStore = PreferenceDataStoreFactory.create(
            scope = CoroutineScope(Dispatchers.IO + SupervisorJob()),
            produceFile = { File(dir, "migration.preferences_pb") }
        )
        dataStore.edit { prefs ->
            prefs[stringPreferencesKey("hud_backdrop_style")] = "GLASS"
            prefs[floatPreferencesKey("hud_backdrop_opacity")] = 0.72f
        }
        val repo = UserPreferencesRepository(dataStore)

        // Concurrent invocations + repeated invocation
        listOf(
            async(Dispatchers.IO) { repo.migrateLegacyPreferencesIfNeeded() },
            async(Dispatchers.Default) { repo.migrateLegacyPreferencesIfNeeded() }
        ).awaitAll()
        repo.migrateLegacyPreferencesIfNeeded()

        val loaded = repo.userPreferencesFlow.first()
        assertEquals(HudBackdropStyle.BLACK, loaded.hudBackdropStyle)
        assertEquals(0.72f, loaded.hudBackdropOpacity, 0.001f)
    }

    @Test
    fun `shouldAutoStartOverlay with distinctUntilChanged suppresses redundant emissions and tracks real transitions`() = runBlocking {
        data class OverlayInputs(
            val overlayEnabled: Boolean,
            val autoShowOnPlayback: Boolean,
            val isPlaying: Boolean
        )

        val flow = MutableStateFlow(OverlayInputs(overlayEnabled = true, autoShowOnPlayback = true, isPlaying = false))
        val emitted = mutableListOf<Boolean>()
        val job = launch(Dispatchers.Unconfined) {
            flow.combine(MutableStateFlow(Unit)) { inputs, _ ->
                LyricBarApp.shouldAutoStartOverlay(
                    overlayEnabled = inputs.overlayEnabled,
                    autoShowOnPlayback = inputs.autoShowOnPlayback,
                    isPlaying = inputs.isPlaying
                )
            }
                .distinctUntilChanged()
                .collect { emitted.add(it) }
        }

        assertEquals(listOf(false), emitted)

        // Unchanged effective state (false -> false)
        flow.value = OverlayInputs(overlayEnabled = false, autoShowOnPlayback = true, isPlaying = false)
        assertEquals(listOf(false), emitted)

        // Start playing while enabled -> true
        flow.value = OverlayInputs(overlayEnabled = true, autoShowOnPlayback = true, isPlaying = true)
        assertEquals(listOf(false, true), emitted)

        // Unchanged true -> true
        flow.value = OverlayInputs(overlayEnabled = true, autoShowOnPlayback = true, isPlaying = true)
        assertEquals(listOf(false, true), emitted)

        // Toggle overlayEnabled off -> false
        flow.value = OverlayInputs(overlayEnabled = false, autoShowOnPlayback = true, isPlaying = true)
        assertEquals(listOf(false, true, false), emitted)

        job.cancel()
        assertTrue(LyricBarApp.shouldAutoStartOverlay(overlayEnabled = true, autoShowOnPlayback = true, isPlaying = true))
        assertFalse(LyricBarApp.shouldAutoStartOverlay(overlayEnabled = false, autoShowOnPlayback = true, isPlaying = true))
        assertFalse(LyricBarApp.shouldAutoStartOverlay(overlayEnabled = true, autoShowOnPlayback = false, isPlaying = true))
        assertFalse(LyricBarApp.shouldAutoStartOverlay(overlayEnabled = true, autoShowOnPlayback = true, isPlaying = false))
    }
}
