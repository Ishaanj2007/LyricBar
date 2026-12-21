package com.example.ui.theme

import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.example.data.preferences.FontOption
import com.example.data.preferences.UserPreferences
import com.example.data.preferences.UserPreferencesRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class AppTypographyTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `buildAppTypography applies font family to all 13 Material 3 styles`() {
        val family = FontFamily.Monospace
        val typo = buildAppTypography(family, boldTitles = false)

        val allStyles = listOf(
            typo.displayLarge,
            typo.headlineLarge,
            typo.headlineMedium,
            typo.headlineSmall,
            typo.titleLarge,
            typo.titleMedium,
            typo.titleSmall,
            typo.bodyLarge,
            typo.bodyMedium,
            typo.bodySmall,
            typo.labelLarge,
            typo.labelMedium,
            typo.labelSmall
        )
        assertTrue(allStyles.all { it.fontFamily == family })
    }

    @Test
    fun `boldTitles strengthens only title styles and preserves body, label, sizes, and spacing`() {
        val normal = buildAppTypography(FontFamily.SansSerif, boldTitles = false)
        val bold = buildAppTypography(FontFamily.SansSerif, boldTitles = true)

        // Default weights preserved
        assertEquals(FontWeight.SemiBold, normal.titleLarge.fontWeight)
        assertEquals(FontWeight.SemiBold, normal.titleMedium.fontWeight)
        assertEquals(FontWeight.Medium, normal.titleSmall.fontWeight)

        // Bold Titles promotes title-level styles
        assertEquals(FontWeight.Bold, bold.titleLarge.fontWeight)
        assertEquals(FontWeight.Bold, bold.titleMedium.fontWeight)
        assertEquals(FontWeight.Bold, bold.titleSmall.fontWeight)

        // Body and label styles remain untouched
        assertEquals(normal.bodyLarge.fontWeight, bold.bodyLarge.fontWeight)
        assertEquals(normal.bodyMedium.fontWeight, bold.bodyMedium.fontWeight)
        assertEquals(normal.bodySmall.fontWeight, bold.bodySmall.fontWeight)
        assertEquals(normal.labelLarge.fontWeight, bold.labelLarge.fontWeight)
        assertEquals(normal.labelMedium.fontWeight, bold.labelMedium.fontWeight)
        assertEquals(normal.labelSmall.fontWeight, bold.labelSmall.fontWeight)

        // Sizes, line heights, and letter spacing remain unchanged
        assertEquals(normal.titleLarge.fontSize, bold.titleLarge.fontSize)
        assertEquals(normal.titleMedium.lineHeight, bold.titleMedium.lineHeight)
        assertEquals(normal.titleSmall.letterSpacing, bold.titleSmall.letterSpacing)
    }

    @Test
    fun `resolveAppTypography falls back safely when custom font path is missing or invalid`() {
        val fallbackNull = resolveAppTypography(FontOption.SYSTEM, customFontPath = null, boldTitles = false)
        val fallbackBlank = resolveAppTypography(FontOption.SYSTEM, customFontPath = "   ", boldTitles = false)
        val fallbackMissing = resolveAppTypography(
            FontOption.SYSTEM,
            customFontPath = File(tempFolder.root, "does_not_exist.ttf").absolutePath,
            boldTitles = false
        )
        assertEquals(FontFamily.Default, fallbackNull.bodyMedium.fontFamily)
        assertEquals(FontFamily.Default, fallbackBlank.bodyMedium.fontFamily)
        assertEquals(FontFamily.Default, fallbackMissing.bodyMedium.fontFamily)
    }

    @Test
    fun `app font and bold titles default safely, persist across restart, and stay isolated from HUD font`() = runBlocking {
        // Safe defaults preserve existing appearance
        val defaults = UserPreferences()
        assertEquals(FontOption.INTER, defaults.appFontOption)
        assertNull(defaults.appCustomFontId)
        assertFalse(defaults.appBoldTitles)
        assertEquals(FontOption.POPPINS, defaults.selectedFont)

        val dsFile = File(tempFolder.newFolder("app_typo"), "prefs.preferences_pb")
        val scope1 = CoroutineScope(Dispatchers.IO + SupervisorJob())
        val ds1 = PreferenceDataStoreFactory.create(scope = scope1, produceFile = { dsFile })
        val repo1 = UserPreferencesRepository(ds1)

        // Set independent HUD font first
        repo1.setSelectedFont(FontOption.LORA)
        repo1.setAppFontOption(FontOption.SPACE_GROTESK)
        repo1.setAppBoldTitles(true)

        val afterWrite = repo1.userPreferencesFlow.first()
        assertEquals(FontOption.SPACE_GROTESK, afterWrite.appFontOption)
        assertTrue(afterWrite.appBoldTitles)
        assertEquals(FontOption.LORA, afterWrite.selectedFont)

        scope1.coroutineContext[Job]?.cancelAndJoin()

        // Restart DataStore and verify persistence
        val scope2 = CoroutineScope(Dispatchers.IO + SupervisorJob())
        val ds2 = PreferenceDataStoreFactory.create(scope = scope2, produceFile = { dsFile })
        val repo2 = UserPreferencesRepository(ds2)
        val afterRestart = repo2.userPreferencesFlow.first()
        assertEquals(FontOption.SPACE_GROTESK, afterRestart.appFontOption)
        assertTrue(afterRestart.appBoldTitles)
        assertEquals(FontOption.LORA, afterRestart.selectedFont)

        // Invalid persisted font name falls back safely to INTER
        ds2.edit { prefs -> prefs[stringPreferencesKey("app_font_option")] = "NON_EXISTENT_FONT" }
        assertEquals(FontOption.INTER, repo2.userPreferencesFlow.first().appFontOption)

        // Custom app font ID persists independently of HUD custom font ID
        repo2.setAppCustomFontId("custom_app_123")
        val withCustom = repo2.userPreferencesFlow.first()
        assertEquals("custom_app_123", withCustom.appCustomFontId)
        assertNull(withCustom.selectedCustomFontId)

        // Selecting a built-in app font clears appCustomFontId
        repo2.setAppFontOption(FontOption.ROBOTO_MONO)
        val clearedCustom = repo2.userPreferencesFlow.first()
        assertEquals(FontOption.ROBOTO_MONO, clearedCustom.appFontOption)
        assertNull(clearedCustom.appCustomFontId)

        scope2.coroutineContext[Job]?.cancelAndJoin()
        Unit
    }
}
