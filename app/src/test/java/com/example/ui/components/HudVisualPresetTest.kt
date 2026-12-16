package com.example.ui.components

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.example.data.preferences.FontOption
import com.example.data.preferences.HudBackdropStyle
import com.example.data.preferences.HudVisualPreset
import com.example.data.preferences.UserPreferencesRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class HudVisualPresetTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `each preset applies documented properties and satisfies HUD contrast policy`() = runBlocking {
        val storeFile = tempFolder.newFile("presets_all.preferences_pb")
        val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        try {
            val dataStore = PreferenceDataStoreFactory.create(scope = scope) { storeFile }
            val repo = UserPreferencesRepository(dataStore)

            for (preset in HudVisualPreset.entries) {
                repo.applyHudVisualPreset(preset)
                val prefs = repo.userPreferencesFlow.first()

                assertEquals(preset, HudVisualPreset.resolveMatchingPreset(prefs))
                assertEquals(preset.hudBackdropEnabled, prefs.hudBackdropEnabled)
                assertEquals(preset.hudBackdropStyle, prefs.hudBackdropStyle)
                assertEquals(preset.hudBackdropOpacity, prefs.hudBackdropOpacity, 0.001f)
                assertEquals(preset.overlayTextSizeSp, prefs.overlayTextSizeSp, 0.01f)
                assertEquals(preset.overlayTextOpacity, prefs.overlayTextOpacity, 0.001f)
                assertEquals(preset.hudBoldLyrics, prefs.hudBoldLyrics)
                assertEquals(preset.textShadowEnabled, prefs.textShadowEnabled)
                assertEquals(preset.hudDynamicAccentEnabled, prefs.hudDynamicAccentEnabled)
                assertEquals(preset.hudActiveLyricColor, prefs.hudActiveLyricColor)
                assertEquals(preset.hudInactiveLyricColor, prefs.hudInactiveLyricColor)
                assertEquals(preset.karaokeEnhancedGlow, prefs.karaokeEnhancedGlow)

                assertNull(
                    "Preset ${preset.title} must pass HUD readability evaluation without warnings",
                    HudColorSystem.evaluateReadability(
                        backdropEnabled = prefs.hudBackdropEnabled,
                        backdropStyle = prefs.hudBackdropStyle,
                        backdropOpacity = prefs.hudBackdropOpacity,
                        activeColor = prefs.hudActiveLyricColor,
                        inactiveColor = prefs.hudInactiveLyricColor
                    )
                )
            }
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `applying presets preserves unrelated preferences`() = runBlocking {
        val storeFile = tempFolder.newFile("presets_preserve.preferences_pb")
        val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        try {
            val dataStore = PreferenceDataStoreFactory.create(scope = scope) { storeFile }
            val repo = UserPreferencesRepository(dataStore)

            repo.setHudBackdropCornerRadiusDp(26)
            repo.setHudBackdropHorizontalPaddingDp(24)
            repo.setHudBackdropVerticalPaddingDp(14)
            repo.setOverlayTextAlign("LEFT")
            repo.setSingleLineLyrics(true)
            repo.setHudInteractionLocked(true)
            repo.setSelectedFont(FontOption.INTER)

            repo.applyHudVisualPreset(HudVisualPreset.MIDNIGHT)
            val afterMidnight = repo.userPreferencesFlow.first()
            assertEquals(26, afterMidnight.hudBackdropCornerRadiusDp)
            assertEquals(24, afterMidnight.hudBackdropHorizontalPaddingDp)
            assertEquals(14, afterMidnight.hudBackdropVerticalPaddingDp)
            assertEquals("LEFT", afterMidnight.overlayTextAlign)
            assertTrue(afterMidnight.singleLineLyrics)
            assertTrue(afterMidnight.hudInteractionLocked)
            assertEquals(FontOption.INTER, afterMidnight.selectedFont)

            repo.applyHudVisualPreset(HudVisualPreset.FROSTED)
            val afterFrosted = repo.userPreferencesFlow.first()
            assertEquals(26, afterFrosted.hudBackdropCornerRadiusDp)
            assertEquals("LEFT", afterFrosted.overlayTextAlign)
            assertTrue(afterFrosted.hudInteractionLocked)
            assertEquals(FontOption.INTER, afterFrosted.selectedFont)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `manual customization after selecting a preset transitions to custom without snapping back`() = runBlocking {
        val storeFile = tempFolder.newFile("presets_manual_override.preferences_pb")
        val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        try {
            val dataStore = PreferenceDataStoreFactory.create(scope = scope) { storeFile }
            val repo = UserPreferencesRepository(dataStore)

            repo.applyHudVisualPreset(HudVisualPreset.KARAOKE)
            assertEquals(HudVisualPreset.KARAOKE, HudVisualPreset.resolveMatchingPreset(repo.userPreferencesFlow.first()))

            // User manually customizes backdrop opacity
            repo.setHudBackdropOpacity(0.50f)
            val customized = repo.userPreferencesFlow.first()
            assertEquals(0.50f, customized.hudBackdropOpacity, 0.001f)
            assertNull(
                "Manual customization must clear active preset match without snapping back",
                HudVisualPreset.resolveMatchingPreset(customized)
            )
            // Other KARAOKE properties remain as applied
            assertTrue(customized.hudDynamicAccentEnabled)
            assertTrue(customized.hudBoldLyrics)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `repeated preset selection is deterministic and survives repository restart`() = runBlocking {
        val storeFile = tempFolder.newFile("presets_restart.preferences_pb")
        val scope1 = CoroutineScope(Dispatchers.IO + SupervisorJob())
        try {
            val dataStore1 = PreferenceDataStoreFactory.create(scope = scope1) { storeFile }
            val repo1 = UserPreferencesRepository(dataStore1)

            repo1.applyHudVisualPreset(HudVisualPreset.FROSTED)
            val firstPass = repo1.userPreferencesFlow.first()
            repo1.applyHudVisualPreset(HudVisualPreset.FROSTED)
            val secondPass = repo1.userPreferencesFlow.first()
            assertEquals(firstPass, secondPass)
            assertEquals(HudVisualPreset.FROSTED, HudVisualPreset.resolveMatchingPreset(secondPass))
        } finally {
            scope1.cancel()
            scope1.coroutineContext[Job]?.join()
        }

        // Reopen DataStore in a new repository instance to simulate app/service restart
        val scope2 = CoroutineScope(Dispatchers.IO + SupervisorJob())
        try {
            val dataStore2 = PreferenceDataStoreFactory.create(scope = scope2) { storeFile }
            val repo2 = UserPreferencesRepository(dataStore2)
            val restored = repo2.userPreferencesFlow.first()
            assertEquals(HudVisualPreset.FROSTED, HudVisualPreset.resolveMatchingPreset(restored))
        } finally {
            scope2.cancel()
            scope2.coroutineContext[Job]?.join()
        }
    }

    @Test
    fun `legacy Black and Grey backdrop migration remains intact and Frosted uses neutral Grey fill only`() = runBlocking {
        val storeFile = tempFolder.newFile("presets_legacy_backdrop.preferences_pb")
        val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        try {
            val dataStore = PreferenceDataStoreFactory.create(scope = scope) { storeFile }
            dataStore.edit { it[stringPreferencesKey("hud_backdrop_style")] = "GLASS" }
            val repo = UserPreferencesRepository(dataStore)
            repo.migrateLegacyPreferencesIfNeeded()
            val migrated = repo.userPreferencesFlow.first()
            assertEquals(HudBackdropStyle.BLACK, migrated.hudBackdropStyle)

            // Frosted preset maps strictly to supported GREY backdrop (no blur rendering)
            repo.applyHudVisualPreset(HudVisualPreset.FROSTED)
            val frosted = repo.userPreferencesFlow.first()
            assertEquals(HudBackdropStyle.GREY, frosted.hudBackdropStyle)
            assertFalse(frosted.hudDynamicAccentEnabled)

            val appearance = MinimalOverlayView.computeBackdropAppearance(
                style = frosted.hudBackdropStyle.name,
                opacity = frosted.hudBackdropOpacity
            )
            assertEquals("GREY", appearance.style)
            assertEquals(HudColorSystem.GREY_BACKDROP_COLOR, appearance.fillColor)
        } finally {
            scope.cancel()
        }
    }
}
