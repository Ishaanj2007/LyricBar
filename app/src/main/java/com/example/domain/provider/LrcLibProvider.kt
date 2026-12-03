package com.example.domain.provider

import com.example.BuildConfig
import com.example.data.model.ParsedLyrics
import com.example.domain.parser.LrcParser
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
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.abs
import kotlin.math.roundToInt

class LrcLibProvider(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .build()
) : LyricsProvider {

    override val name: String = "LRCLIB"

    companion object {
        // MIN-04: Dynamically format User-Agent using BuildConfig.VERSION_NAME rather than stale hardcoded version
        private val USER_AGENT: String = "LyricBar/${try { BuildConfig.VERSION_NAME } catch (_: Throwable) { "2.6.1" }} (Android)"
        private const val SEARCH_RESULT_LIMIT = 6
        private const val MIN_DURATION_TOLERANCE_SEC = 20
        private const val MAX_DURATION_TOLERANCE_SEC = 30

        internal fun isAcceptableCandidate(
            requestedTitle: String,
            requestedArtist: String,
            requestedDurationSec: Int?,
            candTitle: String?,
            candArtist: String?,
            candDurationSec: Int?
        ): Boolean {
            if (candTitle.isNullOrBlank()) return false
            if (!LyricsMatchingUtils.sameVersion(requestedTitle, candTitle)) return false

            val cleanReqTitle = LyricsMatchingUtils.cleanTrackTitle(requestedTitle)
            val cleanCandTitle = LyricsMatchingUtils.cleanTrackTitle(candTitle)
            val cleanCandArtist = LyricsMatchingUtils.cleanArtistName(candArtist.orEmpty())
            val candNoPrefix = LyricsMatchingUtils.stripLeadingArtistPrefix(cleanCandTitle, cleanCandArtist)
            val titleMatched = LyricsMatchingUtils.titlesMatch(cleanReqTitle, cleanCandTitle) ||
                LyricsMatchingUtils.titlesMatch(cleanReqTitle, candNoPrefix)
            if (!titleMatched) return false

            if (requestedArtist.isNotBlank()) {
                if (candArtist.isNullOrBlank()) return false
                if (!LyricsMatchingUtils.artistMatches(requestedArtist, candArtist)) return false
            }

            if (requestedDurationSec != null && requestedDurationSec > 0 &&
                candDurationSec != null && candDurationSec > 0
            ) {
                val toleranceSec = (requestedDurationSec * 0.15)
                    .roundToInt()
                    .coerceIn(MIN_DURATION_TOLERANCE_SEC, MAX_DURATION_TOLERANCE_SEC)
                if (abs(requestedDurationSec - candDurationSec) > toleranceSec) {
                    return false
                }
            }
            return true
        }

        internal fun scoreCandidate(
            requestedTitle: String,
            requestedArtist: String,
            requestedDurationSec: Int?,
            candTitle: String,
            candArtist: String?,
            candDurationSec: Int?
        ): Int {
            var score = 0
            val reqTitleTrimmed = requestedTitle.trim()
            val candTitleTrimmed = candTitle.trim()
            if (reqTitleTrimmed.equals(candTitleTrimmed, ignoreCase = true)) {
                score += 40
            }
            val cleanReqTitle = LyricsMatchingUtils.cleanTrackTitle(reqTitleTrimmed)
            val cleanCandTitle = LyricsMatchingUtils.cleanTrackTitle(candTitleTrimmed)
            if (cleanReqTitle.isNotBlank() && cleanReqTitle.equals(cleanCandTitle, ignoreCase = true)) {
                score += 25
            }

            val reqArtistTrimmed = requestedArtist.trim()
            val candArtistTrimmed = candArtist?.trim().orEmpty()
            if (reqArtistTrimmed.isNotBlank() && candArtistTrimmed.isNotBlank()) {
                if (reqArtistTrimmed.equals(candArtistTrimmed, ignoreCase = true)) {
                    score += 40
                }
                val cleanReqArtist = LyricsMatchingUtils.cleanArtistName(reqArtistTrimmed)
                val cleanCandArtist = LyricsMatchingUtils.cleanArtistName(candArtistTrimmed)
                if (cleanReqArtist.isNotBlank() && cleanReqArtist.equals(cleanCandArtist, ignoreCase = true)) {
                    score += 25
                }
            }

            if (requestedDurationSec != null && requestedDurationSec > 0 &&
                candDurationSec != null && candDurationSec > 0
            ) {
                val delta = abs(requestedDurationSec - candDurationSec)
                score += (30 - delta).coerceAtLeast(0)
            }
            return score
        }
    }

    override suspend fun fetchLyrics(
        title: String,
        artist: String,
        durationSec: Int?
    ): Result<ParsedLyrics> = withContext(Dispatchers.IO) {
        try {
            val urlBuilder = "https://lrclib.net/api/get".toHttpUrlOrNull()?.newBuilder()
                ?: return@withContext Result.failure(IllegalArgumentException("Invalid LRCLIB URL"))

            urlBuilder.addQueryParameter("track_name", title.trim())
            urlBuilder.addQueryParameter("artist_name", artist.trim())
            if (durationSec != null && durationSec > 0) {
                urlBuilder.addQueryParameter("duration", durationSec.toString())
            }

            val request = Request.Builder()
                .url(urlBuilder.build())
                .header("User-Agent", USER_AGENT)
                .get()
                .build()

            val getResult = client.newCall(request).awaitLrcLibResponse()
            if (getResult.code == 429) {
                return@withContext Result.failure(IOException("LRCLIB rate limit exceeded (HTTP 429)"))
            }
            if (getResult.code in 500..599) {
                return@withContext Result.failure(IOException("LRCLIB returned HTTP ${getResult.code}"))
            }

            var getPlainFallback: ParsedLyrics? = null

            if (getResult.code in 200..299) {
                val bodyString = getResult.body
                if (bodyString.isNotBlank()) {
                    val root = runCatching { JsonParser.parseString(bodyString) }.getOrNull()
                    val json = if (root != null && root.isJsonObject) root.asJsonObject else null
                    if (json != null) {
                        val syncedLrc = json.optCleanLyricsString("syncedLyrics")
                        val plainLyrics = json.optCleanLyricsString("plainLyrics")
                        val rawTrackName = json.optCleanLyricsString("trackName")
                        val rawArtistName = json.optCleanLyricsString("artistName")
                        val candDurationSec = json.optDurationSec()
                        val trackName = rawTrackName ?: title
                        val artistName = rawArtistName ?: artist

                        val metadataAcceptable = (rawTrackName == null && rawArtistName == null) ||
                            isAcceptableCandidate(
                                requestedTitle = title,
                                requestedArtist = artist,
                                requestedDurationSec = durationSec,
                                candTitle = rawTrackName,
                                candArtist = rawArtistName,
                                candDurationSec = candDurationSec
                            )

                        if (metadataAcceptable) {
                            if (!syncedLrc.isNullOrBlank()) {
                                val parsed = LrcParser.parse(
                                    content = syncedLrc,
                                    title = trackName,
                                    artist = artistName,
                                    source = name
                                )
                                if (parsed.hasValidLyrics && parsed.isSynced &&
                                    LyricsMatchingUtils.hasValidSyncedLines(parsed.lines, durationSec)
                                ) {
                                    return@withContext Result.success(parsed)
                                }
                            }
                            if (!plainLyrics.isNullOrBlank()) {
                                val parsed = LrcParser.parse(
                                    content = plainLyrics,
                                    title = trackName,
                                    artist = artistName,
                                    source = "$name (Plain)"
                                )
                                if (parsed.hasValidLyrics) {
                                    getPlainFallback = parsed
                                }
                            }
                        }
                    }
                }
            }

            // Fallback: Query LRCLIB search endpoint when exact match is not found, not 2xx, or only had plain lyrics
            val searchQuery = listOf(title.trim(), artist.trim()).filter { it.isNotBlank() }.joinToString(" ")
            if (searchQuery.isNotBlank()) {
                val searchUrl = "https://lrclib.net/api/search".toHttpUrlOrNull()?.newBuilder()
                    ?.addQueryParameter("q", searchQuery)
                    ?.build()

                if (searchUrl != null) {
                    try {
                        val searchRequest = Request.Builder()
                            .url(searchUrl)
                            .header("User-Agent", USER_AGENT)
                            .get()
                            .build()

                        val searchResult = client.newCall(searchRequest).awaitLrcLibResponse()
                        if (searchResult.code == 429) {
                            getPlainFallback?.let { return@withContext Result.success(it) }
                            return@withContext Result.failure(IOException("LRCLIB rate limit exceeded (HTTP 429)"))
                        }
                        if (searchResult.code in 500..599) {
                            getPlainFallback?.let { return@withContext Result.success(it) }
                            return@withContext Result.failure(IOException("LRCLIB returned HTTP ${searchResult.code}"))
                        }

                        if (searchResult.code in 200..299) {
                            val sBody = searchResult.body
                            val root = if (sBody.isNotBlank()) runCatching { JsonParser.parseString(sBody) }.getOrNull() else null
                            if (root != null && root.isJsonArray) {
                                val array = root.asJsonArray
                                var bestSyncedScore = Int.MIN_VALUE
                                var bestSynced: ParsedLyrics? = null
                                var bestPlainScore = Int.MIN_VALUE
                                var bestSearchPlain: ParsedLyrics? = null

                                for (i in 0 until array.size().coerceAtMost(SEARCH_RESULT_LIMIT)) {
                                    val elem = array.get(i)
                                    if (elem == null || !elem.isJsonObject) continue
                                    val item = elem.asJsonObject
                                    val synced = item.optCleanLyricsString("syncedLyrics")
                                    val plain = item.optCleanLyricsString("plainLyrics")
                                    if (synced.isNullOrBlank() && plain.isNullOrBlank()) continue

                                    val candTrackName = item.optCleanLyricsString("trackName")
                                    val candArtistName = item.optCleanLyricsString("artistName")
                                    val candDurationSec = item.optDurationSec()

                                    if (!isAcceptableCandidate(
                                            requestedTitle = title,
                                            requestedArtist = artist,
                                            requestedDurationSec = durationSec,
                                            candTitle = candTrackName,
                                            candArtist = candArtistName,
                                            candDurationSec = candDurationSec
                                        )
                                    ) {
                                        continue
                                    }

                                    val candidateTitle = candTrackName!!
                                    val candidateArtist = candArtistName ?: artist
                                    val score = scoreCandidate(
                                        requestedTitle = title,
                                        requestedArtist = artist,
                                        requestedDurationSec = durationSec,
                                        candTitle = candidateTitle,
                                        candArtist = candArtistName,
                                        candDurationSec = candDurationSec
                                    )

                                    if (!synced.isNullOrBlank()) {
                                        val parsed = LrcParser.parse(
                                            content = synced,
                                            title = candidateTitle,
                                            artist = candidateArtist,
                                            source = name
                                        )
                                        if (parsed.hasValidLyrics && parsed.isSynced &&
                                            LyricsMatchingUtils.hasValidSyncedLines(parsed.lines, durationSec) &&
                                            score > bestSyncedScore
                                        ) {
                                            bestSyncedScore = score
                                            bestSynced = parsed
                                        }
                                    } else if (!plain.isNullOrBlank() && getPlainFallback == null) {
                                        val parsed = LrcParser.parse(
                                            content = plain,
                                            title = candidateTitle,
                                            artist = candidateArtist,
                                            source = "$name (Plain)"
                                        )
                                        if (parsed.hasValidLyrics && score > bestPlainScore) {
                                            bestPlainScore = score
                                            bestSearchPlain = parsed
                                        }
                                    }
                                }

                                if (bestSynced != null) {
                                    return@withContext Result.success(bestSynced)
                                }
                                if (getPlainFallback != null) {
                                    return@withContext Result.success(getPlainFallback)
                                }
                                if (bestSearchPlain != null) {
                                    return@withContext Result.success(bestSearchPlain)
                                }
                            }
                        }
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (e: Exception) {
                        getPlainFallback?.let { return@withContext Result.success(it) }
                        return@withContext Result.failure(e)
                    }
                }
            }

            getPlainFallback?.let {
                return@withContext Result.success(it)
            }

            Result.failure(NoSuchElementException("Lyrics not found on LRCLIB"))
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}

private data class LrcLibHttpResult(
    val code: Int,
    val body: String
)

private suspend fun Call.awaitLrcLibResponse(): LrcLibHttpResult = suspendCancellableCoroutine { cont ->
    val isResumed = AtomicBoolean(false)
    cont.invokeOnCancellation {
        try {
            cancel()
        } catch (_: Throwable) {}
    }
    enqueue(object : Callback {
        override fun onFailure(call: Call, e: IOException) {
            if (isResumed.compareAndSet(false, true) && cont.isActive) {
                cont.resumeWithException(e)
            }
        }

        override fun onResponse(call: Call, response: Response) {
            var result: LrcLibHttpResult? = null
            var error: Throwable? = null
            response.use { resp ->
                try {
                    val body = resp.body?.string().orEmpty()
                    result = LrcLibHttpResult(resp.code, body)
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

private fun JsonObject.optCleanLyricsString(key: String): String? {
    val el: JsonElement = get(key) ?: return null
    if (el.isJsonNull || !el.isJsonPrimitive) return null
    val str = el.asString.trim()
    return if (str.isEmpty() || str.equals("null", ignoreCase = true) || str.equals("undefined", ignoreCase = true)) {
        null
    } else {
        str
    }
}

private fun JsonObject.optDurationSec(): Int? {
    val el: JsonElement = get("duration") ?: return null
    if (el.isJsonNull || !el.isJsonPrimitive) return null
    val prim = el.asJsonPrimitive
    val parsed = when {
        prim.isNumber -> runCatching { prim.asDouble }.getOrNull() ?: return null
        prim.isString -> prim.asString.trim().toDoubleOrNull() ?: return null
        else -> return null
    }
    if (parsed.isNaN() || parsed.isInfinite() || parsed <= 0.0) return null
    return parsed.roundToInt().takeIf { it > 0 }
}
