package com.example.data.repository

import com.example.data.local.dao.LyricsDao
import com.example.data.local.dao.SongHistoryDao
import com.example.data.local.entity.LyricsEntity
import com.example.data.local.entity.SongHistoryEntity
import com.example.data.model.LyricLine
import com.example.data.model.ParsedLyrics
import com.example.data.model.TrackMetadata
import com.example.data.preferences.LyricsProviderPreference
import com.example.domain.provider.LyricsProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList

class ProviderMissTrackingTest {

    @Test
    fun `repeated misses for the same track do not create duplicate entries`() = runBlocking {
        val dao = ThreadSafeLyricsDao()
        val callOrder = CopyOnWriteArrayList<String>()
        val repo = CompositeLyricsRepository(
            lyricsDao = dao,
            historyDao = NoOpHistoryDao(),
            providers = listOf(
                fakeProvider("LRCLIB", callOrder, shouldSucceed = false),
                fakeProvider("KuGou", callOrder, shouldSucceed = true)
            )
        )

        val track = TrackMetadata(title = "Repeated Song", artist = "Artist", durationSec = 0)
        val first = repo.getOrFetchLyrics(track, providerPreference = LyricsProviderPreference.AUTO)
        assertTrue(first.isSuccess)
        assertEquals(1, repo.getTriedAutoProvidersCount())
        assertEquals(setOf("lrclib"), repo.getTrackedAutoProvidersForKey(track.identityKey))

        // Subsequent playback hits cached KuGou without re-querying LRCLIB or creating duplicate entries
        callOrder.clear()
        val second = repo.getOrFetchLyrics(track, providerPreference = LyricsProviderPreference.AUTO)
        assertTrue(second.isSuccess)
        assertTrue("Cached KuGou should be reused when LRCLIB miss is tracked", callOrder.isEmpty())
        assertEquals(1, repo.getTriedAutoProvidersCount())
        assertEquals(setOf("lrclib"), repo.getTrackedAutoProvidersForKey(track.identityKey))
    }

    @Test
    fun `unique track entries remain within configured bound`() = runBlocking {
        val dao = ThreadSafeLyricsDao()
        val callOrder = CopyOnWriteArrayList<String>()
        val repo = CompositeLyricsRepository(
            lyricsDao = dao,
            historyDao = NoOpHistoryDao(),
            providers = listOf(
                fakeProvider("LRCLIB", callOrder, shouldSucceed = false),
                fakeProvider("KuGou", callOrder, shouldSucceed = true)
            )
        )
        assertEquals(256, CompositeLyricsRepository.MAX_TRIED_AUTO_PROVIDER_ENTRIES)
        repo.maxTriedAutoProviderEntries = 3

        for (i in 1..10) {
            val track = TrackMetadata(title = "Track $i", artist = "Artist", durationSec = 0)
            val result = repo.getOrFetchLyrics(track, providerPreference = LyricsProviderPreference.AUTO)
            assertTrue(result.isSuccess)
            assertTrue(
                "Tracking count (${repo.getTriedAutoProvidersCount()}) must not exceed bound 3",
                repo.getTriedAutoProvidersCount() <= 3
            )
        }
        assertEquals(3, repo.getTriedAutoProvidersCount())
    }

