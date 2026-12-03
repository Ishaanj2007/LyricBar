package com.example.data

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.example.data.local.dao.LyricsDao
import com.example.data.local.dao.SongHistoryDao
import com.example.data.local.entity.LyricsEntity
import com.example.data.local.entity.SongHistoryEntity
import com.example.data.model.LyricLine
import com.example.data.model.ParsedLyrics
import com.example.data.model.TrackMetadata
import com.example.data.preferences.LyricsProviderPreference
import com.example.data.preferences.UserPreferences
import com.example.data.preferences.UserPreferencesRepository
import com.example.data.repository.CompositeLyricsRepository
import com.example.domain.provider.LyricsProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LyricsProviderPreferenceAndCacheTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    // =========================================================================
    // 1. Default State, Shared DataStore Flow Sync & Restart Persistence
    // =========================================================================

    @Test
    fun `both Lyrics and Settings screens initially show Automatic`() = runBlocking {
        val storeFile = tempFolder.newFile("prefs_initial.preferences_pb")
        val scope = CoroutineScope(Dispatchers.Unconfined + SupervisorJob())
        try {
            val dataStore = PreferenceDataStoreFactory.create(scope = scope) { storeFile }
            val repository = UserPreferencesRepository(dataStore)

            val defaultUserPrefs = UserPreferences()
            assertEquals(LyricsProviderPreference.AUTO, defaultUserPrefs.lyricsProvider)
            assertEquals("Automatic", defaultUserPrefs.lyricsProvider.displayName)

            val lyricsScreenPref = repository.userPreferencesFlow.first().lyricsProvider
            val settingsScreenPref = repository.userPreferencesFlow.first().lyricsProvider

            assertEquals(LyricsProviderPreference.AUTO, lyricsScreenPref)
            assertEquals(LyricsProviderPreference.AUTO, settingsScreenPref)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `changing provider in Lyrics updates Settings and changing in Settings updates Lyrics`() = runBlocking {
        val storeFile = tempFolder.newFile("prefs_sync.preferences_pb")
        val scope = CoroutineScope(Dispatchers.Unconfined + SupervisorJob())
        try {
            val dataStore = PreferenceDataStoreFactory.create(scope = scope) { storeFile }
            val sharedRepository = UserPreferencesRepository(dataStore)

            var lyricsScreenObserved = sharedRepository.userPreferencesFlow.first().lyricsProvider
            var settingsScreenObserved = sharedRepository.userPreferencesFlow.first().lyricsProvider

            val collectorJob1 = scope.launch {
                sharedRepository.userPreferencesFlow.collect { prefs ->
                    lyricsScreenObserved = prefs.lyricsProvider
                }
            }
            val collectorJob2 = scope.launch {
                sharedRepository.userPreferencesFlow.collect { prefs ->
                    settingsScreenObserved = prefs.lyricsProvider
                }
            }

            assertEquals(LyricsProviderPreference.AUTO, lyricsScreenObserved)
            assertEquals(LyricsProviderPreference.AUTO, settingsScreenObserved)

            // 1. User changes provider on Lyrics screen to KuGou -> Settings screen immediately observes KUGOU
            sharedRepository.setLyricsProvider(LyricsProviderPreference.KUGOU)
            assertEquals(LyricsProviderPreference.KUGOU, lyricsScreenObserved)
            assertEquals(LyricsProviderPreference.KUGOU, settingsScreenObserved)

            // 2. User changes provider on Settings screen to lrc.red -> Lyrics screen immediately observes LRC_RED
            sharedRepository.setLyricsProvider(LyricsProviderPreference.LRC_RED)
            assertEquals(LyricsProviderPreference.LRC_RED, settingsScreenObserved)
            assertEquals(LyricsProviderPreference.LRC_RED, lyricsScreenObserved)

            // 3. User changes provider on Settings screen to LyricsPlus -> Lyrics screen immediately observes LYRICS_PLUS
            sharedRepository.setLyricsProvider(LyricsProviderPreference.LYRICS_PLUS)
            assertEquals(LyricsProviderPreference.LYRICS_PLUS, lyricsScreenObserved)
            assertEquals(LyricsProviderPreference.LYRICS_PLUS, settingsScreenObserved)

            collectorJob1.cancel()
            collectorJob2.cancel()
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `preference survives app restart and safely falls back to AUTO on unknown persisted values`() = runBlocking {
        val storeFile = tempFolder.newFile("prefs_restart.preferences_pb")

        // Session 1: Set provider to KUGOU and close session
        val scope1 = CoroutineScope(Dispatchers.Unconfined + SupervisorJob())
        val dataStore1 = PreferenceDataStoreFactory.create(scope = scope1) { storeFile }
        val repo1 = UserPreferencesRepository(dataStore1)
        repo1.setLyricsProvider(LyricsProviderPreference.KUGOU)
        assertEquals(LyricsProviderPreference.KUGOU, repo1.userPreferencesFlow.first().lyricsProvider)
        scope1.cancel()

        // Session 2 (simulated app restart): Reopen DataStore on the same backing file
        val scope2 = CoroutineScope(Dispatchers.Unconfined + SupervisorJob())
        try {
            val dataStore2 = PreferenceDataStoreFactory.create(scope = scope2) { storeFile }
            val repo2 = UserPreferencesRepository(dataStore2)
            assertEquals(
                "Persisted provider preference must survive app restart",
                LyricsProviderPreference.KUGOU,
                repo2.userPreferencesFlow.first().lyricsProvider
            )

            // Write an unknown / corrupted value directly to DataStore and verify safe fallback to AUTO
            dataStore2.edit { prefs ->
                prefs[stringPreferencesKey("lyrics_provider")] = "UNKNOWN_FUTURE_PROVIDER"
            }
            assertEquals(
                "Unknown persisted value must fall back safely to AUTO",
                LyricsProviderPreference.AUTO,
                repo2.userPreferencesFlow.first().lyricsProvider
            )
        } finally {
            scope2.cancel()
        }
    }

    // =========================================================================
    // 2. Provider Execution Logic (Manual vs Automatic)
    // =========================================================================

    @Test
    fun `manual selection invokes only the selected provider and failed manual provider does not invoke others`() = runBlocking {
        val callOrder = mutableListOf<String>()
        val lrclib = fakeProvider("LRCLIB", callOrder, shouldSucceed = true)
        val lrcRed = fakeProvider("lrc.red", callOrder, shouldSucceed = false)
        val kugou = fakeProvider("KuGou", callOrder, shouldSucceed = true)
        val lyricsPlus = fakeProvider("LyricsPlus", callOrder, shouldSucceed = true)

        val dao = InMemoryLyricsDao()
        val repo = CompositeLyricsRepository(
            lyricsDao = dao,
            historyDao = NoOpHistoryDao(),
            providers = listOf(lrclib, lrcRed, kugou, lyricsPlus)
        )

        val track = TrackMetadata(title = "Manual Test Song", artist = "Test Artist", durationSec = 200)

        // 1. Manual selection: KUGOU -> invokes ONLY KuGou (skips LRCLIB, lrc.red, LyricsPlus)
        val kugouResult = repo.getOrFetchLyrics(
            track = track,
            forceNetwork = true,
            allowNetwork = true,
            providerPreference = LyricsProviderPreference.KUGOU
        )
        assertTrue(kugouResult.isSuccess)
        assertEquals(listOf("KuGou"), callOrder)
        assertEquals("KuGou", kugouResult.getOrThrow().source)
        assertEquals("KuGou", kugouResult.getOrThrow().displaySource)

        // 2. Manual selection: LRC_RED (which fails) -> invokes ONLY lrc.red and does NOT fall back to LRCLIB, KuGou, or LyricsPlus
        callOrder.clear()
        val lrcRedResult = repo.getOrFetchLyrics(
            track = track,
            forceNetwork = true,
            allowNetwork = true,
            providerPreference = LyricsProviderPreference.LRC_RED
        )
        assertTrue("Failed manual provider must return failure", lrcRedResult.isFailure)
        assertEquals(
            "Failed manual provider must not invoke any other provider",
            listOf("lrc.red"),
            callOrder
        )
    }

    @Test
    fun `switching back to Automatic restores full fallback order LRCLIB to lrc_red to KuGou to LyricsPlus`() = runBlocking {
        val callOrder = mutableListOf<String>()
        val lrclib = fakeProvider("LRCLIB", callOrder, shouldSucceed = false)
        val lrcRed = fakeProvider("lrc.red", callOrder, shouldSucceed = false)
        val kugou = fakeProvider("KuGou", callOrder, shouldSucceed = true)
        val lyricsPlus = fakeProvider("LyricsPlus", callOrder, shouldSucceed = true)

        val dao = InMemoryLyricsDao()
        val repo = CompositeLyricsRepository(
            lyricsDao = dao,
            historyDao = NoOpHistoryDao(),
            providers = listOf(lrclib, lrcRed, kugou, lyricsPlus)
        )

        val track = TrackMetadata(title = "Fallback Song", artist = "Fallback Artist", durationSec = 190)

        // First run in manual LRCLIB mode (fails)
        val manualFail = repo.getOrFetchLyrics(
            track = track,
            forceNetwork = true,
            allowNetwork = true,
            providerPreference = LyricsProviderPreference.LRCLIB
        )
        assertTrue(manualFail.isFailure)
        assertEquals(listOf("LRCLIB"), callOrder)

        // Switch back to Automatic -> runs LRCLIB -> lrc.red -> KuGou (succeeds) and stops before LyricsPlus
        callOrder.clear()
        val autoResult = repo.getOrFetchLyrics(
            track = track,
            forceNetwork = true,
            allowNetwork = true,
            providerPreference = LyricsProviderPreference.AUTO
        )
        assertTrue(autoResult.isSuccess)
        assertEquals(listOf("LRCLIB", "lrc.red", "KuGou"), callOrder)
        // Selected preference is AUTO, while actual source is KuGou
        assertEquals("KuGou", autoResult.getOrThrow().source)
        assertEquals("KuGou", autoResult.getOrThrow().displaySource)
    }

    // =========================================================================
    // 3. Actual Lyrics Source & Local Import Source Separation
    // =========================================================================

    @Test
    fun `actual source matches returned lyrics and local imports show Local Import`() = runBlocking {
        val callOrder = mutableListOf<String>()
        val lrclib = fakeProvider("LRCLIB", callOrder, shouldSucceed = false)
        val kugou = fakeProvider("KuGou", callOrder, shouldSucceed = true)

        val dao = InMemoryLyricsDao()
        val repo = CompositeLyricsRepository(
            lyricsDao = dao,
            historyDao = NoOpHistoryDao(),
            providers = listOf(lrclib, kugou)
        )

        val track = TrackMetadata(title = "Source Test", artist = "Artist", durationSec = 180)

        // Selected provider is AUTO, actual source is KuGou
        val remoteLyrics = repo.getOrFetchLyrics(
            track = track,
            providerPreference = LyricsProviderPreference.AUTO
        ).getOrThrow()
        assertEquals(LyricsProviderPreference.AUTO.displayName, "Automatic")
        assertEquals("KuGou", remoteLyrics.source)
        assertEquals("KuGou", remoteLyrics.displaySource)

        // Local import shows "Local Import"
        val importedTrack = TrackMetadata(title = "Imported Song", artist = "Artist", durationSec = 180)
        val importedLyrics = repo.saveImportedLyrics(
            track = importedTrack,
            content = "[00:01.00]Imported line 1\n[00:05.00]Imported line 2"
        )
        assertEquals("Local Import", importedLyrics.source)
        assertEquals("Local Import", importedLyrics.displaySource)

        // Reloading imported track from Room cache in AUTO mode still shows "Local Import"
        val cachedImport = repo.getOrFetchLyrics(
            track = importedTrack,
            forceNetwork = false,
            allowNetwork = false,
            providerPreference = LyricsProviderPreference.AUTO
        ).getOrThrow()
        assertEquals("Local Import", cachedImport.displaySource)
    }

    // =========================================================================
    // 4. Cache Isolation in Manual Mode & Non-Destructive Cache Preservation
    // =========================================================================

    @Test
    fun `cache does not return lyrics from a different provider in manual mode and preserves valid cached lyrics`() = runBlocking {
        val callOrder = mutableListOf<String>()
        val lrclib = fakeProvider("LRCLIB", callOrder, shouldSucceed = true, linePrefix = "LRCLIB line")
        val lrcRed = fakeProvider("lrc.red", callOrder, shouldSucceed = false, linePrefix = "lrc.red line")
        val kugou = fakeProvider("KuGou", callOrder, shouldSucceed = true, linePrefix = "KuGou line")
        val lyricsPlus = fakeProvider("LyricsPlus", callOrder, shouldSucceed = true, linePrefix = "LyricsPlus line")

        val dao = InMemoryLyricsDao()
        val repo = CompositeLyricsRepository(
            lyricsDao = dao,
            historyDao = NoOpHistoryDao(),
            providers = listOf(lrclib, lrcRed, kugou, lyricsPlus)
        )

        val track = TrackMetadata(title = "Cache Isolation Track", artist = "Artist", durationSec = 200)

        // 1. Fetch in AUTO mode -> caches LRCLIB lyrics
        val autoFetched = repo.getOrFetchLyrics(
            track = track,
            forceNetwork = false,
            allowNetwork = true,
            providerPreference = LyricsProviderPreference.AUTO
        ).getOrThrow()
        assertEquals("LRCLIB", autoFetched.source)
        assertEquals("LRCLIB line 1", autoFetched.lines[0].text)
        assertEquals(listOf("LRCLIB"), callOrder)

        // 2. Switch to manual KUGOU mode with forceNetwork = false:
        // Must NOT return cached LRCLIB lyrics! Must fetch from KuGou instead.
        callOrder.clear()
        val manualKugou = repo.getOrFetchLyrics(
            track = track,
            forceNetwork = false,
            allowNetwork = true,
            providerPreference = LyricsProviderPreference.KUGOU
        ).getOrThrow()
        assertEquals("KuGou", manualKugou.source)
        assertEquals("KuGou line 1", manualKugou.lines[0].text)
        assertEquals(listOf("KuGou"), callOrder)

        // 3. Switch to manual LRC_RED mode (which fails):
        // Must NOT return cached LRCLIB or KuGou lyrics, and must NOT delete them!
        callOrder.clear()
        val manualLrcRed = repo.getOrFetchLyrics(
            track = track,
            forceNetwork = false,
            allowNetwork = true,
            providerPreference = LyricsProviderPreference.LRC_RED
        )
        assertTrue("Manual lrc.red must fail and not return another provider's cache", manualLrcRed.isFailure)
        assertEquals(listOf("lrc.red"), callOrder)

        // 4. Verify previously cached LRCLIB and KuGou entries were NOT deleted and can be read offline (allowNetwork = false)
        callOrder.clear()
        val cachedLrclibOffline = repo.getOrFetchLyrics(
            track = track,
            forceNetwork = false,
            allowNetwork = false,
            providerPreference = LyricsProviderPreference.LRCLIB
        )
        assertTrue("Cached LRCLIB lyrics must still be intact", cachedLrclibOffline.isSuccess)
        assertEquals("LRCLIB", cachedLrclibOffline.getOrThrow().source)
        assertEquals("LRCLIB line 1", cachedLrclibOffline.getOrThrow().lines[0].text)

        val cachedKugouOffline = repo.getOrFetchLyrics(
            track = track,
            forceNetwork = false,
            allowNetwork = false,
            providerPreference = LyricsProviderPreference.KUGOU
        )
        assertTrue("Cached KuGou lyrics must still be intact", cachedKugouOffline.isSuccess)
        assertEquals("KuGou", cachedKugouOffline.getOrThrow().source)
        assertEquals("KuGou line 1", cachedKugouOffline.getOrThrow().lines[0].text)
        assertTrue("No network calls should have occurred for cached hits", callOrder.isEmpty())
    }

    // =========================================================================
    // 5. Batch 2.3: Lyrica, LiriQo, Unison Preferences, 7-Provider Chain & Attribution Cache
    // =========================================================================

    @Test
    fun `Lyrica LiriQo and Unison preferences persist and map correctly`() = runBlocking {
        val storeFile = tempFolder.newFile("prefs_batch23.preferences_pb")
        val scope1 = CoroutineScope(Dispatchers.Unconfined + SupervisorJob())
        val repo1 = UserPreferencesRepository(PreferenceDataStoreFactory.create(scope = scope1) { storeFile })

        repo1.setLyricsProvider(LyricsProviderPreference.LYRICA)
        assertEquals(LyricsProviderPreference.LYRICA, repo1.userPreferencesFlow.first().lyricsProvider)

        repo1.setLyricsProvider(LyricsProviderPreference.LIRIQO)
        assertEquals(LyricsProviderPreference.LIRIQO, repo1.userPreferencesFlow.first().lyricsProvider)

        repo1.setLyricsProvider(LyricsProviderPreference.UNISON)
        assertEquals(LyricsProviderPreference.UNISON, repo1.userPreferencesFlow.first().lyricsProvider)
        scope1.cancel()

        val scope2 = CoroutineScope(Dispatchers.Unconfined + SupervisorJob())
        try {
            val repo2 = UserPreferencesRepository(PreferenceDataStoreFactory.create(scope = scope2) { storeFile })
            assertEquals(LyricsProviderPreference.UNISON, repo2.userPreferencesFlow.first().lyricsProvider)
        } finally {
            scope2.cancel()
        }

        assertEquals(LyricsProviderPreference.LYRICA, LyricsProviderPreference.fromPersistedValue("Lyrica"))
        assertEquals(LyricsProviderPreference.LIRIQO, LyricsProviderPreference.fromPersistedValue("LiriQo"))
        assertEquals(LyricsProviderPreference.UNISON, LyricsProviderPreference.fromPersistedValue("Unison"))
    }

    @Test
    fun `7-provider Automatic chain falls back through Lyrica then LiriQo then Unison and preserves Unison attribution in Room cache`() = runBlocking {
        val callOrder = mutableListOf<String>()
        val lrclib = fakeProvider("LRCLIB", callOrder, shouldSucceed = false)
        val lrcRed = fakeProvider("lrc.red", callOrder, shouldSucceed = false)
        val lyricsPlus = fakeProvider("LyricsPlus", callOrder, shouldSucceed = false)
        val kugou = fakeProvider("KuGou", callOrder, shouldSucceed = false)
        val lyrica = fakeProvider("Lyrica", callOrder, shouldSucceed = false)
        val liriqo = fakeProvider("LiriQo", callOrder, shouldSucceed = false)
        val unison = object : LyricsProvider {
            override val name: String = "Unison"
            override suspend fun fetchLyrics(title: String, artist: String, durationSec: Int?): Result<ParsedLyrics> {
                callOrder.add(name)
                val attribution = com.example.data.model.LyricsAttribution.forUnison(
                    videoId = "dQw4w9WgXcQ",
                    submitterDisplayName = "Aarav",
                    submitterKeyId = "key_42"
                )
                val lines = listOf(
                    LyricLine(1000L, "Community line 1"),
                    LyricLine(4500L, "Community line 2")
                )
                return Result.success(
                    ParsedLyrics(
                        title = title,
                        artist = artist,
                        isSynced = true,
                        lines = lines,
                        plainText = lines.joinToString("\n") { it.text },
                        source = "Unison",
                        attribution = attribution
                    )
                )
            }
        }

        val dao = InMemoryLyricsDao()
        val repo = CompositeLyricsRepository(
            lyricsDao = dao,
            historyDao = NoOpHistoryDao(),
            providers = listOf(lrclib, lrcRed, lyricsPlus, kugou, lyrica, liriqo, unison)
        )

        val track = TrackMetadata(title = "Bollywood Classic", artist = "Arijit Singh", durationSec = 210)
        val autoResult = repo.getOrFetchLyrics(track, providerPreference = LyricsProviderPreference.AUTO)
        assertTrue(autoResult.isSuccess)
        assertEquals(
            listOf("LRCLIB", "lrc.red", "LyricsPlus", "KuGou", "Lyrica", "LiriQo", "Unison"),
            callOrder
        )
        val fetched = autoResult.getOrThrow()
        assertEquals("Unison", fetched.displaySource)
        assertEquals("https://unison.betterlyrics.org/song/dQw4w9WgXcQ", fetched.attribution?.songUrl)
        assertEquals("Aarav", fetched.attribution?.submitterName)
        assertEquals("https://unison.betterlyrics.org/curator/key_42", fetched.attribution?.curatorUrl)

        // Reload offline from Room cache (both AUTO and manual UNISON) and verify full attribution survives!
        callOrder.clear()
        val cachedAuto = repo.getOrFetchLyrics(
            track = track,
            forceNetwork = false,
            allowNetwork = false,
            providerPreference = LyricsProviderPreference.AUTO
        ).getOrThrow()
        assertEquals("Unison", cachedAuto.displaySource)
        assertEquals("https://unison.betterlyrics.org/song/dQw4w9WgXcQ", cachedAuto.attribution?.songUrl)
        assertEquals("Aarav", cachedAuto.attribution?.submitterName)
        assertEquals("https://unison.betterlyrics.org/curator/key_42", cachedAuto.attribution?.curatorUrl)

        val cachedManualUnison = repo.getOrFetchLyrics(
            track = track,
            forceNetwork = false,
            allowNetwork = false,
            providerPreference = LyricsProviderPreference.UNISON
        ).getOrThrow()
        assertEquals("Unison", cachedManualUnison.displaySource)
        assertEquals("Aarav", cachedManualUnison.attribution?.submitterName)
        assertTrue(callOrder.isEmpty())
    }

    @Test
    fun `word-level karaoke timings and endTimeMs survive CompositeLyricsRepository normalization`() = runBlocking {
        val wordsLine1 = listOf(
            com.example.data.model.WordTiming("Hello", 1000L, 1500L),
            com.example.data.model.WordTiming("world", 1500L, 2200L)
        )
        val wordsLine2 = listOf(
            com.example.data.model.WordTiming("Sing", 4000L, 4600L),
            com.example.data.model.WordTiming("along", 4600L, 5400L)
        )
        val karaokeProvider = object : LyricsProvider {
            override val name = "Unison"
            override suspend fun fetchLyrics(title: String, artist: String, durationSec: Int?): Result<ParsedLyrics> {
                val lines = listOf(
                    LyricLine(timeMs = 1000L, text = "Hello world", endTimeMs = 2200L, words = wordsLine1, isWordSynced = true),
                    LyricLine(timeMs = 4000L, text = "Sing along", endTimeMs = 5400L, words = wordsLine2, isWordSynced = true)
                )
                return Result.success(
                    ParsedLyrics(
                        title = title,
                        artist = artist,
                        isSynced = true,
                        lines = lines,
                        plainText = "Hello world\nSing along",
                        source = name,
                        isWordSynced = true
                    )
                )
            }
        }

        val repo = CompositeLyricsRepository(
            lyricsDao = InMemoryLyricsDao(),
            historyDao = NoOpHistoryDao(),
            providers = listOf(karaokeProvider)
        )
        val track = TrackMetadata(title = "Karaoke Song", artist = "Artist", durationSec = 180)
        val result = repo.getOrFetchLyrics(track, providerPreference = LyricsProviderPreference.UNISON).getOrThrow()

        assertTrue("ParsedLyrics.isWordSynced must remain true", result.isWordSynced)
        assertEquals(2, result.lines.size)
        assertEquals(2200L, result.lines[0].endTimeMs)
        assertTrue(result.lines[0].isWordSynced)
        assertEquals(wordsLine1, result.lines[0].words)
        assertEquals(5400L, result.lines[1].endTimeMs)
        assertEquals(wordsLine2, result.lines[1].words)
    }

    @Test
    fun `ordinary LRC without word timings normalizes cleanly without fabricating word metadata`() = runBlocking {
        val lrcProvider = object : LyricsProvider {
            override val name = "LRCLIB"
            override suspend fun fetchLyrics(title: String, artist: String, durationSec: Int?): Result<ParsedLyrics> {
                val raw = "[00:01.00]<00:01.00>First line\n[00:05.00]Second line"
                val lines = listOf(
                    LyricLine(timeMs = 1000L, text = "<00:01.00>First line"),
                    LyricLine(timeMs = 5000L, text = "Second line")
                )
                return Result.success(
                    ParsedLyrics(
                        title = title,
                        artist = artist,
                        isSynced = true,
                        lines = lines,
                        plainText = "First line\nSecond line",
                        rawContent = raw,
                        source = name
                    )
                )
            }
        }

        val repo = CompositeLyricsRepository(
            lyricsDao = InMemoryLyricsDao(),
            historyDao = NoOpHistoryDao(),
            providers = listOf(lrcProvider)
        )
        val track = TrackMetadata(title = "Standard LRC", artist = "Artist", durationSec = 180)
        val result = repo.getOrFetchLyrics(track, providerPreference = LyricsProviderPreference.LRCLIB).getOrThrow()

        assertFalse(result.isWordSynced)
        assertEquals(2, result.lines.size)
        assertEquals("First line", result.lines[0].text)
        assertTrue(result.lines[0].words.isEmpty())
        assertFalse(result.lines[0].isWordSynced)
    }

    @Test
    fun `timestamped instrumental breaks survive normalization, interrupt previous vocal, and filter invalid blanks`() = runBlocking {
        val instrumentalProvider = object : LyricsProvider {
            override val name = "LRCLIB"
            override suspend fun fetchLyrics(title: String, artist: String, durationSec: Int?): Result<ParsedLyrics> {
                val lines = listOf(
                    LyricLine(timeMs = 20_000L, text = "Chorus resumes"),
                    LyricLine(timeMs = 5_000L, text = "Opening vocal"),
                    LyricLine(timeMs = 10_000L, text = ""),          // Instrumental break 1
                    LyricLine(timeMs = 15_000L, text = "   "),       // Consecutive instrumental break 2
                    LyricLine(timeMs = 12_000L, text = "null"),      // Invalid literal "null"
                    LyricLine(timeMs = 13_000L, text = "undefined"), // Invalid literal "undefined"
                    LyricLine(timeMs = -500L, text = "")             // Invalid negative timestamp
                )
                return Result.success(
                    ParsedLyrics(
                        title = title,
                        artist = artist,
                        isSynced = true,
                        lines = lines,
                        plainText = "Opening vocal\nChorus resumes",
                        source = name
                    )
                )
            }
        }

        val repo = CompositeLyricsRepository(
            lyricsDao = InMemoryLyricsDao(),
            historyDao = NoOpHistoryDao(),
            providers = listOf(instrumentalProvider)
        )
        val track = TrackMetadata(title = "Instrumental Song", artist = "Artist", durationSec = 180)
        val result = repo.getOrFetchLyrics(track, providerPreference = LyricsProviderPreference.LRCLIB).getOrThrow()

        // Chronological order preserved; invalid "null", "undefined", and negative timestamp removed
        assertEquals(listOf(5_000L, 10_000L, 15_000L, 20_000L), result.lines.map { it.timeMs })
        assertEquals("", result.lines[1].text)
        assertEquals("", result.lines[2].text)

        // Active lyric verification across vocal -> instrumental -> consecutive instrumental -> vocal
        assertEquals("Opening vocal", result.getActiveLine(7_000L))
        org.junit.Assert.assertNull("First instrumental break must interrupt previous vocal", result.getActiveLine(11_000L))
        org.junit.Assert.assertNull("Consecutive instrumental break must stay instrumental", result.getActiveLine(17_000L))
        assertEquals("Chorus resumes", result.getActiveLine(21_000L))
    }

    // =========================================================================
    // 6. AUTO Provider Priority Cache Validation & Local Import Precedence
    // =========================================================================

    @Test
    fun `AUTO mode respects changed providerOrder even when earlier provider is cached`() = runBlocking {
        val callOrder = mutableListOf<String>()
        val lrclib = fakeProvider("LRCLIB", callOrder, shouldSucceed = true, linePrefix = "LRCLIB line")
        val unison = fakeProvider("Unison", callOrder, shouldSucceed = true, linePrefix = "Unison line")

        val repo = CompositeLyricsRepository(
            lyricsDao = InMemoryLyricsDao(),
            historyDao = NoOpHistoryDao(),
            providers = listOf(lrclib, unison)
        )
        val track = TrackMetadata(title = "Priority Shift", artist = "Artist", durationSec = 200)

        // 1. Fetch under [LRCLIB, Unison] -> caches LRCLIB
        val initialOrder = listOf(LyricsProviderPreference.LRCLIB, LyricsProviderPreference.UNISON)
        val first = repo.getOrFetchLyrics(track, providerPreference = LyricsProviderPreference.AUTO, providerOrder = initialOrder).getOrThrow()
        assertEquals("LRCLIB", first.source)
        assertEquals(listOf("LRCLIB"), callOrder)

        // 2. Unchanged order reuses cached LRCLIB with zero network calls
        callOrder.clear()
        val repeated = repo.getOrFetchLyrics(track, providerPreference = LyricsProviderPreference.AUTO, providerOrder = initialOrder).getOrThrow()
        assertEquals("LRCLIB", repeated.source)
        assertTrue("Unchanged order must reuse cache without network calls", callOrder.isEmpty())

        // 3. Reorder to [Unison, LRCLIB] -> must NOT let cached LRCLIB shadow Unison
        callOrder.clear()
        val updatedOrder = listOf(LyricsProviderPreference.UNISON, LyricsProviderPreference.LRCLIB)
        val updated = repo.getOrFetchLyrics(track, providerPreference = LyricsProviderPreference.AUTO, providerOrder = updatedOrder).getOrThrow()
        assertEquals("Unison", updated.source)
        assertEquals(listOf("Unison"), callOrder)
    }

    @Test
    fun `AUTO mode reuses lower-priority cache when higher provider already failed under same order and supports forceNetwork`() = runBlocking {
        val callOrder = mutableListOf<String>()
        var unisonAvailable = false
        val unison = object : LyricsProvider {
            override val name: String = "Unison"
            override suspend fun fetchLyrics(title: String, artist: String, durationSec: Int?): Result<ParsedLyrics> {
                callOrder.add(name)
                return if (unisonAvailable) {
                    Result.success(
                        ParsedLyrics(
                            title = title,
                            artist = artist,
                            isSynced = true,
                            lines = listOf(LyricLine(1000L, "Unison now available")),
                            plainText = "Unison now available",
                            source = name
                        )
                    )
                } else {
                    Result.failure(NoSuchElementException("Not found"))
                }
            }
        }
        val lrclib = fakeProvider("LRCLIB", callOrder, shouldSucceed = true, linePrefix = "LRCLIB line")

        val repo = CompositeLyricsRepository(
            lyricsDao = InMemoryLyricsDao(),
            historyDao = NoOpHistoryDao(),
            providers = listOf(lrclib, unison)
        )
        val track = TrackMetadata(title = "Verified Miss Cache", artist = "Artist", durationSec = 200)
        val order = listOf(LyricsProviderPreference.UNISON, LyricsProviderPreference.LRCLIB)

        // 1. Unison misses, LRCLIB succeeds and is cached
        val first = repo.getOrFetchLyrics(track, providerPreference = LyricsProviderPreference.AUTO, providerOrder = order).getOrThrow()
        assertEquals("LRCLIB", first.source)
        assertEquals(listOf("Unison", "LRCLIB"), callOrder)

        // 2. Subsequent lookup with same order must not re-query Unison or LRCLIB
        callOrder.clear()
        unisonAvailable = true
        val second = repo.getOrFetchLyrics(track, providerPreference = LyricsProviderPreference.AUTO, providerOrder = order).getOrThrow()
        assertEquals("LRCLIB", second.source)
        assertTrue("Unchanged order with verified higher miss must make zero network calls", callOrder.isEmpty())

        // 3. forceNetwork = true clears verified misses and fetches from Unison
        callOrder.clear()
        val forced = repo.getOrFetchLyrics(track, forceNetwork = true, providerPreference = LyricsProviderPreference.AUTO, providerOrder = order).getOrThrow()
        assertEquals("Unison", forced.source)
        assertEquals(listOf("Unison"), callOrder)
    }

    @Test
    fun `pinned provider uses locally imported lyrics without calling online provider or overwriting import`() = runBlocking {
        val callOrder = mutableListOf<String>()
        val kugou = fakeProvider("KuGou", callOrder, shouldSucceed = true, linePrefix = "KuGou line")
        val lrclib = fakeProvider("LRCLIB", callOrder, shouldSucceed = true, linePrefix = "LRCLIB line")
        val dao = InMemoryLyricsDao()
        val repo = CompositeLyricsRepository(
            lyricsDao = dao,
            historyDao = NoOpHistoryDao(),
            providers = listOf(lrclib, kugou)
        )

        val importedTrack = TrackMetadata(title = "Imported Song", artist = "Artist", durationSec = 200)
        repo.saveImportedLyrics(
            track = importedTrack,
            content = "[00:01.00]My local line 1\n[00:05.00]My local line 2",
            source = "Local Import"
        )

        // Pinned to KUGOU -> must return Local Import and make 0 online calls
        val pinnedResult = repo.getOrFetchLyrics(
            track = importedTrack,
            forceNetwork = false,
            allowNetwork = true,
            providerPreference = LyricsProviderPreference.KUGOU
        ).getOrThrow()
        assertEquals("Local Import", pinnedResult.source)
        assertEquals("My local line 1", pinnedResult.lines[0].text)
        assertTrue("Pinned provider must not call online provider when local import exists", callOrder.isEmpty())

        // Online-only track without local import still uses pinned KUGOU
        val onlineTrack = TrackMetadata(title = "Online Only Song", artist = "Artist", durationSec = 200)
        val onlineResult = repo.getOrFetchLyrics(
            track = onlineTrack,
            forceNetwork = false,
            allowNetwork = true,
            providerPreference = LyricsProviderPreference.KUGOU
        ).getOrThrow()
        assertEquals("KuGou", onlineResult.source)
        assertEquals(listOf("KuGou"), callOrder)

        // Local import remains preserved and is not overwritten in DAO
        assertEquals("Local Import", dao.getLyricsByKey(importedTrack.identityKey)?.source)
        assertFalse(CompositeLyricsRepository.matchesProviderPreference("Local Import", LyricsProviderPreference.KUGOU))
    }

    // =========================================================================
    // Helpers
    // =========================================================================

    private fun fakeProvider(
        providerName: String,
        callOrder: MutableList<String>,
        shouldSucceed: Boolean,
        linePrefix: String = "Line from $providerName"
    ): LyricsProvider = object : LyricsProvider {
        override val name: String = providerName
        override suspend fun fetchLyrics(title: String, artist: String, durationSec: Int?): Result<ParsedLyrics> {
            callOrder.add(providerName)
            if (!shouldSucceed) {
                return Result.failure(NoSuchElementException("$providerName failed"))
            }
            val lines = listOf(
                LyricLine(1000L, "$linePrefix 1"),
                LyricLine(4000L, "$linePrefix 2")
            )
            return Result.success(
                ParsedLyrics(
                    title = title,
                    artist = artist,
                    isSynced = true,
                    lines = lines,
                    plainText = lines.joinToString("\n") { it.text },
                    source = providerName
                )
            )
        }
    }

    private class InMemoryLyricsDao : LyricsDao {
        private val map = mutableMapOf<String, LyricsEntity>()
        override suspend fun getLyricsByKey(key: String): LyricsEntity? = map[key]
        override fun observeLyricsByKey(key: String): Flow<LyricsEntity?> = flowOf(map[key])
        override suspend fun insertLyrics(lyrics: LyricsEntity) { map[lyrics.key] = lyrics }
        override suspend fun deleteLyricsByKey(key: String) { map.remove(key) }
        override suspend fun clearAllLyrics() { map.clear() }
    }

    private class NoOpHistoryDao : SongHistoryDao {
        override fun getRecentHistory(): Flow<List<SongHistoryEntity>> = flowOf(emptyList())
        override suspend fun insertHistory(entry: SongHistoryEntity) {}
        override suspend fun deleteHistoryById(id: Long) {}
        override suspend fun clearHistory() {}
    }
}
