package com.example.ui.theme

import androidx.compose.ui.graphics.toArgb
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.example.data.preferences.HudBackdropStyle
import com.example.data.preferences.HudVisualPreset
import com.example.data.preferences.ThemePreset
import com.example.data.preferences.UserPreferences
import com.example.data.preferences.UserPreferencesRepository
import com.example.service.ArtworkAccentExtractor
import com.example.service.OverlayService
import com.example.ui.components.HudColorSystem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class CuratedPaletteConsistencyTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `every ThemePreset and legacy alias resolves dark ColorScheme with accessible semantic contrast`() {
        val expectedPrimaries = mapOf(
            ThemePreset.ROSE_QUARTZ to RoseQuartzPrimary,
            ThemePreset.OBSIDIAN_MINT to RoseQuartzPrimary,
            ThemePreset.LAVENDER_MIST to LavenderMistPrimary,
            ThemePreset.MIDNIGHT_AZURE to LavenderMistPrimary,
            ThemePreset.PEACH_EMBER to PeachEmberPrimary,
            ThemePreset.SUNSET_AMBER to PeachEmberPrimary,
            ThemePreset.SAGE_SERENITY to SageSerenityPrimary,
            ThemePreset.CYBER_VIOLET to SageSerenityPrimary
        )

        for (preset in ThemePreset.entries) {
            val scheme = resolveThemeScheme(preset)
            val primary = resolveThemePrimaryColor(preset)
            assertEquals(expectedPrimaries[preset], primary)
            assertEquals(scheme.primary, primary)

            val primaryOnSurface = HudColorSystem.contrastRatio(scheme.primary.toArgb(), scheme.surface.toArgb())
            assertTrue(
                "${preset.name} primary on surface must achieve >= 4.5:1 (was $primaryOnSurface)",
                primaryOnSurface >= 4.5
            )

            val onPrimaryOnPrimary = HudColorSystem.contrastRatio(scheme.onPrimary.toArgb(), scheme.primary.toArgb())
            assertTrue(
                "${preset.name} onPrimary on primary must achieve >= 4.5:1 (was $onPrimaryOnPrimary)",
                onPrimaryOnPrimary >= 4.5
            )

            val onSurfaceContrast = HudColorSystem.contrastRatio(scheme.onSurface.toArgb(), scheme.surfaceContainer.toArgb())
            assertTrue(
                "${preset.name} onSurface on surfaceContainer must achieve >= 7.0:1 (was $onSurfaceContrast)",
                onSurfaceContrast >= 7.0
            )
        }
    }

    @Test
    fun `recommended HUD backdrop colours and swatch ink pass contrast policy on Black and Grey`() {
        for (style in HudBackdropStyle.entries) {
            val (active, inactive) = HudColorSystem.recommendedColorsForBackdrop(style)
            assertNull(
                "Recommended colours for $style must pass readability without warnings",
                HudColorSystem.evaluateReadability(
                    backdropEnabled = true,
                    backdropStyle = style,
                    backdropOpacity = 0.75f,
                    activeColor = active,
                    inactiveColor = inactive
                )
            )
        }

        for (preset in HudColorSystem.curatedPresets) {
            val ink = HudColorSystem.contrastingSwatchInk(preset.argb)
            val contrast = HudColorSystem.contrastRatio(ink, preset.argb)
            assertTrue(
                "Swatch ink for ${preset.label} must achieve >= 4.5:1 (was $contrast)",
                contrast >= 4.5
            )
        }

        // Transparent or null inputs safely fall back
        assertEquals(
            HudColorSystem.DEFAULT_ACTIVE_LYRIC_COLOR,
            HudColorSystem.sanitizeOpaqueColor(0x00112233, HudColorSystem.DEFAULT_ACTIVE_LYRIC_COLOR)
        )
        assertEquals(
            HudColorSystem.DEFAULT_INACTIVE_LYRIC_COLOR,
            HudColorSystem.sanitizeOpaqueColor(null, HudColorSystem.DEFAULT_INACTIVE_LYRIC_COLOR)
        )
    }

    @Test
    fun `curated HUD colours produce warnings when incompatible with Black or Grey composited backdrops`() {
        // Dark curated colour on Black backdrop emits warning with white suggestion
        val darkOnBlack = HudColorSystem.evaluateReadability(
            backdropEnabled = true,
            backdropStyle = HudBackdropStyle.BLACK,
            backdropOpacity = 0.75f,
            activeColor = HudColorSystem.GREY_BACKDROP_ACTIVE_LYRIC_COLOR,
            inactiveColor = HudColorSystem.GREY_BACKDROP_INACTIVE_LYRIC_COLOR
        )
        assertNotNull(darkOnBlack)
        assertEquals(HudColorSystem.DEFAULT_ACTIVE_LYRIC_COLOR, darkOnBlack!!.suggestedActiveColor)

        // Frosted recommends default white and soft white lyric colours
        val (frostedActive, frostedInactive) = HudColorSystem.recommendedColorsForBackdrop(HudBackdropStyle.FROSTED)
        assertEquals(HudColorSystem.DEFAULT_ACTIVE_LYRIC_COLOR, frostedActive)
        assertEquals(HudColorSystem.DEFAULT_INACTIVE_LYRIC_COLOR, frostedInactive)

        // Bright white on high-opacity Grey backdrop emits warning with dark suggestion
        val whiteOnGrey = HudColorSystem.evaluateReadability(
            backdropEnabled = true,
            backdropStyle = HudBackdropStyle.GREY,
            backdropOpacity = 0.75f,
            activeColor = HudColorSystem.DEFAULT_ACTIVE_LYRIC_COLOR,
            inactiveColor = HudColorSystem.DEFAULT_INACTIVE_LYRIC_COLOR
        )
        assertNotNull(whiteOnGrey)
        assertEquals(HudColorSystem.GREY_BACKDROP_ACTIVE_LYRIC_COLOR, whiteOnGrey!!.suggestedActiveColor)
    }

    @Test
    fun `theme palette switch preserves HUD preset and F-01 dynamic backdrop-aware contrast`() = runBlocking {
        val storeFile = tempFolder.newFile("palette_preset_integration.preferences_pb")
        val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        try {
            val dataStore = PreferenceDataStoreFactory.create(scope = scope) { storeFile }
            val repo = UserPreferencesRepository(dataStore)

            // Apply Issue 2 FROSTED preset, then change app ThemePreset -> HUD preset remains intact
            repo.applyHudVisualPreset(HudVisualPreset.FROSTED)
            repo.setThemePreset(ThemePreset.SAGE_SERENITY)
            val afterThemeChange = repo.userPreferencesFlow.first()
            assertEquals(HudVisualPreset.FROSTED, HudVisualPreset.resolveMatchingPreset(afterThemeChange))
            assertEquals(SageSerenityPrimary, resolveThemePrimaryColor(afterThemeChange.themePreset))

            // Dynamic accent on Grey backdrop keeps Grey-aware contrast even after unrelated theme change
            val accent = ArtworkAccentExtractor.buildAccentResult(0xFF00E5FF.toInt())
            val greyDynamicPrefs = UserPreferences(
                hudDynamicAccentEnabled = true,
                hudBackdropEnabled = true,
                hudBackdropStyle = HudBackdropStyle.GREY,
                themePreset = ThemePreset.PEACH_EMBER
            )
            val resolvedGrey = OverlayService.resolveHudAccentColors(greyDynamicPrefs, accent)
            assertNotEquals(accent.activeTextColor, resolvedGrey.activeLyricColor)
            assertTrue(
                HudColorSystem.contrastRatio(resolvedGrey.activeLyricColor, HudColorSystem.GREY_BACKDROP_COLOR) >=
                    HudColorSystem.MIN_DYNAMIC_ACCENT_CONTRAST - 0.05
            )
        } finally {
            scope.cancel()
            scope.coroutineContext[Job]?.join()
        }
    }
}
