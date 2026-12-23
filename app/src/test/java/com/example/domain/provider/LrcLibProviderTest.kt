package com.example.domain.provider

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class LrcLibProviderTest {

    private fun clientWithHandler(handler: (okhttp3.Request) -> Response): OkHttpClient {
        val interceptor = Interceptor { chain -> handler(chain.request()) }
        return OkHttpClient.Builder()
            .addInterceptor(interceptor)
            .build()
    }

    private fun jsonResponse(request: okhttp3.Request, code: Int, body: String): Response {
        return Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message(if (code in 200..299) "OK" else "Error")
            .body(body.toResponseBody("application/json".toMediaType()))
            .build()
    }

    @Test
    fun `api_get synchronized lyrics are returned immediately without calling api_search`() = runBlocking {
        val requestedPaths = mutableListOf<String>()
        val client = clientWithHandler { req ->
            requestedPaths.add(req.url.encodedPath)
            jsonResponse(
                req,
                200,
                """
                {
                  "trackName": "Blinding Lights",
                  "artistName": "The Weeknd",
                  "duration": 200,
                  "syncedLyrics": "[00:01.00]Yeah\n[00:05.00]I've been tryna call",
                  "plainLyrics": "Yeah\nI've been tryna call"
                }
                """.trimIndent()
            )
        }

        val provider = LrcLibProvider(client)
        val result = provider.fetchLyrics("Blinding Lights", "The Weeknd", 200)

        assertTrue(result.isSuccess)
        val lyrics = result.getOrThrow()
        assertTrue(lyrics.isSynced)
        assertEquals("LRCLIB", lyrics.source)
        assertEquals(listOf("/api/get"), requestedPaths)
    }

    @Test
    fun `api_get plain lyrics triggers api_search and returns matching synchronized lyrics`() = runBlocking {
        val requestedPaths = mutableListOf<String>()
        val client = clientWithHandler { req ->
            requestedPaths.add(req.url.encodedPath)
            when (req.url.encodedPath) {
                "/api/get" -> jsonResponse(
                    req,
                    200,
                    """
                    {
                      "trackName": "Starboy",
                      "artistName": "The Weeknd",
                      "duration": 230,
                      "syncedLyrics": null,
                      "plainLyrics": "I'm tryna put you in the worst mood"
                    }
                    """.trimIndent()
                )
                "/api/search" -> jsonResponse(
                    req,
                    200,
                    """
                    [
                      {
                        "trackName": "Starboy",
                        "artistName": "The Weeknd",
                        "duration": 230,
                        "syncedLyrics": "[00:10.00]I'm tryna put you in the worst mood"
                      }
                    ]
                    """.trimIndent()
                )
                else -> jsonResponse(req, 404, "")
            }
        }

        val provider = LrcLibProvider(client)
        val result = provider.fetchLyrics("Starboy", "The Weeknd", 230)

        assertTrue(result.isSuccess)
        val lyrics = result.getOrThrow()
        assertTrue(lyrics.isSynced)
        assertEquals("LRCLIB", lyrics.source)
        assertEquals(listOf("/api/get", "/api/search"), requestedPaths)
    }

    @Test
    fun `api_get plain lyrics remain available when api_search fails or has no matching synced result`() = runBlocking {
        // Case 1: /api/search fails with HTTP 500
        val serverErrorClient = clientWithHandler { req ->
            when (req.url.encodedPath) {
                "/api/get" -> jsonResponse(
                    req,
                    200,
                    """{"trackName":"Skyfall","artistName":"Adele","duration":286,"plainLyrics":"This is the end"}"""
                )
                "/api/search" -> jsonResponse(req, 500, "Server error")
                else -> jsonResponse(req, 404, "")
            }
        }
        val provider1 = LrcLibProvider(serverErrorClient)
        val res1 = provider1.fetchLyrics("Skyfall", "Adele", 286)
        assertTrue(res1.isSuccess)
        assertEquals("LRCLIB (Plain)", res1.getOrThrow().source)

        // Case 2: /api/search throws IOException
        val ioErrorClient = clientWithHandler { req ->
            when (req.url.encodedPath) {
                "/api/get" -> jsonResponse(
                    req,
                    200,
                    """{"trackName":"Skyfall","artistName":"Adele","duration":286,"plainLyrics":"This is the end"}"""
                )
                "/api/search" -> throw IOException("Timeout")
                else -> jsonResponse(req, 404, "")
            }
        }
        val provider2 = LrcLibProvider(ioErrorClient)
        val res2 = provider2.fetchLyrics("Skyfall", "Adele", 286)
        assertTrue(res2.isSuccess)
        assertEquals("LRCLIB (Plain)", res2.getOrThrow().source)

        // Case 3: /api/search returns only a mismatched artist's synced lyrics
        val mismatchClient = clientWithHandler { req ->
            when (req.url.encodedPath) {
                "/api/get" -> jsonResponse(
                    req,
                    200,
                    """{"trackName":"Skyfall","artistName":"Adele","duration":286,"plainLyrics":"This is the end"}"""
                )
                "/api/search" -> jsonResponse(
                    req,
                    200,
                    """[{"trackName":"Skyfall","artistName":"Wrong Artist","duration":286,"syncedLyrics":"[00:05.00]Wrong"}]"""
                )
                else -> jsonResponse(req, 404, "")
            }
        }
        val provider3 = LrcLibProvider(mismatchClient)
        val res3 = provider3.fetchLyrics("Skyfall", "Adele", 286)
        assertTrue(res3.isSuccess)
        assertEquals("LRCLIB (Plain)", res3.getOrThrow().source)
    }

    @Test
    fun `search rejects wrong artist, duration mismatch, and version mismatch, and picks best later candidate`() = runBlocking {
        val client = clientWithHandler { req ->
            when (req.url.encodedPath) {
                "/api/get" -> jsonResponse(req, 404, "")
                "/api/search" -> jsonResponse(
                    req,
                    200,
                    """
                    [
                      {
                        "trackName": "Midnight City",
                        "artistName": "Cover Band",
                        "duration": 243,
                        "syncedLyrics": "[00:05.00]Wrong artist"
                      },
                      {
                        "trackName": "Midnight City (Live)",
                        "artistName": "M83",
                        "duration": 243,
                        "syncedLyrics": "[00:05.00]Live version"
                      },
                      {
                        "trackName": "Midnight City (Remix)",
                        "artistName": "M83",
                        "duration": 243,
                        "syncedLyrics": "[00:05.00]Remix version"
                      },
                      {
                        "trackName": "Midnight City",
                        "artistName": "M83",
                        "duration": 360,
                        "syncedLyrics": "[00:05.00]Way too long"
                      },
                      {
                        "trackName": "midnight city!",
                        "artistName": "m83",
                        "duration": 255,
                        "syncedLyrics": "[00:05.00]Weaker duration match"
                      },
                      {
                        "trackName": "Midnight City",
                        "artistName": "M83",
                        "duration": 243,
                        "syncedLyrics": "[00:05.00]Exact studio match"
                      }
                    ]
                    """.trimIndent()
                )
                else -> jsonResponse(req, 404, "")
            }
        }

        val provider = LrcLibProvider(client)
        val result = provider.fetchLyrics("Midnight City", "M83", 243)

        assertTrue(result.isSuccess)
        val lyrics = result.getOrThrow()
        assertEquals("Exact studio match", lyrics.lines.first().text)
    }

    @Test
    fun `search tolerates harmless punctuation differences and handles malformed metadata safely`() = runBlocking {
        val client = clientWithHandler { req ->
            when (req.url.encodedPath) {
                "/api/get" -> jsonResponse(req, 404, "")
                "/api/search" -> jsonResponse(
                    req,
                    200,
                    """
                    [
                      {
                        "trackName": null,
                        "artistName": "",
                        "duration": "bad",
                        "syncedLyrics": "[00:05.00]Missing metadata"
                      },
                      {
                        "trackName": "Don't Stop Me Now",
                        "artistName": "QUEEN",
                        "duration": 209.4,
                        "syncedLyrics": "[00:05.00]Tonight I'm gonna have myself"
                      }
                    ]
                    """.trimIndent()
                )
                else -> jsonResponse(req, 404, "")
            }
        }

        val provider = LrcLibProvider(client)
        val result = provider.fetchLyrics("Dont Stop Me Now", "Queen", 209)

        assertTrue(result.isSuccess)
        assertEquals("Tonight I'm gonna have myself", result.getOrThrow().lines.first().text)
    }

    @Test
    fun `coroutine cancellation propagates instead of being swallowed`() = runBlocking {
        val started = kotlinx.coroutines.CompletableDeferred<Unit>()
        val client = clientWithHandler { req ->
            started.complete(Unit)
            Thread.sleep(2_000)
            jsonResponse(req, 404, "")
        }
        val provider = LrcLibProvider(client)
        var caughtCancellation = false
        val job: Job = launch(kotlinx.coroutines.Dispatchers.IO) {
            try {
                provider.fetchLyrics("Song", "Artist", 180)
            } catch (_: CancellationException) {
                caughtCancellation = true
            }
        }
        started.await()
        job.cancel()
        job.join()
        assertTrue(caughtCancellation)
    }

    @Test
    fun `oversized response fails safely with ResponseTooLargeException`() = runBlocking {
        val oversized = "a".repeat((BoundedResponseReader.MAX_LYRICS_RESPONSE_BYTES + 1L).toInt())
        val client = clientWithHandler { req ->
            jsonResponse(req, 200, oversized)
        }
        val provider = LrcLibProvider(client)
        val result = provider.fetchLyrics("Big Song", "Artist", 180)

        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull() is ResponseTooLargeException)
    }
}
