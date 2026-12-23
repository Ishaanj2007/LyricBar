package com.example.domain.provider

import com.example.data.local.dao.LyricsDao
import com.example.data.local.dao.SongHistoryDao
import com.example.data.local.entity.LyricsEntity
import com.example.data.local.entity.SongHistoryEntity
import com.example.data.model.LyricLine
import com.example.data.model.ParsedLyrics
import com.example.data.model.TrackMetadata
import com.example.data.preferences.LyricsProviderPreference
import com.example.data.preferences.UserPreferencesRepository
import com.example.data.repository.CompositeLyricsRepository
import com.example.ui.screens.resolveNowPlayingSourceBadge
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.SocketTimeoutException
import java.util.concurrent.atomic.AtomicInteger

class LastWaveProviderTest {

    private fun clientWithHandler(handler: (Request) -> Response): OkHttpClient {
        return OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain -> handler(chain.request()) })
            .build()
    }

    private fun jsonResponse(
        request: Request,
        code: Int,
        body: String,
        headers: Map<String, String> = emptyMap()
    ): Response {
        val builder = Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message(if (code in 200..299) "OK" else "Error")
            .body(body.toResponseBody("application/json".toMediaType()))
        headers.forEach { (k, v) -> builder.header(k, v) }
        return builder.build()
    }

    private fun validCompatJson(
        syncedLyrics: String? = "[00:13.12]Yeah\n[00:27.17]I've been tryna call",
        plainLyrics: String? = "Yeah\nI've been tryna call",
        instrumental: Boolean = false
    ): String {
        val syncedJson = if (syncedLyrics == null) "null" else "\"${syncedLyrics.replace("\n", "\\n")}\""
        val plainJson = if (plainLyrics == null) "null" else "\"${plainLyrics.replace("\n", "\\n")}\""
        return """
            {
              "id": 390,
              "name": "Blinding Lights",
              "trackName": "Blinding Lights",
              "artistName": "The Weeknd",
              "albumName": "After Hours",
              "duration": 200.0,
              "instrumental": $instrumental,
              "plainLyrics": $plainJson,
              "syncedLyrics": $syncedJson
            }
        """.trimIndent()
    }

    @Test
    fun `valid synced LRC response sends User-Agent, query params, and sets LastWave source attribution`() = runBlocking {
        var capturedRequest: Request? = null
        val client = clientWithHandler { req ->
            capturedRequest = req
            jsonResponse(req, 200, validCompatJson())
        }

        val provider = LastWaveProvider(client)
        val result = provider.fetchLyrics("Blinding Lights", "The Weeknd", 200)

        assertTrue(result.isSuccess)
        val lyrics = result.getOrThrow()
        assertEquals("LastWave", lyrics.source)
        assertEquals("LastWave", lyrics.displaySource)
        assertEquals("LastWave", resolveNowPlayingSourceBadge(lyrics, lyrics.hasValidLyrics))
        assertEquals("https://clashgram.org", lyrics.attribution?.songUrl)
        assertTrue(lyrics.isSynced)
        assertFalse(lyrics.isWordSynced)
        assertEquals(2, lyrics.lines.size)
        assertEquals("Yeah", lyrics.lines[0].text)
        assertEquals(13_120L, lyrics.lines[0].timeMs)

        val req = capturedRequest!!
        assertEquals("/api/get", req.url.encodedPath)
        assertEquals("Blinding Lights", req.url.queryParameter("track_name"))
        assertEquals("The Weeknd", req.url.queryParameter("artist_name"))
        assertEquals("200", req.url.queryParameter("duration"))
        assertTrue(req.header("User-Agent")?.startsWith("LyricBar/") == true)
        assertEquals("application/json", req.header("Accept"))
    }

    @Test
    fun `null, empty, plain-only, and instrumental responses are rejected`() = runBlocking {
        val cases = listOf(
            validCompatJson(syncedLyrics = null, plainLyrics = "Plain only"),
            validCompatJson(syncedLyrics = "   ", plainLyrics = "Plain only"),
            validCompatJson(syncedLyrics = "null", plainLyrics = "Plain only"),
            validCompatJson(syncedLyrics = "[00:10.00]Line", instrumental = true)
        )

        for (body in cases) {
            val client = clientWithHandler { req -> jsonResponse(req, 200, body) }
            val result = LastWaveProvider(client).fetchLyrics("Song", "Artist", 180)
            assertTrue("Expected failure for body: $body", result.isFailure)
        }
    }

    @Test
    fun `malformed JSON, invalid LRC, and TTML payloads are rejected`() = runBlocking {
        val cases = listOf(
            "{not valid json",
            "[]",
            "",
            validCompatJson(syncedLyrics = "Just plain text without timestamps"),
            validCompatJson(
                syncedLyrics = "<tt xmlns=\"http://www.w3.org/ns/ttml\"><body><div><p begin=\"00:01.000\" end=\"00:02.000\">Hi</p></div></body></tt>"
            )
        )

        for (body in cases) {
            val client = clientWithHandler { req -> jsonResponse(req, 200, body) }
            val result = LastWaveProvider(client).fetchLyrics("Song", "Artist", 180)
            assertTrue("Expected failure for body: $body", result.isFailure)
        }
    }

    @Test
    fun `HTTP 404, 400, 500, and 429 fail cleanly with single request and no automatic retry loop`() = runBlocking {
        val statusCodes = listOf(404, 400, 500, 429)
        for (code in statusCodes) {
            val attempts = AtomicInteger(0)
            val client = clientWithHandler { req ->
                attempts.incrementAndGet()
                val headers = if (code == 429) mapOf("Retry-After" to "17") else emptyMap()
                jsonResponse(req, code, """{"error":"err","status":$code}""", headers)
            }

            val result = LastWaveProvider(client).fetchLyrics("Song", "Artist", 180)
            assertTrue("Expected failure for HTTP $code", result.isFailure)
            assertEquals("Must not auto-retry HTTP $code", 1, attempts.get())

            if (code == 429) {
                val err = result.exceptionOrNull()
                assertTrue(err is LastWaveRateLimitedException)
                assertEquals(17_000L, (err as LastWaveRateLimitedException).retryAfterMs)
                assertTrue(CompositeLyricsRepository.isTransientNetworkFailure(err))
            }
            if (code == 404) {
                assertTrue(result.exceptionOrNull() is NoSuchElementException)
            }
        }
    }

    @Test
    fun `Retry-After parser supports delay-seconds, HTTP-date, and rejects invalid values`() {
        val nowMs = 1_700_000_000_000L // Tue, 14 Nov 2023 22:13:20 GMT
        assertEquals(42_000L, LastWaveProvider.parseRetryAfterMs("42", nowMs))
        assertEquals(0L, LastWaveProvider.parseRetryAfterMs("0", nowMs))
        assertEquals(10_000L, LastWaveProvider.parseRetryAfterMs("Tue, 14 Nov 2023 22:13:30 GMT", nowMs))
        assertEquals(0L, LastWaveProvider.parseRetryAfterMs("Tue, 14 Nov 2023 22:13:00 GMT", nowMs))
        assertNull(LastWaveProvider.parseRetryAfterMs("-5", nowMs))
        assertNull(LastWaveProvider.parseRetryAfterMs("not-a-date", nowMs))
        assertNull(LastWaveProvider.parseRetryAfterMs("   ", nowMs))
        assertNull(LastWaveProvider.parseRetryAfterMs(null, nowMs))
    }

    @Test
    fun `timeout and network exceptions fail cleanly without crashing`() = runBlocking {
        val timeoutClient = clientWithHandler { throw SocketTimeoutException("read timed out") }
        val timeoutRes = LastWaveProvider(timeoutClient).fetchLyrics("Song", "Artist", 180)
        assertTrue(timeoutRes.isFailure)
        assertTrue(timeoutRes.exceptionOrNull() is SocketTimeoutException)

        val ioClient = clientWithHandler { throw IOException("network unreachable") }
        val ioRes = LastWaveProvider(ioClient).fetchLyrics("Song", "Artist", 180)
        assertTrue(ioRes.isFailure)
    }

    @Test
    fun `coroutine cancellation propagates instead of returning Result failure`() = runBlocking {
        var threwCancellation = false
        val client = clientWithHandler { req ->
            Thread.sleep(200)
            jsonResponse(req, 200, validCompatJson())
        }
        val job: Job = launch {
            try {
                LastWaveProvider(client).fetchLyrics("Song", "Artist", 180)
            } catch (_: CancellationException) {
                threwCancellation = true
            }
        }
        kotlinx.coroutines.delay(25)
        job.cancel()
        job.join()
        assertTrue("Expected CancellationException propagation", threwCancellation)
    }

    @Test
    fun `sequential pipeline falls back past LastWave failure and stops before LastWave when earlier wins`() = runBlocking {
        val track = TrackMetadata(
            title = "Test Track",
            artist = "Test Artist",
            album = "Test Album",
            durationSec = 180
        )
        fun synced(source: String) = ParsedLyrics(
            title = track.title,
            artist = track.artist,
            isSynced = true,
            lines = listOf(
                LyricLine(timeMs = 1_000L, text = "First line"),
                LyricLine(timeMs = 5_000L, text = "Second line")
            ),
            plainText = "First line\nSecond line",
            rawContent = "[00:01.00]First line\n[00:05.00]Second line",
            source = source
        )

        // Scenario 1: Earlier provider wins -> LastWave is NOT called
        val calls1 = mutableListOf<String>()
        val repo1 = CompositeLyricsRepository(
            lyricsDao = EmptyLyricsDao(),
            historyDao = NoOpHistoryDao(),
            providers = listOf(
                object : LyricsProvider {
                    override val name = "LRCLIB"
                    override suspend fun fetchLyrics(title: String, artist: String, durationSec: Int?): Result<ParsedLyrics> {
                        calls1.add(name)
                        return Result.success(synced(name))
                    }
                },
                object : LyricsProvider {
                    override val name = "LastWave"
                    override suspend fun fetchLyrics(title: String, artist: String, durationSec: Int?): Result<ParsedLyrics> {
                        calls1.add(name)
                        return Result.success(synced(name))
                    }
                }
            )
        )
        val res1 = repo1.getOrFetchLyrics(track, providerPreference = LyricsProviderPreference.AUTO)
        assertTrue(res1.isSuccess)
        assertEquals("LRCLIB", res1.getOrNull()?.displaySource)
        assertEquals(listOf("LRCLIB"), calls1)

        // Scenario 2: LastWave fails -> next provider runs and wins
        val calls2 = mutableListOf<String>()
        val repo2 = CompositeLyricsRepository(
            lyricsDao = EmptyLyricsDao(),
            historyDao = NoOpHistoryDao(),
            providers = listOf(
                object : LyricsProvider {
                    override val name = "LastWave"
                    override suspend fun fetchLyrics(title: String, artist: String, durationSec: Int?): Result<ParsedLyrics> {
                        calls2.add(name)
                        return Result.failure(LastWaveRateLimitedException(retryAfterMs = 10_000L))
                    }
                },
                object : LyricsProvider {
                    override val name = "LyricsPlus"
                    override suspend fun fetchLyrics(title: String, artist: String, durationSec: Int?): Result<ParsedLyrics> {
                        calls2.add(name)
                        return Result.success(synced(name))
                    }
                }
            )
        )
        val res2 = repo2.getOrFetchLyrics(track, providerPreference = LyricsProviderPreference.AUTO)
        assertTrue(res2.isSuccess)
        assertEquals("LyricsPlus", res2.getOrNull()?.displaySource)
        assertEquals(listOf("LastWave", "LyricsPlus"), calls2)

        // Scenario 3: Manual retry (forceNetwork = true) bypasses cooldown and re-queries LastWave
        val res3 = repo2.getOrFetchLyrics(
            track = track,
            forceNetwork = true,
            providerPreference = LyricsProviderPreference.AUTO
        )
        assertTrue(res3.isSuccess)
        assertEquals(listOf("LastWave", "LyricsPlus", "LastWave", "LyricsPlus"), calls2)
    }

    @Test
    fun `source badge shows LastWave only when LastWave supplied lyrics`() {
        val lastWaveLyrics = ParsedLyrics(
            title = "Song",
            artist = "Artist",
            isSynced = true,
            lines = listOf(LyricLine(1_000L, "Hello")),
            plainText = "Hello",
            rawContent = "[00:01.00]Hello",
            source = "LastWave"
        )
        val lrclibLyrics = lastWaveLyrics.copy(source = "LRCLIB")
        assertEquals("LastWave", resolveNowPlayingSourceBadge(lastWaveLyrics, true))
        assertEquals("LRCLIB", resolveNowPlayingSourceBadge(lrclibLyrics, true))
        assertNull(resolveNowPlayingSourceBadge(lastWaveLyrics, false))
    }

    @Test
    fun `oversized response fails safely without breaking AUTO fallback`() = runBlocking {
        val oversized = "x".repeat((BoundedResponseReader.MAX_LYRICS_RESPONSE_BYTES + 1L).toInt())
        val client = clientWithHandler { req ->
            jsonResponse(req, 200, oversized)
        }
        val provider = LastWaveProvider(client)
        val result = provider.fetchLyrics("Big Song", "Artist", 180)

        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull() is ResponseTooLargeException)
    }

    private class EmptyLyricsDao : LyricsDao {
        private val map = linkedMapOf<String, LyricsEntity>()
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
}
