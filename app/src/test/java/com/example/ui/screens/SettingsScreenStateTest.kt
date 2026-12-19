package com.example.ui.screens

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.example.data.preferences.HudBackdropStyle
import com.example.data.preferences.UserPreferencesRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SettingsScreenStateTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `new Settings categories default to floating and appearance and expand independently`() {
        var expanded = SettingsCategoryState.newUserDefaults
        assertEquals(setOf("floating", "appearance"), expanded)
        expanded = SettingsCategoryState.toggle(expanded, "providers")
        assertTrue("Multiple categories remain expanded", "appearance" in expanded && "providers" in expanded)
        expanded = SettingsCategoryState.toggle(expanded, "floating")
        assertFalse("Collapsing one category leaves others open", "floating" in expanded)
        assertTrue("All six category keys are unique", SettingsCategoryState.allKeys.distinct().size == 6)
        assertEquals("v2:floating,appearance", SettingsCategoryState.encode(SettingsCategoryState.newUserDefaults))
    }

    @Test
    fun `category expansion state survives tab recreation and rejects unknown category keys`() {
        val selected = setOf("appearance", "providers", "advanced")
        val savedState = SettingsCategoryState.encode(selected)

        // SettingsScreen receives this state from the stable MainActivity owner after tab changes.
        val restoredOnReturn = SettingsCategoryState.decode(savedState)

        assertEquals(setOf("appearance", "providers", "advanced"), restoredOnReturn)
        assertEquals(
            setOf("floating", "appearance", "animation", "lyrics", "providers", "advanced"),
            SettingsCategoryState.decode("floating,appearance,colors,lyrics,providers,advanced,unknown")
        )
        assertEquals(setOf("appearance"), SettingsCategoryState.decode("colors"))
        assertEquals(setOf("animation", "lyrics"), SettingsCategoryState.decode("lyrics"))
        assertEquals(
            setOf("floating", "lyrics"),
            SettingsCategoryState.decode(SettingsCategoryState.encode(setOf("floating", "lyrics")))
        )
        assertTrue(SettingsCategoryState.decode("").isEmpty())
        assertTrue(SettingsCategoryState.decode("v2:").isEmpty())
    }

    @Test
    fun `all categories expand together and collapse without changing defaults`() {
        val allExpandedSet = SettingsCategoryState.toggleAll(SettingsCategoryState.newUserDefaults)
        assertTrue(SettingsCategoryState.isAllExpanded(allExpandedSet))
        val allExpanded = SettingsCategoryState.encode(allExpandedSet)
        assertEquals(SettingsCategoryState.allKeys.toSet(), SettingsCategoryState.decode(allExpanded))
        val collapsed = SettingsCategoryState.toggleAll(SettingsCategoryState.decode(allExpanded))
        assertTrue(collapsed.isEmpty())
        assertFalse(SettingsCategoryState.isAllExpanded(collapsed))
        assertEquals(SettingsCategoryState.newUserDefaults, SettingsCategoryState.decode(SettingsCategoryState.encode(SettingsCategoryState.newUserDefaults)))
    }

    @Test
    fun `settings routes keep layout and backdrop controls out of expandable categories`() {
        fun readSource(fileName: String): String {
            val rootRelative = java.io.File("app/src/main/java/com/example/ui/screens/$fileName")
            val moduleRelative = java.io.File("src/main/java/com/example/ui/screens/$fileName")
            return (if (rootRelative.exists()) rootRelative else moduleRelative).readText()
        }
        val settings = readSource("SettingsScreen.kt")
        val categoryStart = settings.indexOf("Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp))")
        val categoryEnd = settings.indexOf("Spacer(modifier = Modifier.height(if (hasBottomNavPill)", categoryStart)
        assertTrue("Main category container exists", categoryStart >= 0 && categoryEnd > categoryStart)
        val categories = settings.substring(categoryStart, categoryEnd)

        val orderedCategories = listOf(
            "category(\"floating\"",
            "category(\"appearance\"",
            "category(\"animation\"",
            "category(\"lyrics\"",
            "category(\"providers\"",
            "category(\"advanced\""
        )
        val positions = orderedCategories.map(categories::indexOf)
        assertTrue("All six categories remain on the main page", positions.all { it >= 0 })
        assertEquals("The six categories retain the agreed order", positions.sorted(), positions)
        assertFalse("HUD size/alignment are routed to HUD Layout", categories.contains("sectionSizeAlign("))
        assertFalse("HUD position is routed to HUD Layout", categories.contains("sectionPosition("))
        assertFalse("Backdrop controls are routed to Backdrop Adjustments", categories.contains("sectionHudBackdrop()"))
        assertFalse("Duplicate standalone Backup & Restore section is removed", categories.contains("sectionBackupRestore()"))
        assertFalse("Duplicate standalone Feedback Centre section is removed", categories.contains("sectionFeedback()"))
        assertTrue("HUD Colors navigation row exists under Appearance", categories.contains("settings_open_hud_colors"))
        assertTrue("Lyrics Animation is separated from Lyrics & Typography", categories.indexOf("sectionAnimation()") in categories.indexOf("category(\"animation\"") until categories.indexOf("category(\"lyrics\""))
        assertTrue("Theme & Material Style moved into Advanced & Other", categories.indexOf("sectionTheme()") > categories.indexOf("category(\"advanced\""))
        assertTrue(settings.contains("SettingsDestination.HUD_LAYOUT"))
        assertTrue(settings.contains("SettingsDestination.BACKDROP_ADJUSTMENTS"))
        assertTrue(settings.contains("SettingsDestination.HUD_COLORS"))
        assertTrue(settings.contains("BackHandler(enabled = settingsDestination != null)"))
        assertFalse("Custom appearance label beneath presets is removed", settings.contains("hud_visual_preset_status"))

        // Text Contrast Shadow moved into Floating group
        val shadowPos = settings.indexOf("text = \"Text Contrast Shadow\"")
        val colorsGroupStart = settings.indexOf("if (group == OverlaySettingsGroup.COLORS)")
        assertTrue("Text Contrast Shadow sits before COLORS group", shadowPos in 0 until colorsGroupStart)

        val preview = readSource("SettingsExperienceComponents.kt")
        assertTrue(preview.contains("Stay for the song"))
        assertTrue(preview.contains("Until the morning"))
        assertTrue(preview.contains("When the lights come on"))
        assertTrue(preview.contains("Sample preview · Live blur may differ"))
        assertTrue("Preview caption must stay compact with ellipsis", preview.contains("maxLines = 1") && preview.contains("overflow = TextOverflow.Ellipsis"))
        assertTrue("Preview refraction must share HudVisualSpecs curve", preview.contains("HudVisualSpecs.computeRefractionProfile"))
        assertTrue("Preview keeps its testTag and position callback", preview.contains("testTag(\"settings_hud_preview\")") && preview.contains("onGloballyPositioned"))
        assertTrue("Preview draws no fill when backdrop is disabled", preview.contains("!backdropEnabled -> Modifier"))
        assertFalse("Preview must not draw a fake grey fill when backdrop is off", preview.contains("surface.copy(alpha = 0.18f)"))
        assertFalse("Destination scaffold must not mask Haze with opaque background", preview.contains(".background(MaterialTheme.colorScheme.background)"))
        assertFalse("The sample preview must not depend on playback or the live overlay", preview.contains("currentLyrics") || preview.contains("OverlayService") || preview.contains("WindowManager"))

        val about = readSource("AboutDeveloperSection.kt")
        assertTrue(about.contains("developer_github_profile_link"))
        assertTrue(about.contains("developer_source_code_link"))
        assertTrue(about.contains("developer_feedback_centre_link"))
        assertTrue("Backup & Restore sits inside About immediately after Links", about.indexOf("BackupRestoreSettingsContent(") > about.indexOf("developer_feedback_centre_link"))
    }

    @Test
    fun `backdrop UI mode maps four modes and preserves legacy Grey to White`() {
        assertEquals(BackdropUiMode.NONE, BackdropUiMode.fromPreferences(enabled = false, style = HudBackdropStyle.FROSTED))
        assertEquals(BackdropUiMode.FROSTED, BackdropUiMode.fromPreferences(enabled = true, style = HudBackdropStyle.FROSTED))
        assertEquals(BackdropUiMode.BLACK, BackdropUiMode.fromPreferences(enabled = true, style = HudBackdropStyle.BLACK))
        assertEquals(BackdropUiMode.WHITE, BackdropUiMode.fromPreferences(enabled = true, style = HudBackdropStyle.WHITE))
        assertEquals(BackdropUiMode.WHITE, BackdropUiMode.fromPreferences(enabled = true, style = HudBackdropStyle.GREY))
    }

    @Test
    fun `typewriterSlice reveals text progressively and handles bounds safely`() {
        assertEquals("", typewriterSlice("", 0.5f))
        assertEquals("", typewriterSlice("Hello", 0f))
        assertEquals("Hel", typewriterSlice("Hello", 0.5f))
        assertEquals("Hello", typewriterSlice("Hello", 1f))
        assertEquals("Hello", typewriterSlice("Hello", 2f))
    }

    @Test
    fun `dedicated hud backdrop controls preserve existing DataStore preference keys and values`() = runBlocking {
        val storeFile = tempFolder.newFile("settings_batch1_backdrop.preferences_pb")
        val dataStore = PreferenceDataStoreFactory.create(
            scope = CoroutineScope(Dispatchers.IO + SupervisorJob()),
            produceFile = { storeFile }
        )
        val repo = UserPreferencesRepository(dataStore)

        repo.setHudBackdropEnabled(true)
        repo.setHudBackdropStyle(HudBackdropStyle.GREY)
        repo.setHudBackdropOpacity(0.50f)
        repo.setHudBackdropCornerRadiusDp(24)
        repo.setHudBackdropHorizontalPaddingDp(20)
        repo.setHudBackdropVerticalPaddingDp(14)

        val prefs = repo.userPreferencesFlow.first()
        assertTrue(prefs.hudBackdropEnabled)
        assertEquals(HudBackdropStyle.WHITE, prefs.hudBackdropStyle)
        assertEquals(0.50f, prefs.hudBackdropOpacity, 0.001f)
        assertEquals(24, prefs.hudBackdropCornerRadiusDp)
        assertEquals(20, prefs.hudBackdropHorizontalPaddingDp)
        assertEquals(14, prefs.hudBackdropVerticalPaddingDp)

        val raw = dataStore.data.first()
        assertEquals(true, raw[booleanPreferencesKey("hud_backdrop_enabled")])
        assertEquals("GREY", raw[stringPreferencesKey("hud_backdrop_style")])
        assertEquals(0.50f, raw[floatPreferencesKey("hud_backdrop_opacity")] ?: 0f, 0.001f)
        assertEquals(24, raw[intPreferencesKey("hud_backdrop_corner_radius_dp")])
        assertEquals(20, raw[intPreferencesKey("hud_backdrop_horizontal_padding_dp")])
        assertEquals(14, raw[intPreferencesKey("hud_backdrop_vertical_padding_dp")])
    }

    @Test
    fun `clear history requires confirmation, supports cancel, shows success or failure, and guards duplicate runs`() = runBlocking {
        var state = ClearHistoryUiState()
        var clearCalls = 0

        // 1. Tapping Clear History opens confirmation dialog without deleting
        state = ClearHistoryStateController.requestClear(state)
        assertTrue(state.showConfirmationDialog)
        assertEquals(0, clearCalls)

        // 2. Canceling dismisses dialog without deleting or showing success feedback
        state = ClearHistoryStateController.dismissDialog(state)
        assertFalse(state.showConfirmationDialog)
        assertEquals(0, clearCalls)
        assertEquals(null, state.statusMessage)

        // 3. Confirming executes deletion once and shows success feedback only after completion
        state = ClearHistoryStateController.requestClear(state)
        ClearHistoryStateController.confirmClear(
            state = state,
            onStateChange = { state = it },
            performClear = {
                // While in-flight, duplicate requestClear/confirmClear calls are ignored
                assertTrue(state.isClearing)
                assertEquals(null, state.statusMessage)
                val duplicateRequest = ClearHistoryStateController.requestClear(state)
                assertFalse(duplicateRequest.showConfirmationDialog)
                ClearHistoryStateController.confirmClear(
                    state = state,
                    onStateChange = { state = it },
                    performClear = { clearCalls++ }
                )
                clearCalls++
            }
        )
        assertEquals(1, clearCalls)
        assertFalse(state.isClearing)
        assertFalse(state.showConfirmationDialog)
        assertFalse(state.isError)
        assertEquals(ClearHistoryStateController.SUCCESS_MESSAGE, state.statusMessage)

        // 4. Failure shows error feedback and resets isClearing
        state = ClearHistoryStateController.requestClear(state)
        ClearHistoryStateController.confirmClear(
            state = state,
            onStateChange = { state = it },
            performClear = { throw RuntimeException("DB error") }
        )
        assertFalse(state.isClearing)
        assertTrue(state.isError)
        assertEquals(ClearHistoryStateController.FAILURE_MESSAGE, state.statusMessage)
    }

    @Test
    fun `karaokeGlowSpeed updates synchronize legacy karaokeSpeed and clamp bounds`() = runBlocking {
        val storeFile = tempFolder.newFile("settings_karaoke_sync.preferences_pb")
        val dataStore = PreferenceDataStoreFactory.create(
            scope = CoroutineScope(Dispatchers.IO + SupervisorJob()),
            produceFile = { storeFile }
        )
        val repo = UserPreferencesRepository(dataStore)

        repo.setKaraokeGlowSpeed(0.2f)
        repo.userPreferencesFlow.first().let { prefs ->
            assertEquals(0.5f, prefs.karaokeGlowSpeed, 0.001f)
            assertEquals(0.5f, prefs.karaokeSpeed, 0.001f)
        }

        repo.setKaraokeGlowSpeed(0.7f)
        repo.userPreferencesFlow.first().let { prefs ->
            assertEquals(0.7f, prefs.karaokeGlowSpeed, 0.001f)
            assertEquals(0.7f, prefs.karaokeSpeed, 0.001f)
        }

        repo.setKaraokeSpeed(1.25f)
        repo.userPreferencesFlow.first().let { prefs ->
            assertEquals(1.25f, prefs.karaokeGlowSpeed, 0.001f)
            assertEquals(1.25f, prefs.karaokeSpeed, 0.001f)
        }

        repo.setKaraokeGlowSpeed(2.5f)
        repo.userPreferencesFlow.first().let { prefs ->
            assertEquals(1.5f, prefs.karaokeGlowSpeed, 0.001f)
            assertEquals(1.5f, prefs.karaokeSpeed, 0.001f)
        }
    }

    @Test
    fun `settings screen reads livePreferences consistently and overlay service applies canonical karaokeGlowSpeed`() {
        fun resolveMainSource(relativePath: String): java.io.File {
            val moduleRelative = java.io.File("src/main/java/$relativePath")
            val rootRelative = java.io.File("app/src/main/java/$relativePath")
            return if (moduleRelative.exists()) moduleRelative else rootRelative
        }

        val settingsFile = resolveMainSource("com/example/ui/screens/SettingsScreen.kt")
        assertTrue("SettingsScreen.kt must exist at ${settingsFile.absolutePath}", settingsFile.exists())
        val settingsContent = settingsFile.readText()
        val liveMarker = ".collectAsStateWithLifecycle(initialValue = userPreferences)"
        val markerIndex = settingsContent.indexOf(liveMarker)
        assertTrue("SettingsScreen must collect livePreferences from flow", markerIndex >= 0)

        val settingsBodyAfterLive = settingsContent.substring(markerIndex + liveMarker.length)
        assertFalse(
            "SettingsScreen sections must read livePreferences consistently instead of raw userPreferences",
            Regex("""\buserPreferences\.""").containsMatchIn(settingsBodyAfterLive)
        )
        assertTrue(
            "SettingsScreen preview must read livePreferences.karaokeGlowSpeed",
            settingsBodyAfterLive.contains("karaokeSpeed = livePreferences.karaokeGlowSpeed")
        )

        val overlayFile = resolveMainSource("com/example/service/OverlayService.kt")
        assertTrue("OverlayService.kt must exist at ${overlayFile.absolutePath}", overlayFile.exists())
        val overlayContent = overlayFile.readText()
        assertTrue(
            "OverlayService must apply view.karaokeGlowSpeed",
            overlayContent.contains("view.karaokeGlowSpeed = prefs.karaokeGlowSpeed")
        )
        assertFalse(
            "OverlayService must not duplicate assignment via deprecated view.karaokeSpeed alias",
            overlayContent.contains("view.karaokeSpeed =")
        )
    }
}
