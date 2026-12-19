package com.example.ui.components

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.example.data.preferences.FontOption
import com.example.data.preferences.HudBackdropStyle
import com.example.data.preferences.HudBlurSettings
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
    fun `blur intensity is bounded persisted and converted from dp to pixel radius`() = runBlocking {
        val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        try {
            val dataStore = PreferenceDataStoreFactory.create(scope = scope) { tempFolder.newFile("blur_intensity.preferences_pb") }
            val repo = UserPreferencesRepository(dataStore)
            assertEquals(HudBlurSettings.DEFAULT_INTENSITY_DP, repo.userPreferencesFlow.first().hudBlurIntensityDp)
            repo.setHudBlurIntensityDp(-10)
            assertEquals(HudBlurSettings.MIN_INTENSITY_DP, repo.userPreferencesFlow.first().hudBlurIntensityDp)
            repo.setHudBlurIntensityDp(90)
            assertEquals(HudBlurSettings.MAX_INTENSITY_DP, repo.userPreferencesFlow.first().hudBlurIntensityDp)
            assertEquals(48, HudBlurSettings.toRadiusPx(24, 2f))
            assertEquals(96, HudBlurSettings.toRadiusPx(100, 2f))
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `legacy Grey maps to White and explicit legacy Frosted selection maps to live Frosted`() = runBlocking {
        val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        try {
            val file = tempFolder.newFile("legacy_modes.preferences_pb")
            val store = PreferenceDataStoreFactory.create(scope = scope) { file }
            store.edit { p ->
                p[booleanPreferencesKey("hud_backdrop_enabled")] = true
                p[stringPreferencesKey("hud_backdrop_style")] = "GREY"
            }
            val repo = UserPreferencesRepository(store)
            assertEquals(HudBackdropStyle.WHITE, repo.userPreferencesFlow.first().hudBackdropStyle)
            store.edit { p ->
                p[floatPreferencesKey("hud_backdrop_opacity")] = 0.70f
                p[floatPreferencesKey("overlay_text_size")] = 15f
                p[booleanPreferencesKey("overlay_text_shadow")] = false
            }
            assertEquals(
                "A manually customized Grey backdrop must remain White even if other values match the old preset",
                HudBackdropStyle.WHITE,
                repo.userPreferencesFlow.first().hudBackdropStyle
            )
            store.edit { p -> p[booleanPreferencesKey("hud_frosted_backdrop_enabled")] = true }
            assertEquals(HudBackdropStyle.FROSTED, repo.userPreferencesFlow.first().hudBackdropStyle)
        } finally { scope.cancel() }
    }

    @Test
    fun `legacy backdrop combinations normalize to three modes without resetting appearance values`() = runBlocking {
        val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        try {
            val store = PreferenceDataStoreFactory.create(scope = scope) {
                tempFolder.newFile("legacy_backdrop_combinations.preferences_pb")
            }
            store.edit { prefs ->
                prefs[booleanPreferencesKey("hud_backdrop_enabled")] = true
                prefs[booleanPreferencesKey("hud_frosted_backdrop_enabled")] = false
                prefs[stringPreferencesKey("hud_backdrop_style")] = "GREY"
                prefs[intPreferencesKey("hud_blur_intensity_dp")] = 31
                prefs[floatPreferencesKey("hud_backdrop_opacity")] = 0.43f
                prefs[booleanPreferencesKey("glass_finish_enabled")] = false
                prefs[booleanPreferencesKey("glass_rim_enabled")] = false
                prefs[intPreferencesKey("glass_rim_intensity")] = 71
                prefs[booleanPreferencesKey("glass_refraction_enabled")] = true
                prefs[intPreferencesKey("glass_refraction_intensity")] = 62
                prefs[booleanPreferencesKey("glass_shadow_enabled")] = false
                prefs[intPreferencesKey("glass_shadow_intensity")] = 48
            }
            val repo = UserPreferencesRepository(store)

            val legacyWhite = repo.userPreferencesFlow.first()
            assertEquals(HudBackdropStyle.WHITE, legacyWhite.hudBackdropStyle)
            assertEquals(31, legacyWhite.hudBlurIntensityDp)
            assertEquals(0.43f, legacyWhite.hudBackdropOpacity, 0.001f)
            assertFalse(legacyWhite.glassFinishEnabled)
            assertFalse(legacyWhite.glassRimEnabled)
            assertEquals(71, legacyWhite.glassRimIntensity)
            assertTrue(legacyWhite.glassRefractionEnabled)
            assertEquals(62, legacyWhite.glassRefractionIntensity)
            assertFalse(legacyWhite.glassShadowEnabled)
            assertEquals(48, legacyWhite.glassShadowIntensity)

            store.edit { prefs ->
                prefs[booleanPreferencesKey("hud_frosted_backdrop_enabled")] = true
                prefs[stringPreferencesKey("hud_backdrop_style")] = "BLACK"
            }
            assertEquals(
                "The explicit legacy Frosted selection takes precedence over the retained solid tone",
                HudBackdropStyle.FROSTED,
                repo.userPreferencesFlow.first().hudBackdropStyle
            )
            store.edit { prefs ->
                prefs[booleanPreferencesKey("hud_frosted_backdrop_enabled")] = false
                prefs[stringPreferencesKey("hud_backdrop_style")] = "GREY"
            }

            repo.setHudBackdropStyle(HudBackdropStyle.FROSTED)
            val frosted = repo.userPreferencesFlow.first()
            assertEquals(HudBackdropStyle.FROSTED, frosted.hudBackdropStyle)
            assertTrue(frosted.hudBackdropEnabled)
            assertTrue(frosted.hudFrostedBackdropEnabled)
            assertEquals(31, frosted.hudBlurIntensityDp)
            assertEquals(0.43f, frosted.hudBackdropOpacity, 0.001f)
            assertFalse(frosted.glassFinishEnabled)
            assertFalse(frosted.glassRimEnabled)
            assertEquals(71, frosted.glassRimIntensity)
            assertEquals(62, frosted.glassRefractionIntensity)
            assertEquals(48, frosted.glassShadowIntensity)

            repo.setHudBackdropStyle(HudBackdropStyle.BLACK)
            val black = repo.userPreferencesFlow.first()
            assertEquals(HudBackdropStyle.BLACK, black.hudBackdropStyle)
            assertFalse(black.hudFrostedBackdropEnabled)
            assertEquals(31, black.hudBlurIntensityDp)
            assertEquals(0.43f, black.hudBackdropOpacity, 0.001f)
            assertFalse(black.glassFinishEnabled)
            assertEquals(71, black.glassRimIntensity)
            assertEquals(62, black.glassRefractionIntensity)
            assertEquals(48, black.glassShadowIntensity)

            // The Minimal preset's hidden backdrop remains hidden while its selected style persists.
            repo.applyHudVisualPreset(HudVisualPreset.MINIMAL)
            val minimal = repo.userPreferencesFlow.first()
            assertFalse(minimal.hudBackdropEnabled)
            assertEquals(HudBackdropStyle.BLACK, minimal.hudBackdropStyle)
            assertFalse(minimal.glassFinishEnabled)
        } finally {
            scope.cancel()
        }
    }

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
                assertEquals(preset == HudVisualPreset.FROSTED, prefs.hudFrostedBackdropEnabled)
                if (preset == HudVisualPreset.FROSTED) {
                    assertEquals(com.example.data.preferences.HudBlurSettings.DEFAULT_INTENSITY_DP, prefs.hudBlurIntensityDp)
                    assertTrue("Frosted must enable Bold Lyrics", prefs.hudBoldLyrics)
                    assertTrue("Frosted must enable Enhanced Glow", prefs.karaokeEnhancedGlow)
                    assertEquals(HudColorSystem.DEFAULT_ACTIVE_LYRIC_COLOR, prefs.hudActiveLyricColor)
                    assertEquals(HudColorSystem.DEFAULT_INACTIVE_LYRIC_COLOR, prefs.hudInactiveLyricColor)
                    assertTrue("Frosted must enable Glass Finish master", prefs.glassFinishEnabled)
                    assertTrue("Frosted must enable Glass Rim", prefs.glassRimEnabled)
                    assertEquals(35, prefs.glassRimIntensity)
                    assertTrue("Frosted must enable Refraction", prefs.glassRefractionEnabled)
                    assertEquals(35, prefs.glassRefractionIntensity)
                    assertTrue("Frosted must enable Soft Shadow", prefs.glassShadowEnabled)
                    assertEquals(30, prefs.glassShadowIntensity)
                    assertFalse("Frosted must disable Dynamic Accent", prefs.hudDynamicAccentEnabled)
                }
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
            repo.setHudBlurIntensityDp(37)
            val afterMidnight = repo.userPreferencesFlow.first()
            assertEquals(26, afterMidnight.hudBackdropCornerRadiusDp)
            assertEquals(24, afterMidnight.hudBackdropHorizontalPaddingDp)
            assertEquals(14, afterMidnight.hudBackdropVerticalPaddingDp)
            assertEquals("LEFT", afterMidnight.overlayTextAlign)
            assertTrue(afterMidnight.singleLineLyrics)
            assertTrue(afterMidnight.hudInteractionLocked)
            assertEquals(FontOption.INTER, afterMidnight.selectedFont)
            assertEquals(37, afterMidnight.hudBlurIntensityDp)
            assertFalse(afterMidnight.hudFrostedBackdropEnabled)

            repo.applyHudVisualPreset(HudVisualPreset.FROSTED)
            val afterFrosted = repo.userPreferencesFlow.first()
            assertEquals(26, afterFrosted.hudBackdropCornerRadiusDp)
            assertEquals("LEFT", afterFrosted.overlayTextAlign)
            assertTrue(afterFrosted.hudInteractionLocked)
            assertEquals(FontOption.INTER, afterFrosted.selectedFont)
            assertEquals(com.example.data.preferences.HudBlurSettings.DEFAULT_INTENSITY_DP, afterFrosted.hudBlurIntensityDp)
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

            repo.setHudBlurIntensityDp(31)
            assertEquals(
                "Retained intensity must not invalidate non-Frosted presets",
                HudVisualPreset.KARAOKE,
                HudVisualPreset.resolveMatchingPreset(repo.userPreferencesFlow.first())
            )
            repo.setHudBackdropStyle(HudBackdropStyle.FROSTED)
            assertNull(HudVisualPreset.resolveMatchingPreset(repo.userPreferencesFlow.first()))

            // Manual glass finish switch change while on Frosted must resolve to Custom (null)
            repo.applyHudVisualPreset(HudVisualPreset.FROSTED)
            assertEquals(HudVisualPreset.FROSTED, HudVisualPreset.resolveMatchingPreset(repo.userPreferencesFlow.first()))
            repo.setGlassRim(enabled = false)
            assertNull(HudVisualPreset.resolveMatchingPreset(repo.userPreferencesFlow.first()))
            repo.applyHudVisualPreset(HudVisualPreset.FROSTED)
            repo.setGlassRefraction(enabled = false)
            assertNull(HudVisualPreset.resolveMatchingPreset(repo.userPreferencesFlow.first()))
            repo.applyHudVisualPreset(HudVisualPreset.FROSTED)
            repo.setGlassShadow(enabled = false)
            assertNull(HudVisualPreset.resolveMatchingPreset(repo.userPreferencesFlow.first()))
            repo.applyHudVisualPreset(HudVisualPreset.FROSTED)
            repo.setGlassFinishEnabled(false)
            assertNull(HudVisualPreset.resolveMatchingPreset(repo.userPreferencesFlow.first()))
            // Re-applying Frosted turns glass switches back on and restores defaults
            repo.applyHudVisualPreset(HudVisualPreset.FROSTED)
            val reappliedFrosted = repo.userPreferencesFlow.first()
            assertTrue(reappliedFrosted.glassFinishEnabled)
            assertTrue(reappliedFrosted.glassRimEnabled)
            assertEquals(35, reappliedFrosted.glassRimIntensity)
            assertTrue(reappliedFrosted.glassRefractionEnabled)
            assertEquals(35, reappliedFrosted.glassRefractionIntensity)
            assertTrue(reappliedFrosted.glassShadowEnabled)
            assertEquals(30, reappliedFrosted.glassShadowIntensity)
            assertEquals(HudVisualPreset.FROSTED, HudVisualPreset.resolveMatchingPreset(reappliedFrosted))

            // Manual glass intensity changes while on Frosted must resolve to Custom (null)
            repo.setGlassRim(intensity = 100)
            assertNull(HudVisualPreset.resolveMatchingPreset(repo.userPreferencesFlow.first()))
            repo.applyHudVisualPreset(HudVisualPreset.FROSTED)
            repo.setGlassRefraction(intensity = 0)
            assertNull(HudVisualPreset.resolveMatchingPreset(repo.userPreferencesFlow.first()))
            repo.applyHudVisualPreset(HudVisualPreset.FROSTED)
            repo.setGlassShadow(intensity = 0)
            assertNull(HudVisualPreset.resolveMatchingPreset(repo.userPreferencesFlow.first()))
            // Re-applying Frosted restores all non-zero default intensities
            repo.applyHudVisualPreset(HudVisualPreset.FROSTED)
            val restoredIntensities = repo.userPreferencesFlow.first()
            assertEquals(35, restoredIntensities.glassRimIntensity)
            assertEquals(35, restoredIntensities.glassRefractionIntensity)
            assertEquals(30, restoredIntensities.glassShadowIntensity)
            assertEquals(HudVisualPreset.FROSTED, HudVisualPreset.resolveMatchingPreset(restoredIntensities))

            // User manually customizes backdrop opacity
            repo.applyHudVisualPreset(HudVisualPreset.KARAOKE)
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
    fun `legacy Black and Grey backdrop migration remains intact and Frosted selects native blur mode`() = runBlocking {
        val storeFile = tempFolder.newFile("presets_legacy_backdrop.preferences_pb")
        val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        try {
            val dataStore = PreferenceDataStoreFactory.create(scope = scope) { storeFile }
            dataStore.edit { it[stringPreferencesKey("hud_backdrop_style")] = "GLASS" }
            val repo = UserPreferencesRepository(dataStore)
            repo.migrateLegacyPreferencesIfNeeded()
            val migrated = repo.userPreferencesFlow.first()
            assertEquals(HudBackdropStyle.BLACK, migrated.hudBackdropStyle)

            // Frosted uses a transparent native blur surface, without a solid fill.
            repo.applyHudVisualPreset(HudVisualPreset.FROSTED)
            val frosted = repo.userPreferencesFlow.first()
            assertEquals(HudBackdropStyle.FROSTED, frosted.hudBackdropStyle)
            assertTrue(frosted.hudFrostedBackdropEnabled)
            assertFalse(frosted.hudDynamicAccentEnabled)

            val appearance = MinimalOverlayView.computeBackdropAppearance(
                style = frosted.hudBackdropStyle.name,
                opacity = frosted.hudBackdropOpacity
            )
            assertEquals("FROSTED", appearance.style)
            assertEquals(android.graphics.Color.TRANSPARENT, appearance.fillColor)
            assertEquals(0, appearance.fillAlpha)
        } finally {
            scope.cancel()
        }
    }
}
