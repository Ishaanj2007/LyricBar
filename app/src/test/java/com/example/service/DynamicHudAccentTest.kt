package com.example.service

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.booleanPreferencesKey
import com.example.data.backup.BackupHudConfigData
import com.example.data.preferences.UserPreferences
import com.example.data.preferences.UserPreferencesRepository
import com.example.ui.components.HudColorSystem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import kotlin.math.abs

class DynamicHudAccentTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Before
    fun setUp() {
        ArtworkAccentExtractor.clearCache()
    }

    @After
    fun tearDown() {
        ArtworkAccentExtractor.clearCache()
    }

    @Test
    fun `dynamic accent preference defaults to false`() {
        val prefs = UserPreferences()
        assertFalse("Dynamic HUD accent colour must be OFF by default", prefs.hudDynamicAccentEnabled)

        val backupData = BackupHudConfigData()
        assertFalse("Backup data default for dynamic accent must be false for backwards compatibility", backupData.hudDynamicAccentEnabled)
    }

    @Test
    fun `setting persistence in UserPreferencesRepository works correctly`() = runBlocking {
        val storeFile = tempFolder.newFile("test_dynamic_accent.preferences_pb")
        val dataStore = PreferenceDataStoreFactory.create(
            scope = CoroutineScope(Dispatchers.IO + SupervisorJob()),
            produceFile = { storeFile }
        )
        val repository = UserPreferencesRepository(dataStore)

        val initialPrefs = repository.userPreferencesFlow.first()
        assertFalse(initialPrefs.hudDynamicAccentEnabled)

        repository.setHudDynamicAccentEnabled(true)
        val enabledPrefs = repository.userPreferencesFlow.first()
        assertTrue(enabledPrefs.hudDynamicAccentEnabled)

        val rawData = dataStore.data.first()
        assertEquals(true, rawData[booleanPreferencesKey("hud_dynamic_accent_enabled")])

        repository.setHudDynamicAccentEnabled(false)
        val disabledPrefs = repository.userPreferencesFlow.first()
        assertFalse(disabledPrefs.hudDynamicAccentEnabled)
    }

    @Test
    fun `extraction falls back cleanly to null when artwork or track key is missing`() = runBlocking {
        val resultEmptyKey = ArtworkAccentExtractor.extractAccentColor("", null)
        assertNull("Missing track key must return null", resultEmptyKey)

        val resultNullBitmap = ArtworkAccentExtractor.extractAccentColor("artist - title", null)
        assertNull("Missing artwork bitmap must return null fallback", resultNullBitmap)

        val resultNullAccent = ArtworkAccentExtractor.extractAccent("artist - title", null)
        assertNull("Missing artwork bitmap must return null DynamicAccentResult", resultNullAccent)
    }

    @Test
    fun `cache reuses extracted colours for repeated tracks without bitmap re-extraction`() = runBlocking {
        val trackKey = "daft punk - get lucky"
        val expectedColor = 0xFFFF4081.toInt()

        ArtworkAccentExtractor.putCachedAccent(trackKey, expectedColor)

        val cached = ArtworkAccentExtractor.getCachedAccent(trackKey)
        assertNotNull(cached)
        assertEquals(expectedColor, cached)

        val cachedResult = ArtworkAccentExtractor.getCachedAccentResult(trackKey)
        assertNotNull(cachedResult)
        assertEquals(expectedColor, cachedResult!!.sourceAccentColor)
        assertTrue(
            "Glow colour luminance must meet minimum glow luminance",
            ArtworkAccentExtractor.calculateLuminance(cachedResult.glowColor) >= ArtworkAccentExtractor.MIN_GLOW_LUMINANCE
        )

        val extractedWithoutBitmap = ArtworkAccentExtractor.extractAccentColor(trackKey, null)
        assertEquals(expectedColor, extractedWithoutBitmap)
    }

    @Test
    fun `cache LRU eviction respects bounded capacity`() {
        for (i in 1..40) {
            ArtworkAccentExtractor.putCachedAccent("track_$i", 0xFF000000.toInt() or i)
        }

        assertNull("Oldest entries must be evicted by LRU capacity bound", ArtworkAccentExtractor.getCachedAccent("track_1"))
        assertNull(ArtworkAccentExtractor.getCachedAccent("track_5"))
        assertNotNull(ArtworkAccentExtractor.getCachedAccent("track_35"))
        assertNotNull(ArtworkAccentExtractor.getCachedAccent("track_40"))
    }

    @Test
    fun `stale extraction prevention correctly ignores late results for skipped tracks`() {
        var currentTrackKey = "track_initial"
        var appliedColor: Int? = null

        val targetTrackKeyA = "track_A"
        val extractedColorA = 0xFFFF5722.toInt()

        currentTrackKey = "track_B"

        val isStale = (targetTrackKeyA != currentTrackKey)
        assertTrue("Callback with mismatched trackKey must be recognized as stale", isStale)

        if (!isStale) {
            appliedColor = extractedColorA
        }

        assertNull("Stale result from previous track must never be applied to HUD", appliedColor)

        val targetTrackKeyB = "track_B"
        val extractedColorB = 0xFF4CAF50.toInt()
        val isStaleB = (targetTrackKeyB != currentTrackKey)
        assertFalse(isStaleB)
        if (!isStaleB) {
            appliedColor = extractedColorB
        }
        assertEquals(extractedColorB, appliedColor)
    }

    @Test
    fun `immediate restoration of manual accent colour when toggled OFF`() {
        val manualActiveColor = 0xFFE91E63.toInt()
        val dynamicResult = ArtworkAccentExtractor.buildAccentResult(0xFF00BCD4.toInt())

        val effectiveWhenEnabled = resolveEffectiveState(
            dynamicEnabled = true,
            dynamicResult = dynamicResult,
            manualColor = manualActiveColor
        )
        assertEquals(dynamicResult.activeTextColor, effectiveWhenEnabled.first)
        assertEquals(dynamicResult.glowColor, effectiveWhenEnabled.second)

        val effectiveWhenDisabled = resolveEffectiveState(
            dynamicEnabled = false,
            dynamicResult = dynamicResult,
            manualColor = manualActiveColor
        )
        assertEquals(manualActiveColor, effectiveWhenDisabled.first)
        assertNull("Manual mode must clear dynamicGlowColor override", effectiveWhenDisabled.second)

        val effectiveFallback = resolveEffectiveState(
            dynamicEnabled = true,
            dynamicResult = null,
            manualColor = manualActiveColor
        )
        assertEquals(manualActiveColor, effectiveFallback.first)
        assertNull("Null extraction fallback must clear dynamicGlowColor override", effectiveFallback.second)
    }

    @Test
    fun `colour suitability filter rejects black, all grey levels, and pure white`() {
        val rejectedNeutrals = listOf(
            0xFF000000.toInt() to "#000000",
            0xFF101010.toInt() to "#101010",
            0xFF404040.toInt() to "#404040",
            0xFF808080.toInt() to "#808080",
            0xFFBFBFBF.toInt() to "#BFBFBF",
            0xFFDDDDDD.toInt() to "#DDDDDD",
            0xFFFFFFFF.toInt() to "#FFFFFF"
        )
        for ((argb, label) in rejectedNeutrals) {
            assertFalse("$label must be rejected as neutral/unusable", ArtworkAccentExtractor.isSuitableForHudAccent(argb))
        }
    }

    @Test
    fun `colour suitability filter accepts dark chromatic and vibrant colours across hues`() {
        val acceptedColours = listOf(
            0xFF142459.toInt() to "Dark Navy",
            0xFF4A148C.toInt() to "Dark Purple",
            0xFF6B1028.toInt() to "Dark Burgundy",
            0xFF1B5E20.toInt() to "Dark Forest Green",
            0xFFE91E63.toInt() to "Vibrant Pink",
            0xFF00E5FF.toInt() to "Vibrant Cyan",
            0xFF2979FF.toInt() to "Vibrant Blue",
            0xFFFF9800.toInt() to "Vibrant Amber",
            0xFFFFF59D.toInt() to "Pale Yellow"
        )
        for ((argb, label) in acceptedColours) {
            assertTrue("$label must be accepted as a valid chromatic candidate", ArtworkAccentExtractor.isSuitableForHudAccent(argb))
        }
    }

    @Test
    fun `dark chromatic colours produce hue-preserving luminous glow and legible active text`() {
        val darkChromatics = listOf(
            0xFF142459.toInt() to "Dark Navy",
            0xFF4A148C.toInt() to "Dark Purple",
            0xFF6B1028.toInt() to "Dark Burgundy",
            0xFF1B5E20.toInt() to "Dark Forest Green"
        )

        for ((sourceColor, label) in darkChromatics) {
            val result = ArtworkAccentExtractor.buildAccentResult(sourceColor)
            assertEquals("$label sourceAccentColor must preserve original RGB", sourceColor, result.sourceAccentColor)
            assertNotEquals("$label glowColor must be brightened beyond dark source RGB", sourceColor, result.glowColor)

            val glowLum = ArtworkAccentExtractor.calculateLuminance(result.glowColor)
            assertTrue(
                "$label glowColor luminance ($glowLum) must meet >= ${ArtworkAccentExtractor.MIN_GLOW_LUMINANCE}",
                glowLum >= ArtworkAccentExtractor.MIN_GLOW_LUMINANCE
            )
            assertFalse(
                "$label glowColor must not be flagged as dark by HudColorSystem",
                HudColorSystem.isDarkColor(result.glowColor)
            )

            val srcHue = ArtworkAccentExtractor.srgbToOklch(sourceColor)[2]
            val glowHue = ArtworkAccentExtractor.srgbToOklch(result.glowColor)[2]
            val hueDiff = minOf(abs(srcHue - glowHue), 360f - abs(srcHue - glowHue))
            assertTrue("$label hue drift ($hueDiff deg) must remain tightly bounded", hueDiff <= 18f)

            val textContrast = HudColorSystem.contrastRatio(result.activeTextColor, HudColorSystem.BLACK_BACKDROP_COLOR)
            assertTrue(
                "$label activeTextColor contrast ($textContrast) must be readable on dark backdrop",
                textContrast >= ArtworkAccentExtractor.MIN_ACTIVE_TEXT_CONTRAST - 0.1
            )
        }
    }

    @Test
    fun `already legible vibrant colours preserve sourceAccentColor as activeTextColor`() {
        val legibleVibrant = listOf(
            0xFF00E5FF.toInt() to "Vibrant Cyan",
            0xFFFF9800.toInt() to "Vibrant Amber",
            0xFFFFF59D.toInt() to "Pale Yellow"
        )

        for ((color, label) in legibleVibrant) {
            val result = ArtworkAccentExtractor.buildAccentResult(color)
            assertEquals("$label should keep sourceAccentColor verbatim for active text", color, result.activeTextColor)
            assertTrue(
                "$label glowColor must remain luminous",
                ArtworkAccentExtractor.calculateLuminance(result.glowColor) >= ArtworkAccentExtractor.MIN_GLOW_LUMINANCE
            )
        }
    }

    @Test
    fun `palette selection rejects high-population greys and returns null for neutral-only artwork`() {
        val bwSwatches = listOf(
            AccentSwatchCandidate(0xFF000000.toInt(), 5000),
            AccentSwatchCandidate(0xFF404040.toInt(), 4000),
            AccentSwatchCandidate(0xFF808080.toInt(), 3000),
            AccentSwatchCandidate(0xFFBFBFBF.toInt(), 2000),
            AccentSwatchCandidate(0xFFFFFFFF.toInt(), 1000)
        )
        val bwSelected = ArtworkAccentExtractor.pickSuitableAccentFromCandidates(
            dominant = bwSwatches[1],
            muted = bwSwatches[2],
            lightMuted = bwSwatches[3],
            allSwatches = bwSwatches
        )
        assertNull("Black-and-white / neutral artwork must return null fallback", bwSelected)

        val emptySelected = ArtworkAccentExtractor.pickSuitableAccentFromCandidates(allSwatches = emptyList())
        assertNull("Empty palette must return null fallback", emptySelected)
    }

    @Test
    fun `palette selection prioritizes dark chromatic swatch over dominant grey`() {
        val greyDominant = AccentSwatchCandidate(0xFF404040.toInt(), 9000)
        val greyMuted = AccentSwatchCandidate(0xFF808080.toInt(), 5000)
        val darkPurple = AccentSwatchCandidate(0xFF4A148C.toInt(), 450)

        val selectedSource = ArtworkAccentExtractor.pickSuitableAccentFromCandidates(
            darkVibrant = darkPurple,
            muted = greyMuted,
            dominant = greyDominant,
            allSwatches = listOf(greyDominant, greyMuted, darkPurple)
        )
        assertNotNull("Chromatic dark purple must be extracted despite high-population greys", selectedSource)
        val result = ArtworkAccentExtractor.buildAccentResult(selectedSource!!)
        assertEquals(0xFF4A148C.toInt(), result.sourceAccentColor)
        assertTrue(ArtworkAccentExtractor.calculateLuminance(result.glowColor) >= ArtworkAccentExtractor.MIN_GLOW_LUMINANCE)
    }

    @Test
    fun `same colour input produces deterministic accent and glow output`() {
        val input = 0xFF6B1028.toInt()
        val first = ArtworkAccentExtractor.buildAccentResult(input)
        val second = ArtworkAccentExtractor.buildAccentResult(input)
        assertEquals(first, second)
    }

    @Test
    fun `washed-out pastel, dull slate, and near-white low-chroma colours are rejected`() {
        val washedOutOrDull = listOf(
            0xFF788A96.toInt() to "Dull Slate Blue",
            0xFF94A8B8.toInt() to "Washed-out Steel Blue",
            0xFFB89098.toInt() to "Faded Dusty Pink",
            0xFFD4B8BD.toInt() to "Pale Dusty Rose",
            0xFFC5CAE9.toInt() to "Washed-out Lavender Grey",
            0xFFCFD8DC.toInt() to "Blue Grey Mist",
            0xFFFFFDE7.toInt() to "Near-white Cream",
            0xFFF3E5F5.toInt() to "Near-white Lavender",
            0xFFE8F5E9.toInt() to "Near-white Mint"
        )
        for ((argb, label) in washedOutOrDull) {
            assertFalse("$label must be rejected as washed-out/low-chroma", ArtworkAccentExtractor.isSuitableForHudAccent(argb))
        }
    }

    @Test
    fun `bright chromatic colours across red, green, yellow, blue, cyan, pink remain usable`() {
        val brightChromatics = listOf(
            0xFFF44336.toInt() to "Vibrant Red",
            0xFF4CAF50.toInt() to "Vibrant Green",
            0xFFFFE066.toInt() to "Bright Yellow",
            0xFF2979FF.toInt() to "Vibrant Blue",
            0xFF00E5FF.toInt() to "Vibrant Cyan",
            0xFFE91E63.toInt() to "Vibrant Pink"
        )
        for ((argb, label) in brightChromatics) {
            assertTrue("$label must remain accepted", ArtworkAccentExtractor.isSuitableForHudAccent(argb))
            val result = ArtworkAccentExtractor.buildAccentResult(argb)
            assertTrue(
                "$label glow must be luminous",
                ArtworkAccentExtractor.calculateLuminance(result.glowColor) >= ArtworkAccentExtractor.MIN_GLOW_LUMINANCE
            )
            assertTrue(
                "$label active text must be readable",
                HudColorSystem.contrastRatio(result.activeTextColor, HudColorSystem.BLACK_BACKDROP_COLOR) >= ArtworkAccentExtractor.MIN_ACTIVE_TEXT_CONTRAST - 0.1
            )
        }
    }

    @Test
    fun `palette selection strongly prefers vibrant candidates over muted and dominant swatches`() {
        val dullMuted = AccentSwatchCandidate(0xFF8C7A7E.toInt(), 8000)
        val dullDominant = AccentSwatchCandidate(0xFF708090.toInt(), 9500)
        val vibrantCoral = AccentSwatchCandidate(0xFFFF5252.toInt(), 600)
        val vibrantCyan = AccentSwatchCandidate(0xFF00E5FF.toInt(), 450)

        val selected = ArtworkAccentExtractor.pickSuitableAccentFromCandidates(
            vibrant = vibrantCoral,
            lightVibrant = vibrantCyan,
            muted = dullMuted,
            dominant = dullDominant,
            allSwatches = listOf(dullDominant, dullMuted, vibrantCoral, vibrantCyan)
        )
        assertNotNull(selected)
        assertTrue(
            "Vibrant candidate must win over muted/dominant swatches",
            selected == 0xFFFF5252.toInt() || selected == 0xFF00E5FF.toInt()
        )
    }

    @Test
    fun `dynamic accent info dialog message explains artwork extraction and default fallback`() {
        assertTrue(com.example.ui.screens.DYNAMIC_ACCENT_INFO_MESSAGE.contains("album artwork", ignoreCase = true))
        assertTrue(com.example.ui.screens.DYNAMIC_ACCENT_INFO_MESSAGE.contains("default color", ignoreCase = true))
        assertTrue(com.example.ui.screens.DYNAMIC_ACCENT_INFO_MESSAGE.contains("Enhanced Glow", ignoreCase = true))
    }

    @Test
    fun `enabling dynamic accent disables enhanced glow and blocks re-enabling until dynamic is off`() = runBlocking {
        val storeFile = tempFolder.newFile("test_dynamic_glow_disable.preferences_pb")
        val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        try {
            val dataStore = PreferenceDataStoreFactory.create(scope = scope) { storeFile }
            val repository = UserPreferencesRepository(dataStore)

            repository.setKaraokeEnhancedGlow(true)
            assertTrue(repository.userPreferencesFlow.first().karaokeEnhancedGlow)

            repository.setHudDynamicAccentEnabled(true)
            val dynamicPrefs = repository.userPreferencesFlow.first()
            assertTrue(dynamicPrefs.hudDynamicAccentEnabled)
            assertFalse("Enhanced Glow must turn off when Dynamic Accent is enabled", dynamicPrefs.karaokeEnhancedGlow)

            repository.setKaraokeEnhancedGlow(true)
            assertFalse("Enhanced Glow must remain off while Dynamic Accent is enabled", repository.userPreferencesFlow.first().karaokeEnhancedGlow)

            repository.setHudDynamicAccentEnabled(false)
            repository.setKaraokeEnhancedGlow(true)
            assertTrue(repository.userPreferencesFlow.first().karaokeEnhancedGlow)
        } finally {
            scope.cancel()
            scope.coroutineContext[kotlinx.coroutines.Job]?.join()
        }
    }

    private fun resolveEffectiveState(
        dynamicEnabled: Boolean,
        dynamicResult: DynamicAccentResult?,
        manualColor: Int
    ): Pair<Int, Int?> {
        return if (dynamicEnabled && dynamicResult != null) {
            dynamicResult.activeTextColor to dynamicResult.glowColor
        } else {
            manualColor to null
        }
    }

    @Test
    fun `grey backdrop active text resolution achieves 4_5 contrast while black backdrop stays unchanged`() {
        val lightCandidates = listOf(
            0xFF00E5FF.toInt(),
            0xFFFFE066.toInt(),
            0xFFFF5252.toInt(),
            0xFFB2CBB8.toInt()
        )
        for (source in lightCandidates) {
            val greyResolved = ArtworkAccentExtractor.resolveActiveTextColorForBackdrop(
                sourceColor = source,
                backdropEnabled = true,
                backdropStyle = com.example.data.preferences.HudBackdropStyle.GREY
            )
            val greyContrast = HudColorSystem.contrastRatio(greyResolved, HudColorSystem.GREY_BACKDROP_COLOR)
            assertTrue(
                "Grey backdrop text must achieve >= 4.5:1 contrast (was $greyContrast)",
                greyContrast >= ArtworkAccentExtractor.MIN_ACTIVE_TEXT_CONTRAST - 0.05
            )

            val blackResolved = ArtworkAccentExtractor.resolveActiveTextColorForBackdrop(
                sourceColor = source,
                backdropEnabled = true,
                backdropStyle = com.example.data.preferences.HudBackdropStyle.BLACK
            )
            assertEquals(
                "Black backdrop resolution must match resolveActiveTextColor",
                ArtworkAccentExtractor.resolveActiveTextColor(source),
                blackResolved
            )

            val disabledResolved = ArtworkAccentExtractor.resolveActiveTextColorForBackdrop(
                sourceColor = source,
                backdropEnabled = false,
                backdropStyle = com.example.data.preferences.HudBackdropStyle.GREY
            )
            assertEquals(
                "Disabled backdrop must use dark-backdrop resolution",
                ArtworkAccentExtractor.resolveActiveTextColor(source),
                disabledResolved
            )
        }
    }

    @Test
    fun `pure yellow is accepted while near-white yellow and white remain rejected`() {
        assertTrue(
            "Pure saturated yellow (#FFFF00) must be accepted",
            ArtworkAccentExtractor.isSuitableForHudAccent(0xFFFFFF00.toInt())
        )
        assertFalse(
            "Near-white yellow (#FFFFEE) must be rejected",
            ArtworkAccentExtractor.isSuitableForHudAccent(0xFFFFFFEE.toInt())
        )
        assertFalse(
            "Pure white (#FFFFFF) must be rejected",
            ArtworkAccentExtractor.isSuitableForHudAccent(0xFFFFFFFF.toInt())
        )
    }

    @Test
    fun `remote artwork cache key format matches rememberArtworkBitmap full_512 key`() {
        val key = com.example.ui.components.buildArtworkCacheKey(
            trackKey = "Artist - Song",
            uriStr = "https://cdn.example.com/cover.jpg",
            variant = "full_512"
        )
        assertEquals("artist - song::https://cdn.example.com/cover.jpg::full_512", key)
    }

    @Test
    fun `null bitmap is not permanently cached as NoUsableAccent while explicit NoUsableAccent is cached per signature`() = kotlinx.coroutines.runBlocking {
        ArtworkAccentExtractor.clearCache()
        val sig = "artist - song|uri=none|emb=0"

        // Null bitmap (unavailable/transient load failure) must NOT mark signature as NoUsableAccent
        val missingResult = ArtworkAccentExtractor.extractAccent(sig, null)
        assertNull(missingResult)
        assertFalse(ArtworkAccentExtractor.hasKnownNoUsableAccent(sig))

        // Successful accent caching still works and does not trigger NoUsableAccent
        ArtworkAccentExtractor.putCachedAccent("artist - song|uri=ok|emb=1", 0xFF00FF88.toInt())
        assertNotNull(ArtworkAccentExtractor.getCachedAccentResult("artist - song|uri=ok|emb=1"))
        assertFalse(ArtworkAccentExtractor.hasKnownNoUsableAccent("artist - song|uri=ok|emb=1"))
    }

    @Test
    fun `service resolution applies backdrop-aware colour for dynamic accent on Black and Grey backdrops`() {
        val brightSource = 0xFF00E5FF.toInt()
        val dynamicResult = ArtworkAccentExtractor.buildAccentResult(brightSource)

        val blackPrefs = UserPreferences(
            hudDynamicAccentEnabled = true,
            hudBackdropEnabled = true,
            hudBackdropStyle = com.example.data.preferences.HudBackdropStyle.BLACK
        )
        val blackResolved = OverlayService.resolveHudAccentColors(blackPrefs, dynamicResult)
        assertEquals(
            ArtworkAccentExtractor.resolveActiveTextColorForBackdrop(
                sourceColor = brightSource,
                backdropEnabled = true,
                backdropStyle = com.example.data.preferences.HudBackdropStyle.BLACK
            ),
            blackResolved.activeLyricColor
        )
        assertEquals(dynamicResult.glowColor, blackResolved.dynamicGlowColor)
        assertTrue(
            HudColorSystem.contrastRatio(blackResolved.activeLyricColor, HudColorSystem.BLACK_BACKDROP_COLOR) >=
                ArtworkAccentExtractor.MIN_ACTIVE_TEXT_CONTRAST - 0.05
        )

        val greyPrefs = blackPrefs.copy(
            hudBackdropStyle = com.example.data.preferences.HudBackdropStyle.GREY
        )
        val greyResolved = OverlayService.resolveHudAccentColors(greyPrefs, dynamicResult)
        assertEquals(
            ArtworkAccentExtractor.resolveActiveTextColorForBackdrop(
                sourceColor = brightSource,
                backdropEnabled = true,
                backdropStyle = com.example.data.preferences.HudBackdropStyle.GREY,
                backdropOpacity = greyPrefs.hudBackdropOpacity
            ),
            greyResolved.activeLyricColor
        )
        assertNotEquals(
            "Grey backdrop must not receive the stale Black-backdrop activeTextColor",
            dynamicResult.activeTextColor,
            greyResolved.activeLyricColor
        )
        assertEquals(dynamicResult.glowColor, greyResolved.dynamicGlowColor)
        assertTrue(
            HudColorSystem.contrastRatio(greyResolved.activeLyricColor, HudColorSystem.GREY_BACKDROP_COLOR) >=
                ArtworkAccentExtractor.MIN_ACTIVE_TEXT_CONTRAST - 0.05
        )
    }

    @Test
    fun `switching Black to Grey and Grey to Black updates dynamic active text colour without stale overwrite`() {
        val brightSource = 0xFFFFE066.toInt()
        val dynamicResult = ArtworkAccentExtractor.buildAccentResult(brightSource)
        val step1Black = UserPreferences(
            hudDynamicAccentEnabled = true,
            hudBackdropEnabled = true,
            hudBackdropStyle = com.example.data.preferences.HudBackdropStyle.BLACK
        )
        val expectedBlackColor = ArtworkAccentExtractor.resolveActiveTextColorForBackdrop(
            sourceColor = brightSource,
            backdropEnabled = true,
            backdropStyle = com.example.data.preferences.HudBackdropStyle.BLACK,
            backdropOpacity = step1Black.hudBackdropOpacity
        )
        val expectedGreyColor = ArtworkAccentExtractor.resolveActiveTextColorForBackdrop(
            sourceColor = brightSource,
            backdropEnabled = true,
            backdropStyle = com.example.data.preferences.HudBackdropStyle.GREY,
            backdropOpacity = step1Black.hudBackdropOpacity
        )
        assertNotEquals(expectedBlackColor, expectedGreyColor)

        assertEquals(expectedBlackColor, OverlayService.resolveHudAccentColors(step1Black, dynamicResult).activeLyricColor)

        val step2Grey = step1Black.copy(hudBackdropStyle = com.example.data.preferences.HudBackdropStyle.GREY)
        val greyState = OverlayService.resolveHudAccentColors(step2Grey, dynamicResult)
        assertEquals(expectedGreyColor, greyState.activeLyricColor)
        assertTrue(
            HudColorSystem.contrastRatio(greyState.activeLyricColor, HudColorSystem.GREY_BACKDROP_COLOR) >=
                ArtworkAccentExtractor.MIN_ACTIVE_TEXT_CONTRAST - 0.05
        )

        val step3BackToBlack = step2Grey.copy(hudBackdropStyle = com.example.data.preferences.HudBackdropStyle.BLACK)
        val blackState = OverlayService.resolveHudAccentColors(step3BackToBlack, dynamicResult)
        assertEquals(expectedBlackColor, blackState.activeLyricColor)
        assertTrue(
            HudColorSystem.contrastRatio(blackState.activeLyricColor, HudColorSystem.BLACK_BACKDROP_COLOR) >=
                ArtworkAccentExtractor.MIN_ACTIVE_TEXT_CONTRAST - 0.05
        )
    }

    @Test
    fun `changing unrelated HUD preferences while Grey backdrop is active preserves Grey-backdrop accent contrast`() {
        val brightSource = 0xFF00E5FF.toInt()
        val dynamicResult = ArtworkAccentExtractor.buildAccentResult(brightSource)
        val initialGreyPrefs = UserPreferences(
            hudDynamicAccentEnabled = true,
            hudBackdropEnabled = true,
            hudBackdropStyle = com.example.data.preferences.HudBackdropStyle.GREY
        )
        val expectedGreyColor = ArtworkAccentExtractor.resolveActiveTextColorForBackdrop(
            sourceColor = brightSource,
            backdropEnabled = true,
            backdropStyle = com.example.data.preferences.HudBackdropStyle.GREY,
            backdropOpacity = initialGreyPrefs.hudBackdropOpacity
        )
        assertEquals(expectedGreyColor, OverlayService.resolveHudAccentColors(initialGreyPrefs, dynamicResult).activeLyricColor)

        val afterUnrelatedUpdates = initialGreyPrefs.copy(
            overlayTextSizeSp = 24f,
            hudBoldLyrics = true,
            textShadowEnabled = false,
            singleLineLyrics = true
        )
        val resolvedAfterUpdate = OverlayService.resolveHudAccentColors(afterUnrelatedUpdates, dynamicResult)
        assertEquals(expectedGreyColor, resolvedAfterUpdate.activeLyricColor)
        assertNotEquals(dynamicResult.activeTextColor, resolvedAfterUpdate.activeLyricColor)
        assertEquals(dynamicResult.glowColor, resolvedAfterUpdate.dynamicGlowColor)
    }

    @Test
    fun `switching between manual and dynamic accent modes on Grey backdrop resolves expected colours`() {
        val manualColor = 0xFF141418.toInt()
        val brightSource = 0xFF00E5FF.toInt()
        val dynamicResult = ArtworkAccentExtractor.buildAccentResult(brightSource)
        val dynamicPrefs = UserPreferences(
            hudDynamicAccentEnabled = true,
            hudActiveLyricColor = manualColor,
            hudBackdropEnabled = true,
            hudBackdropStyle = com.example.data.preferences.HudBackdropStyle.GREY
        )
        val expectedGreyDynamic = ArtworkAccentExtractor.resolveActiveTextColorForBackdrop(
            sourceColor = brightSource,
            backdropEnabled = true,
            backdropStyle = com.example.data.preferences.HudBackdropStyle.GREY,
            backdropOpacity = dynamicPrefs.hudBackdropOpacity
        )
        val dynamicResolved = OverlayService.resolveHudAccentColors(dynamicPrefs, dynamicResult)
        assertEquals(expectedGreyDynamic, dynamicResolved.activeLyricColor)
        assertEquals(dynamicResult.glowColor, dynamicResolved.dynamicGlowColor)

        val manualPrefs = dynamicPrefs.copy(hudDynamicAccentEnabled = false)
        val manualResolved = OverlayService.resolveHudAccentColors(manualPrefs, dynamicResult)
        assertEquals(manualColor, manualResolved.activeLyricColor)
        assertNull(manualResolved.dynamicGlowColor)

        val backToDynamicPrefs = manualPrefs.copy(hudDynamicAccentEnabled = true)
        val backToDynamicResolved = OverlayService.resolveHudAccentColors(backToDynamicPrefs, dynamicResult)
        assertEquals(expectedGreyDynamic, backToDynamicResolved.activeLyricColor)
        assertEquals(dynamicResult.glowColor, backToDynamicResolved.dynamicGlowColor)
    }

    @Test
    fun `missing or unsuitable artwork falls back to neutral backdrop default and clears glow without leaking manual colour`() {
        val manualYellow = 0xFFFCD34D.toInt()
        val greyPrefs = UserPreferences(
            hudDynamicAccentEnabled = true,
            hudActiveLyricColor = manualYellow,
            hudBackdropEnabled = true,
            hudBackdropStyle = com.example.data.preferences.HudBackdropStyle.GREY
        )

        val fallbackGrey = OverlayService.resolveHudAccentColors(greyPrefs, null)
        assertEquals(HudColorSystem.GREY_BACKDROP_ACTIVE_LYRIC_COLOR, fallbackGrey.activeLyricColor)
        assertNotEquals(manualYellow, fallbackGrey.activeLyricColor)
        assertNull(fallbackGrey.dynamicGlowColor)

        val blackPrefs = greyPrefs.copy(hudBackdropStyle = com.example.data.preferences.HudBackdropStyle.BLACK)
        val fallbackBlack = OverlayService.resolveHudAccentColors(blackPrefs, null)
        assertEquals(HudColorSystem.DEFAULT_ACTIVE_LYRIC_COLOR, fallbackBlack.activeLyricColor)
        assertNotEquals(manualYellow, fallbackBlack.activeLyricColor)
        assertNull(fallbackBlack.dynamicGlowColor)

        val disabledBackdropPrefs = greyPrefs.copy(hudBackdropEnabled = false)
        val fallbackDisabled = OverlayService.resolveHudAccentColors(disabledBackdropPrefs, null)
        assertEquals(HudColorSystem.DEFAULT_ACTIVE_LYRIC_COLOR, fallbackDisabled.activeLyricColor)
        assertNotEquals(manualYellow, fallbackDisabled.activeLyricColor)
        assertNull(fallbackDisabled.dynamicGlowColor)
    }

    @Test
    fun `backdrop opacity changes recompute dynamic active text against effective composited background`() {
        val brightCyan = 0xFF00E5FF.toInt()
        val dynamicResult = ArtworkAccentExtractor.buildAccentResult(brightCyan)

        // Low-opacity Grey backdrop over dark baseline behaves as dark effective background (bright text)
        val lowOpacityGrey = UserPreferences(
            hudDynamicAccentEnabled = true,
            hudBackdropEnabled = true,
            hudBackdropStyle = com.example.data.preferences.HudBackdropStyle.GREY,
            hudBackdropOpacity = 0.20f
        )
        val lowEffectiveBg = HudColorSystem.effectiveBackdropColor(
            com.example.data.preferences.HudBackdropStyle.GREY,
            0.20f
        )
        val lowResolved = OverlayService.resolveHudAccentColors(lowOpacityGrey, dynamicResult)
        assertTrue(
            "Low-opacity Grey backdrop must maintain >= 4.5:1 contrast against effective bg",
            HudColorSystem.contrastRatio(lowResolved.activeLyricColor, lowEffectiveBg) >=
                ArtworkAccentExtractor.MIN_ACTIVE_TEXT_CONTRAST - 0.05
        )
        assertFalse(
            "Low-opacity Grey backdrop should keep luminous text rather than darkening for solid grey",
            HudColorSystem.isDarkColor(lowResolved.activeLyricColor)
        )

        // Raising opacity to 0.75f shifts effective background to light grey -> active text darkens
        val highOpacityGrey = lowOpacityGrey.copy(hudBackdropOpacity = 0.75f)
        val highEffectiveBg = HudColorSystem.effectiveBackdropColor(
            com.example.data.preferences.HudBackdropStyle.GREY,
            0.75f
        )
        val highResolved = OverlayService.resolveHudAccentColors(highOpacityGrey, dynamicResult)
        assertNotEquals(lowResolved.activeLyricColor, highResolved.activeLyricColor)
        assertTrue(
            "High-opacity Grey backdrop must maintain >= 4.5:1 contrast against effective bg",
            HudColorSystem.contrastRatio(highResolved.activeLyricColor, highEffectiveBg) >=
                ArtworkAccentExtractor.MIN_ACTIVE_TEXT_CONTRAST - 0.05
        )
        assertTrue(
            "High-opacity Grey backdrop should darken bright cyan for legibility",
            HudColorSystem.isDarkColor(highResolved.activeLyricColor)
        )
    }

    @Test
    fun `manual accent changes and unsuitable neutral artwork fallback behave consistently across visible HUD updates`() {
        val unsuitableNeutral = ArtworkAccentExtractor.pickSuitableAccentFromCandidates(
            dominant = AccentSwatchCandidate(0xFF808080.toInt(), 9000),
            allSwatches = listOf(AccentSwatchCandidate(0xFF808080.toInt(), 9000))
        )
        assertNull(unsuitableNeutral)

        val firstManual = 0xFF7DD3FC.toInt()
        val secondManual = 0xFF141418.toInt()
        val manualPrefs = UserPreferences(
            hudDynamicAccentEnabled = false,
            hudActiveLyricColor = firstManual,
            hudInactiveLyricColor = 0xFFD4D8E0.toInt(),
            hudBackdropEnabled = true,
            hudBackdropStyle = com.example.data.preferences.HudBackdropStyle.BLACK
        )
        val resolvedFirst = OverlayService.resolveHudAccentColors(manualPrefs, null)
        assertEquals(firstManual, resolvedFirst.activeLyricColor)
        assertNull(resolvedFirst.dynamicGlowColor)

        val updatedManualPrefs = manualPrefs.copy(
            hudActiveLyricColor = secondManual,
            hudBackdropStyle = com.example.data.preferences.HudBackdropStyle.GREY
        )
        val resolvedSecond = OverlayService.resolveHudAccentColors(updatedManualPrefs, null)
        assertEquals(secondManual, resolvedSecond.activeLyricColor)
        assertNull(resolvedSecond.dynamicGlowColor)

        // Enabling dynamic accent with unsuitable neutral artwork uses neutral backdrop default instead of manual colour
        val dynamicFallbackPrefs = updatedManualPrefs.copy(
            hudDynamicAccentEnabled = true,
            hudActiveLyricColor = 0xFFFCD34D.toInt()
        )
        val resolvedFallback = OverlayService.resolveHudAccentColors(dynamicFallbackPrefs, null)
        assertEquals(HudColorSystem.GREY_BACKDROP_ACTIVE_LYRIC_COLOR, resolvedFallback.activeLyricColor)
        assertNotEquals(0xFFFCD34D.toInt(), resolvedFallback.activeLyricColor)
        assertNull(resolvedFallback.dynamicGlowColor)
    }

    @Test
    fun `switching from manual Yellow or Blue to Dynamic never leaks manual accent on fallback and restores manual on toggle off`() {
        val yellowManual = 0xFFFCD34D.toInt()
        val blueManual = 0xFF1E40AF.toInt()
        val artworkGreen = ArtworkAccentExtractor.buildAccentResult(0xFF4CAF50.toInt())

        // 1. Yellow -> Dynamic (missing artwork -> neutral white, never yellow; valid artwork -> green)
        val yellowManualPrefs = UserPreferences(
            hudDynamicAccentEnabled = false,
            hudActiveLyricColor = yellowManual,
            hudBackdropEnabled = true,
            hudBackdropStyle = com.example.data.preferences.HudBackdropStyle.BLACK
        )
        assertEquals(yellowManual, OverlayService.resolveHudAccentColors(yellowManualPrefs, null).activeLyricColor)

        val yellowToDynamic = yellowManualPrefs.copy(hudDynamicAccentEnabled = true)
        val dynamicNoArt = OverlayService.resolveHudAccentColors(yellowToDynamic, null)
        assertEquals(HudColorSystem.DEFAULT_ACTIVE_LYRIC_COLOR, dynamicNoArt.activeLyricColor)
        assertNotEquals(yellowManual, dynamicNoArt.activeLyricColor)
        assertNull(dynamicNoArt.dynamicGlowColor)

        val dynamicWithArt = OverlayService.resolveHudAccentColors(yellowToDynamic, artworkGreen)
        assertEquals(
            ArtworkAccentExtractor.resolveActiveTextColorForBackdrop(
                sourceColor = artworkGreen.sourceAccentColor,
                backdropEnabled = true,
                backdropStyle = com.example.data.preferences.HudBackdropStyle.BLACK,
                backdropOpacity = yellowToDynamic.hudBackdropOpacity
            ),
            dynamicWithArt.activeLyricColor
        )
        assertEquals(artworkGreen.glowColor, dynamicWithArt.dynamicGlowColor)

        // 2. Blue -> Dynamic (missing artwork -> neutral white, never blue)
        val blueManualPrefs = yellowManualPrefs.copy(hudActiveLyricColor = blueManual)
        assertEquals(blueManual, OverlayService.resolveHudAccentColors(blueManualPrefs, null).activeLyricColor)
        val blueToDynamic = blueManualPrefs.copy(hudDynamicAccentEnabled = true)
        val blueDynamicNoArt = OverlayService.resolveHudAccentColors(blueToDynamic, null)
        assertEquals(HudColorSystem.DEFAULT_ACTIVE_LYRIC_COLOR, blueDynamicNoArt.activeLyricColor)
        assertNotEquals(blueManual, blueDynamicNoArt.activeLyricColor)

        // 3. Dynamic -> Manual restores manual accent and clears glow
        val backToManual = blueToDynamic.copy(hudDynamicAccentEnabled = false)
        val restoredManual = OverlayService.resolveHudAccentColors(backToManual, artworkGreen)
        assertEquals(blueManual, restoredManual.activeLyricColor)
        assertNull(restoredManual.dynamicGlowColor)
    }

    @Test
    fun `karaoke preset with yellow fallback colour resolves neutral white when dynamic artwork is unavailable`() {
        val karaoke = com.example.data.preferences.HudVisualPreset.KARAOKE
        val karaokePrefs = UserPreferences(
            hudBackdropEnabled = karaoke.hudBackdropEnabled,
            hudBackdropStyle = karaoke.hudBackdropStyle,
            hudBackdropOpacity = karaoke.hudBackdropOpacity,
            hudDynamicAccentEnabled = karaoke.hudDynamicAccentEnabled,
            hudActiveLyricColor = karaoke.hudActiveLyricColor
        )
        val resolvedNoArt = OverlayService.resolveHudAccentColors(karaokePrefs, null)
        assertEquals(HudColorSystem.DEFAULT_ACTIVE_LYRIC_COLOR, resolvedNoArt.activeLyricColor)
        assertNotEquals(karaoke.hudActiveLyricColor, resolvedNoArt.activeLyricColor)
        assertNull(resolvedNoArt.dynamicGlowColor)
    }

    @Test
    fun `dynamic mode falls back to neutral default if contrast validation cannot meet minimum floor`() {
        // Construct a synthetic mid-grey effective backdrop case where 0xFF808080 cannot reach 4.5:1
        val midGreyPrefs = UserPreferences(
            hudDynamicAccentEnabled = true,
            hudActiveLyricColor = 0xFFFCD34D.toInt(),
            hudBackdropEnabled = true,
            hudBackdropStyle = com.example.data.preferences.HudBackdropStyle.GREY,
            hudBackdropOpacity = 0.48f
        )
        val midGreyAccent = DynamicAccentResult(
            sourceAccentColor = 0xFF808080.toInt(),
            activeTextColor = 0xFF808080.toInt(),
            glowColor = 0xFFCCCCCC.toInt()
        )
        val resolved = OverlayService.resolveHudAccentColors(midGreyPrefs, midGreyAccent)
        val effectiveBg = HudColorSystem.effectiveBackdropColor(
            com.example.data.preferences.HudBackdropStyle.GREY,
            0.48f
        )
        assertTrue(
            "Final dynamic accent must always achieve >= 4.5:1 contrast or fall back to neutral default",
            HudColorSystem.contrastRatio(resolved.activeLyricColor, effectiveBg) >=
                ArtworkAccentExtractor.MIN_ACTIVE_TEXT_CONTRAST - 0.05
        )
        assertNotEquals(0xFFFCD34D.toInt(), resolved.activeLyricColor)
    }
}
