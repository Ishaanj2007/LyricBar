package com.example.domain.provider

import com.example.BuildConfig
import com.example.data.model.LyricsAttribution
import com.example.data.model.ParsedLyrics
import com.example.domain.parser.LrcParser
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.time.Instant
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Provider 3: LastWave Lyrics (`https://clashgram.org`) — Synchronized LRC lyrics provider.
 *
 * Verified against live `https://clashgram.org/api/get` and official server source
 * (`https://github.com/Clash-Projects/LastWaveLyricsAPI`, `crates/api-server/src/{routes,config,limit,error}.rs`
 * and `crates/shared/src/model.rs`):
 * - Endpoint: `GET /api/get` (no API key required for public reads).
 * - Query params: `track_name`, `artist_name`, optional `duration` (seconds).
 * - Server duration tolerance: `DURATION_TOLERANCE_SEC = 5.0` seconds (`config.rs`).
 * - Response JSON (`LrclibCompatResponse`, camelCase):
 *   `id` (Long), `name` (String), `trackName` (String), `artistName` (String),
 *   `albumName` (String), `duration` (Double, seconds), `instrumental` (Boolean),
 *   `plainLyrics` (String?), `syncedLyrics` (String?, standard `[MM:SS.CC]text` LRC).
 * - Not found: HTTP 404 `{"error":"Failed to find specified track","status":404}`.
 * - Rate limiting: 30 req / 60s per IP; HTTP 429 with JSON error and integer delay-seconds `Retry-After`.
 * - v2.8.0 scope: strictly LRC-only. Rejects null/empty `syncedLyrics`, plain lyrics, and TTML.
 *   No automatic retry loop is performed.
 */