    @Test
    fun `least-recently-used entries are evicted and can be retried`() = runBlocking {
        val dao = ThreadSafeLyricsDao()
        val callOrder = CopyOnWriteArrayList<String>()
        var lrcLibShouldSucceed = false
        val lrcLib = object : LyricsProvider {
            override val name: String = "LRCLIB"
            override suspend fun fetchLyrics(title: String, artist: String, durationSec: Int?): Result<ParsedLyrics> {
                callOrder.add("LRCLIB")
                return if (lrcLibShouldSucceed) {
                    val lines = listOf(LyricLine(1000L, "LRCLIB recovered 1"), LyricLine(4000L, "LRCLIB recovered 2"))
                    Result.success(
                        ParsedLyrics(
                            title = title,
                            artist = artist,
                            isSynced = true,
                            lines = lines,
                            plainText = lines.joinToString("\n") { it.text },
                            source = "LRCLIB"
                        )
                    )
                } else {
                    Result.failure(NoSuchElementException("LRCLIB miss"))
                }
            }
        }
        val repo = CompositeLyricsRepository(
            lyricsDao = dao,
            historyDao = NoOpHistoryDao(),
            providers = listOf(
                lrcLib,
                fakeProvider("KuGou", callOrder, shouldSucceed = true)
            )
        )
        repo.maxTriedAutoProviderEntries = 2

        val trackA = TrackMetadata(title = "Track A", artist = "Artist", durationSec = 0)
        val trackB = TrackMetadata(title = "Track B", artist = "Artist", durationSec = 0)
        val trackC = TrackMetadata(title = "Track C", artist = "Artist", durationSec = 0)

        // Populate A then B -> order is [A (LRU), B (MRU)]
        repo.getOrFetchLyrics(trackA, providerPreference = LyricsProviderPreference.AUTO)
        repo.getOrFetchLyrics(trackB, providerPreference = LyricsProviderPreference.AUTO)
        assertEquals(2, repo.getTriedAutoProvidersCount())

        // Touch A so B becomes LRU -> order is [B (LRU), A (MRU)]
        callOrder.clear()
        repo.getOrFetchLyrics(trackA, providerPreference = LyricsProviderPreference.AUTO)
        assertTrue("A is still tracked so LRCLIB should be skipped", callOrder.isEmpty())

        // Insert C -> B must be evicted while A and C remain
        repo.getOrFetchLyrics(trackC, providerPreference = LyricsProviderPreference.AUTO)
        assertEquals(2, repo.getTriedAutoProvidersCount())
        assertTrue(repo.getTrackedAutoProvidersForKey(trackA.identityKey).contains("lrclib"))
        assertTrue(repo.getTrackedAutoProvidersForKey(trackB.identityKey).isEmpty())
        assertTrue(repo.getTrackedAutoProvidersForKey(trackC.identityKey).contains("lrclib"))

        // Now LRCLIB succeeds: B (evicted) retries LRCLIB and upgrades, while A (still tracked) stays on cached KuGou
        lrcLibShouldSucceed = true
        callOrder.clear()
        val aAfter = repo.getOrFetchLyrics(trackA, providerPreference = LyricsProviderPreference.AUTO).getOrThrow()
        assertEquals("KuGou", aAfter.source)
        assertTrue(callOrder.isEmpty())

        val bAfter = repo.getOrFetchLyrics(trackB, providerPreference = LyricsProviderPreference.AUTO).getOrThrow()
        assertEquals("LRCLIB", bAfter.source)
        assertEquals(listOf("LRCLIB"), callOrder)
    }

    @Test
    fun `provider priority remains unchanged after eviction`() = runBlocking {
        val dao = ThreadSafeLyricsDao()
        val callOrder = CopyOnWriteArrayList<String>()
        val repo = CompositeLyricsRepository(
            lyricsDao = dao,
            historyDao = NoOpHistoryDao(),
            providers = listOf(
                fakeProvider("LRCLIB", callOrder, shouldSucceed = false),
                fakeProvider("lrc.red", callOrder, shouldSucceed = false),
                fakeProvider("KuGou", callOrder, shouldSucceed = true)
            )
        )
        repo.maxTriedAutoProviderEntries = 1

        val track1 = TrackMetadata(title = "Priority Track 1", artist = "Artist", durationSec = 0)
        val track2 = TrackMetadata(title = "Priority Track 2", artist = "Artist", durationSec = 0)

        repo.getOrFetchLyrics(track1, providerPreference = LyricsProviderPreference.AUTO)
        assertEquals(listOf("LRCLIB", "lrc.red", "KuGou"), callOrder)

        // Evict track1 by fetching track2
        callOrder.clear()
        repo.getOrFetchLyrics(track2, providerPreference = LyricsProviderPreference.AUTO)
        assertEquals(listOf("LRCLIB", "lrc.red", "KuGou"), callOrder)

        // Clear track1 primary cache to force network waterfall again and verify priority order is preserved
        dao.deleteLyricsByKey(track1.identityKey)
        dao.deleteLyricsByKey(CompositeLyricsRepository.providerScopedCacheKey(track1.identityKey, "KuGou"))
        callOrder.clear()
        repo.getOrFetchLyrics(track1, providerPreference = LyricsProviderPreference.AUTO)
        assertEquals(listOf("LRCLIB", "lrc.red", "KuGou"), callOrder)
    }

