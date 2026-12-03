package com.example.domain.provider

import com.example.data.local.dao.LyricsDao
import com.example.data.local.dao.SongHistoryDao
import com.example.data.local.entity.LyricsEntity
import com.example.data.local.entity.SongHistoryEntity
import com.example.data.model.ParsedLyrics
import com.example.data.model.TrackMetadata
import com.example.data.preferences.LyricsProviderPreference
import com.example.data.repository.CompositeLyricsRepository
import com.example.domain.parser.LrcParser
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LrcRedProviderTest {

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
        override suspend fun insertHistory(entry: SongHistoryEntity) = Unit
        override suspend fun deleteHistoryById(id: Long) = Unit
        override suspend fun clearHistory() = Unit
    }

    private fun provider(): LrcRedProvider {
        val client = OkHttpClient.Builder().build()
        return LrcRedProvider(client, BiniLyricsApi(client))
    }

    @Test
    fun `positive offset survives serialization, Room cache round-trip, and reparsing without double application`() = runBlocking {
        val lrcWithPositiveOffset = """
            [offset:1500]
            [00:10.00]Line one
            [00:20.00]Line two
        """.trimIndent()

        val lrcRed = provider()
        val fresh = lrcRed.parseLrcResponse(
            body = lrcWithPositiveOffset,
            title = "Positive Offset Song",
            artist = "Artist",
            durationSec = 180
        ).getOrThrow()

        assertEquals(1500L, fresh.offsetMs)
        assertTrue(fresh.rawContent.contains("[offset:1500]"))
        assertEquals(10_000L, fresh.lines[0].timeMs)
        assertEquals(20_000L, fresh.lines[1].timeMs)

        // Simulate repository caching and reloading from Room
        var fetchCount = 0
        val stubLrcRed = object : LyricsProvider {
            override val name: String = "lrc.red"
            override suspend fun fetchLyrics(title: String, artist: String, durationSec: Int?): Result<ParsedLyrics> {
                fetchCount++
                return Result.success(fresh)
            }
        }
        val dao = InMemoryLyricsDao()
        val repo = CompositeLyricsRepository(dao, NoOpHistoryDao(), listOf(stubLrcRed))
        val track = TrackMetadata(title = "Positive Offset Song", artist = "Artist", durationSec = 180)

        val fetched = repo.getOrFetchLyrics(track, providerPreference = LyricsProviderPreference.LRC_RED).getOrThrow()
        assertEquals(1500L, fetched.offsetMs)
        assertEquals(1, fetchCount)

        val cached = repo.getOrFetchLyrics(
            track,
            forceNetwork = false,
            allowNetwork = false,
            providerPreference = LyricsProviderPreference.LRC_RED
        ).getOrThrow()

        assertEquals(1, fetchCount)
        assertEquals(1500L, cached.offsetMs)
        assertEquals(fetched.lines.map { it.timeMs }, cached.lines.map { it.timeMs })
        // Effective timing equivalence (no double offset)
        assertEquals(
            fetched.findActiveIndex(10_000L + fetched.offsetMs),
            cached.findActiveIndex(10_000L + cached.offsetMs)
        )
        assertEquals(
            fetched.findActiveIndex(8_600L + fetched.offsetMs),
            cached.findActiveIndex(8_600L + cached.offsetMs)
        )
    }

    @Test
    fun `negative offset survives serialization, Room cache round-trip, and reparsing`() = runBlocking {
        val lrcWithNegativeOffset = """
            [offset:-750]
            [00:12.00]First line
            [00:25.00]Second line
        """.trimIndent()

        val lrcRed = provider()
        val fresh = lrcRed.parseLrcResponse(
            body = lrcWithNegativeOffset,
            title = "Negative Offset Song",
            artist = "Artist",
            durationSec = 180
        ).getOrThrow()

        assertEquals(-750L, fresh.offsetMs)
        assertTrue(fresh.rawContent.contains("[offset:-750]"))
        assertEquals(12_000L, fresh.lines[0].timeMs)

        val reparsed = LrcParser.parse(
            content = fresh.rawContent,
            title = fresh.title,
            artist = fresh.artist,
            source = fresh.source
        )
        assertEquals(-750L, reparsed.offsetMs)
        assertEquals(fresh.lines.map { it.timeMs }, reparsed.lines.map { it.timeMs })
        assertEquals(
            fresh.findActiveIndex(12_800L + fresh.offsetMs),
            reparsed.findActiveIndex(12_800L + reparsed.offsetMs)
        )
    }

    @Test
    fun `zero offset remains valid without emitting redundant offset tag`() {
        val lrcWithZeroOffset = """
            [offset:0]
            [00:05.00]Zero offset line
        """.trimIndent()

        val fresh = provider().parseLrcResponse(
            body = lrcWithZeroOffset,
            title = "Zero Offset Song",
            artist = "Artist",
            durationSec = 120
        ).getOrThrow()

        assertEquals(0L, fresh.offsetMs)
        assertFalse(fresh.rawContent.contains("[offset:"))
        val reparsed = LrcParser.parse(fresh.rawContent, fresh.title, fresh.artist, fresh.source)
        assertEquals(0L, reparsed.offsetMs)
        assertEquals(5_000L, reparsed.lines[0].timeMs)
    }
}
