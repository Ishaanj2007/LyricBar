package com.example.domain.provider

import com.example.data.local.dao.LyricsDao
import com.example.data.local.dao.SongHistoryDao
import com.example.data.local.entity.LyricsEntity
import com.example.data.local.entity.SongHistoryEntity
import com.example.data.model.TrackMetadata
import com.example.data.preferences.LyricsProviderPreference
import com.example.data.repository.CompositeLyricsRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.atomic.AtomicInteger

class ProviderCooldownAndExceptionTest {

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

    private fun failingClient(throwableFactory: () -> IOException): OkHttpClient {
        return OkHttpClient.Builder()
            .addInterceptor(Interceptor { throw throwableFactory() })
            .build()
    }

    private fun delayedClient(started: CompletableDeferred<Unit>): OkHttpClient {
        return OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                started.complete(Unit)
                Thread.sleep(2_000)
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(404)
                    .message("Not Found")
                    .body("".toResponseBody("application/json".toMediaType()))
                    .build()
            })
            .build()
    }

    @Test
    fun `Lyrica, LiriQo, and Unison preserve SocketTimeoutException, UnknownHostException, ConnectException, and generic IOException`() = runBlocking {
        val exceptions = listOf(
            { SocketTimeoutException("Read timed out") },
            { UnknownHostException("Unable to resolve host") },
            { ConnectException("Connection refused") },
            { IOException("Generic non-transient failure") }
        )

        for (factory in exceptions) {
            val expectedClass = factory()::class.java
            val lyrica = LyricaProvider(failingClient(factory))
            val liriQo = LiriQoProvider(failingClient(factory))
            val unison = UnisonProvider(failingClient(factory))

            val r1 = lyrica.fetchLyrics("Song", "Artist", 180)
            val r2 = liriQo.fetchLyrics("Song", "Artist", 180)
            val r3 = unison.fetchLyrics("Song", "Artist", 180)

            assertTrue(r1.isFailure)
            assertTrue(r2.isFailure)
            assertTrue(r3.isFailure)
            assertEquals(expectedClass, r1.exceptionOrNull()!!::class.java)
            assertEquals(expectedClass, r2.exceptionOrNull()!!::class.java)
            assertEquals(expectedClass, r3.exceptionOrNull()!!::class.java)
        }
    }

    @Test
    fun `transient network failures from all three providers activate 30s cooldown, skip retries, and recover after expiry`() = runBlocking {
        val lyricaCalls = AtomicInteger(0)
        val liriQoCalls = AtomicInteger(0)
        val unisonCalls = AtomicInteger(0)

        val lyrica = LyricaProvider(OkHttpClient.Builder().addInterceptor(Interceptor {
            lyricaCalls.incrementAndGet()
            throw SocketTimeoutException("Lyrica timed out")
        }).build())
        val liriQo = LiriQoProvider(OkHttpClient.Builder().addInterceptor(Interceptor {
            liriQoCalls.incrementAndGet()
            throw UnknownHostException("LiriQo DNS failed")
        }).build())
        val unison = UnisonProvider(OkHttpClient.Builder().addInterceptor(Interceptor {
            unisonCalls.incrementAndGet()
            throw ConnectException("Unison connection refused")
        }).build())

        val repo = CompositeLyricsRepository(
            lyricsDao = InMemoryLyricsDao(),
            historyDao = NoOpHistoryDao(),
            providers = listOf(lyrica, liriQo, unison)
        )
        val track = TrackMetadata(title = "Cooldown Song", artist = "Artist", durationSec = 200)
        val order = listOf(
            LyricsProviderPreference.LYRICA,
            LyricsProviderPreference.LIRIQO,
            LyricsProviderPreference.UNISON
        )

        // 1. First fetch invokes each provider once and records transient cooldowns for all three
        val first = repo.getOrFetchLyrics(track, providerPreference = LyricsProviderPreference.AUTO, providerOrder = order)
        assertTrue(first.isFailure)
        assertEquals(1, lyricaCalls.get())
        assertEquals(1, liriQoCalls.get())
        assertEquals(1, unisonCalls.get())
        assertTrue(repo.isProviderInCooldown("Lyrica"))
        assertTrue(repo.isProviderInCooldown("LiriQo"))
        assertTrue(repo.isProviderInCooldown("Unison"))

        // 2. Immediate second fetch skips all three providers due to active cooldown
        val second = repo.getOrFetchLyrics(track, providerPreference = LyricsProviderPreference.AUTO, providerOrder = order)
        assertTrue(second.isFailure)
        assertEquals(1, lyricaCalls.get())
        assertEquals(1, liriQoCalls.get())
        assertEquals(1, unisonCalls.get())

        // 3. After cooldown expiry (30s+), providers are no longer in cooldown and can be retried
        val afterExpiryMs = System.currentTimeMillis() + CompositeLyricsRepository.DEFAULT_COOLDOWN_DURATION_MS + 1_000L
        assertFalse(repo.isProviderInCooldown("Lyrica", currentTimeMs = afterExpiryMs))
        assertFalse(repo.isProviderInCooldown("LiriQo", currentTimeMs = afterExpiryMs))
        assertFalse(repo.isProviderInCooldown("Unison", currentTimeMs = afterExpiryMs))

        val third = repo.getOrFetchLyrics(track, providerPreference = LyricsProviderPreference.AUTO, providerOrder = order)
        assertTrue(third.isFailure)
        assertEquals(2, lyricaCalls.get())
        assertEquals(2, liriQoCalls.get())
        assertEquals(2, unisonCalls.get())
    }

    @Test
    fun `generic non-transient IOException does not activate provider cooldown`() = runBlocking {
        val calls = AtomicInteger(0)
        val lyrica = LyricaProvider(OkHttpClient.Builder().addInterceptor(Interceptor {
            calls.incrementAndGet()
            throw IOException("Generic non-transient error")
        }).build())

        val repo = CompositeLyricsRepository(
            lyricsDao = InMemoryLyricsDao(),
            historyDao = NoOpHistoryDao(),
            providers = listOf(lyrica)
        )
        val track = TrackMetadata(title = "NonTransient Song", artist = "Artist", durationSec = 200)

        repo.getOrFetchLyrics(track, providerPreference = LyricsProviderPreference.AUTO)
        assertFalse("Generic IOException must not trigger cooldown", repo.isProviderInCooldown("Lyrica"))

        repo.getOrFetchLyrics(track, providerPreference = LyricsProviderPreference.AUTO)
        assertEquals(2, calls.get())
    }

    @Test
    fun `coroutine cancellation propagates and does not activate provider cooldown`() = runBlocking {
        val providers = listOf(
            "Lyrica" to { client: OkHttpClient -> LyricaProvider(client) },
            "LiriQo" to { client: OkHttpClient -> LiriQoProvider(client) },
            "Unison" to { client: OkHttpClient -> UnisonProvider(client) }
        )

        for ((name, factory) in providers) {
            val started = CompletableDeferred<Unit>()
            val provider = factory(delayedClient(started))
            val repo = CompositeLyricsRepository(
                lyricsDao = InMemoryLyricsDao(),
                historyDao = NoOpHistoryDao(),
                providers = listOf(provider)
            )
            val track = TrackMetadata(title = "Cancelled Song", artist = "Artist", durationSec = 200)
            var caughtCancellation = false
            val job: Job = launch(Dispatchers.IO) {
                try {
                    repo.getOrFetchLyrics(track, providerPreference = LyricsProviderPreference.AUTO)
                } catch (_: CancellationException) {
                    caughtCancellation = true
                }
            }
            started.await()
            job.cancel()
            job.join()

            assertTrue("$name cancellation must propagate", caughtCancellation)
            assertFalse("$name cancellation must not activate cooldown", repo.isProviderInCooldown(name))
        }
    }
}