    @Test
    fun `forced refresh retries providers despite previous miss tracking`() = runBlocking {
        val dao = ThreadSafeLyricsDao()
        val callOrder = CopyOnWriteArrayList<String>()
        var lrcLibShouldSucceed = false
        val lrcLib = object : LyricsProvider {
            override val name: String = "LRCLIB"
            override suspend fun fetchLyrics(title: String, artist: String, durationSec: Int?): Result<ParsedLyrics> {
                callOrder.add("LRCLIB")
                return if (lrcLibShouldSucceed) {
                    val lines = listOf(LyricLine(1000L, "Fresh LRCLIB 1"), LyricLine(4000L, "Fresh LRCLIB 2"))
                    Result.success(
                        ParsedLyrics(
                            title = title,
                            artist = artist,
                            isSynced = true,
                            lines = lines,
                            plainText = lines.joinToString("\n") { it.text },
                            source = "LRCLIB"
                        )
                    )
                } else {
                    Result.failure(NoSuchElementException("LRCLIB miss"))
                }
            }
        }
        val repo = CompositeLyricsRepository(
            lyricsDao = dao,
            historyDao = NoOpHistoryDao(),
            providers = listOf(
                lrcLib,
                fakeProvider("KuGou", callOrder, shouldSucceed = true)
            )
        )

        val track = TrackMetadata(title = "Refresh Song", artist = "Artist", durationSec = 0)
        val initial = repo.getOrFetchLyrics(track, providerPreference = LyricsProviderPreference.AUTO).getOrThrow()
        assertEquals("KuGou", initial.source)
        assertTrue(repo.getTrackedAutoProvidersForKey(track.identityKey).contains("lrclib"))

        lrcLibShouldSucceed = true
        callOrder.clear()
        val refreshed = repo.getOrFetchLyrics(
            track = track,
            forceNetwork = true,
            providerPreference = LyricsProviderPreference.AUTO
        ).getOrThrow()

        assertEquals("LRCLIB", refreshed.source)
        assertEquals(listOf("LRCLIB"), callOrder)
        assertFalse(repo.getTrackedAutoProvidersForKey(track.identityKey).contains("lrclib"))
    }

    @Test
    fun `concurrent access does not corrupt tracking state or exceed bound`() = runBlocking {
        val dao = ThreadSafeLyricsDao()
        val callOrder = CopyOnWriteArrayList<String>()
        val repo = CompositeLyricsRepository(
            lyricsDao = dao,
            historyDao = NoOpHistoryDao(),
            providers = listOf(
                fakeProvider("LRCLIB", callOrder, shouldSucceed = false),
                fakeProvider("KuGou", callOrder, shouldSucceed = true)
            )
        )
        repo.maxTriedAutoProviderEntries = 8

        val jobs = (1..40).map { idx ->
            async(Dispatchers.Default) {
                val track = TrackMetadata(
                    title = "Concurrent Track ${idx % 20}",
                    artist = "Artist",
                    durationSec = 0
                )
                repo.getOrFetchLyrics(
                    track = track,
                    forceNetwork = (idx % 7 == 0),
                    providerPreference = LyricsProviderPreference.AUTO
                )
            }
        }
        val results = jobs.awaitAll()
        assertTrue(results.all { it.isSuccess })
        assertTrue(
            "Concurrent tracking count (${repo.getTriedAutoProvidersCount()}) must stay within bound 8",
            repo.getTriedAutoProvidersCount() <= 8
        )
    }

    private fun fakeProvider(
        providerName: String,
        callOrder: MutableList<String>,
        shouldSucceed: Boolean
    ): LyricsProvider = object : LyricsProvider {
        override val name: String = providerName
        override suspend fun fetchLyrics(title: String, artist: String, durationSec: Int?): Result<ParsedLyrics> {
            callOrder.add(providerName)
            if (!shouldSucceed) {
                return Result.failure(NoSuchElementException("$providerName failed"))
            }
            val lines = listOf(
                LyricLine(1000L, "Line from $providerName 1"),
                LyricLine(4000L, "Line from $providerName 2")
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

    private class ThreadSafeLyricsDao : LyricsDao {
        private val map = ConcurrentHashMap<String, LyricsEntity>()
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