class LastWaveProvider(
    private val client: OkHttpClient = defaultClient(),
    private val baseUrl: String = DEFAULT_BASE_URL
) : LyricsProvider {

    override val name: String = "LastWave"

    companion object {
        const val DEFAULT_BASE_URL = "https://clashgram.org"
        const val WEBSITE_URL = "https://clashgram.org"

        private val USER_AGENT: String =
            "LyricBar/${try { BuildConfig.VERSION_NAME } catch (_: Throwable) { "2.8.0" }} (Android)"

        private fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(6, TimeUnit.SECONDS)
            .build()

        /**
         * Parses an HTTP `Retry-After` header into milliseconds remaining.
         * Supports both delay-seconds (used by LastWave's Rust server) and IMF-fixdate HTTP-date
         * (RFC 9110) as a fallback for proxies/CDNs. Returns `null` when absent or malformed.
         */
        internal fun parseRetryAfterMs(
            headerValue: String?,
            nowEpochMs: Long = System.currentTimeMillis()
        ): Long? {
            val trimmed = headerValue?.trim()?.takeIf { it.isNotEmpty() } ?: return null
            trimmed.toLongOrNull()?.let { seconds ->
                if (seconds < 0L) return null
                return if (seconds > Long.MAX_VALUE / 1000L) Long.MAX_VALUE else seconds * 1000L
            }
            return try {
                val targetInstant = ZonedDateTime.parse(trimmed, DateTimeFormatter.RFC_1123_DATE_TIME)
                    .toInstant()
                val diffMs = targetInstant.toEpochMilli() - Instant.ofEpochMilli(nowEpochMs).toEpochMilli()
                diffMs.coerceAtLeast(0L)
            } catch (_: Exception) {
                null
            }
        }
    }

    override suspend fun fetchLyrics(
        title: String,
        artist: String,
        durationSec: Int?
    ): Result<ParsedLyrics> = withContext(Dispatchers.IO) {
        val cleanTitle = title.trim()
        val cleanArtist = artist.trim()
        if (cleanTitle.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("Track title is required for LastWave"))
        }

        try {
            val endpointBase = baseUrl.trimEnd('/')
            val urlBuilder = "$endpointBase/api/get".toHttpUrlOrNull()?.newBuilder()
                ?: return@withContext Result.failure(IllegalArgumentException("Invalid LastWave URL"))

            urlBuilder.addQueryParameter("track_name", cleanTitle)
            if (cleanArtist.isNotEmpty()) {
                urlBuilder.addQueryParameter("artist_name", cleanArtist)
            }
            if (durationSec != null && durationSec > 0) {
                urlBuilder.addQueryParameter("duration", durationSec.toString())
            }

            val request = Request.Builder()
                .url(urlBuilder.build())
                .header("User-Agent", USER_AGENT)
                .header("Accept", "application/json")
                .get()
                .build()

            val httpResult = client.newCall(request).awaitLastWaveResponse()
            when {
                httpResult.code == 429 -> {
                    return@withContext Result.failure(
                        LastWaveRateLimitedException(retryAfterMs = httpResult.retryAfterMs)
                    )
                }
                httpResult.code == 404 -> {
                    return@withContext Result.failure(
                        NoSuchElementException("Lyrics not found on LastWave")
                    )
                }
                httpResult.code in 500..599 -> {
                    return@withContext Result.failure(
                        IOException("LastWave returned HTTP ${httpResult.code}")
                    )
                }
                httpResult.code !in 200..299 -> {
                    return@withContext Result.failure(
                        IOException("LastWave returned HTTP ${httpResult.code}")
                    )
                }
            }

            parseCompatResponse(
                body = httpResult.body,
                fallbackTitle = cleanTitle,
                fallbackArtist = cleanArtist,
                requestedDurationSec = durationSec
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    internal fun parseCompatResponse(
        body: String,
        fallbackTitle: String,
        fallbackArtist: String,
        requestedDurationSec: Int?
    ): Result<ParsedLyrics> {
        val trimmedBody = body.trim()
        if (trimmedBody.isEmpty()) {
            return Result.failure(NoSuchElementException("Empty LastWave response"))
        }

        val root = try {
            JsonParser.parseString(trimmedBody)
        } catch (e: Exception) {
            return Result.failure(IllegalArgumentException("Malformed JSON from LastWave", e))
        }
        if (!root.isJsonObject) {
            return Result.failure(IllegalArgumentException("Unexpected JSON structure from LastWave"))
        }

        val json = root.asJsonObject
        if (json.has("instrumental") && !json.get("instrumental").isJsonNull &&
            runCatching { json.get("instrumental").asBoolean }.getOrDefault(false)
        ) {
            return Result.failure(NoSuchElementException("LastWave track is instrumental"))
        }

        val syncedLrc = json.optCleanString("syncedLyrics")
            ?: return Result.failure(NoSuchElementException("LastWave response has no synced LRC lyrics"))

        // v2.8.0 scope: strictly LRC-only. Reject TTML or non-timestamped text.
        if (LrcParser.isTtml(syncedLrc)) {
            return Result.failure(IllegalArgumentException("Unsupported TTML format from LastWave"))
        }
        if (!LrcParser.hasTimestampTags(syncedLrc)) {
            return Result.failure(IllegalArgumentException("Unsynchronized lyrics from LastWave rejected"))
        }

        val trackName = json.optCleanString("trackName") ?: fallbackTitle
        val artistName = json.optCleanString("artistName") ?: fallbackArtist

        val parsed = LrcParser.parse(
            content = syncedLrc,
            title = trackName,
            artist = artistName,
            source = name
        )
        if (!parsed.hasValidLyrics || !parsed.isSynced) {
            return Result.failure(NoSuchElementException("LastWave LRC contained no valid synchronized lines"))
        }
        if (!LyricsMatchingUtils.hasValidSyncedLines(parsed.lines, requestedDurationSec)) {
            return Result.failure(NoSuchElementException("LastWave LRC failed timestamp validation"))
        }

        val attribution = LyricsAttribution(
            sourceName = name,
            songUrl = WEBSITE_URL
        )
        return Result.success(parsed.copy(source = name, attribution = attribution))
    }

    private fun JsonObject.optCleanString(key: String): String? {
        if (!has(key)) return null
        val element = get(key) ?: return null
        if (element.isJsonNull || !element.isJsonPrimitive) return null
        val prim = element.asJsonPrimitive
        if (!prim.isString) return null
        val value = prim.asString.trim()
        return if (value.isEmpty() ||
            value.equals("null", ignoreCase = true) ||
            value.equals("undefined", ignoreCase = true)
        ) {
            null
        } else {
            value
        }
    }
}

class LastWaveRateLimitedException(
    val retryAfterMs: Long? = null
) : IOException(
    if (retryAfterMs != null && retryAfterMs > 0L) {
        val retryAfterSec = (retryAfterMs + 999L) / 1000L
        "LastWave rate limit exceeded (HTTP 429, Retry-After: ${retryAfterSec}s)"
    } else {
        "LastWave rate limit exceeded (HTTP 429)"
    }
)

private data class LastWaveHttpResult(
    val code: Int,
    val body: String,
    val retryAfterMs: Long?
)

private suspend fun Call.awaitLastWaveResponse(): LastWaveHttpResult =
    suspendCancellableCoroutine { cont ->
        val isResumed = AtomicBoolean(false)
        cont.invokeOnCancellation {
            try {
                cancel()
            } catch (_: Throwable) {
            }
        }
        enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (isResumed.compareAndSet(false, true) && cont.isActive) {
                    cont.resumeWithException(e)
                }
            }

            override fun onResponse(call: Call, response: Response) {
                var result: LastWaveHttpResult? = null
                var error: Throwable? = null
                response.use { resp ->
                    try {
                        val body = resp.body?.string().orEmpty()
                        val retryAfterMs = LastWaveProvider.parseRetryAfterMs(resp.header("Retry-After"))
                        result = LastWaveHttpResult(
                            code = resp.code,
                            body = body,
                            retryAfterMs = retryAfterMs
                        )
                    } catch (e: Throwable) {
                        error = e
                    }
                }
                if (isResumed.compareAndSet(false, true) && cont.isActive) {
                    val err = error
                    if (err != null) {
                        cont.resumeWithException(err)
                    } else {
                        cont.resume(result!!)
                    }
                }
            }
        })
    }
