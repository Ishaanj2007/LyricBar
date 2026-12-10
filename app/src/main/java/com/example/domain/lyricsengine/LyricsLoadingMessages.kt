package com.example.domain.lyricsengine

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlin.math.abs
import kotlin.random.Random

/**
 * Shared, provider-agnostic lyrics loading messages and rotation logic
 * used across both LyricsScreen and NowPlayingScreen.
 */
object LyricsLoadingMessages {

    const val LOADING_MESSAGE_INTERVAL_MS: Long = 1300L

    val messages: List<String> = listOf(
        "Searching for synchronized lyrics…",
        "Hunting down every word…",
        "Checking online lyric sources…",
        "Finding the words behind the music…",
        "Tracking down those missing verses…",
        "Looking for timed lines…",
        "Brewing your lyrics…",
        "Gathering every verse for you…",
        "On the hunt for your lyrics…",
        "Turning melodies into words…",
        "Knocking on the provider's door…",
        "Searching high and low for your lyrics…"
    )

    /**
     * Picks a deterministic starting index for [trackKey] so callers needing a stable
     * initial index map consistently across identical track keys.
     */
    fun pickInitialIndex(trackKey: String): Int {
        if (messages.isEmpty()) return 0
        if (trackKey.isBlank()) return 0
        return abs(trackKey.hashCode()) % messages.size
    }

    /**
     * Picks a random message index from [messages], optionally excluding [excludeIndex]
     * so the same message is never repeated back-to-back.
     */
    fun pickRandomIndex(
        excludeIndex: Int? = null,
        random: Random = Random.Default
    ): Int {
        if (messages.size <= 1) return 0
        if (excludeIndex == null) {
            return random.nextInt(messages.size)
        }
        val normalizedExclude = ((excludeIndex % messages.size) + messages.size) % messages.size
        val randomStep = random.nextInt(1, messages.size)
        return (normalizedExclude + randomStep) % messages.size
    }

    /**
     * Advances randomly to another message index without repeating [currentIndex].
     */
    fun nextIndex(currentIndex: Int, random: Random = Random.Default): Int {
        return pickRandomIndex(excludeIndex = currentIndex, random = random)
    }

    fun messageAt(index: Int): String {
        if (messages.isEmpty()) return "Searching for lyrics…"
        val normalized = ((index % messages.size) + messages.size) % messages.size
        return messages[normalized]
    }
}

/**
 * Remembers and rotates a loading message randomly every [LyricsLoadingMessages.LOADING_MESSAGE_INTERVAL_MS]
 * while [isLoading] is true, avoiding immediate back-to-back repeats and staying independent
 * of network request execution.
 */
@Composable
fun rememberRotatingLoadingMessage(
    isLoading: Boolean,
    trackKey: String
): String {
    var messageIndex by remember(trackKey) {
        mutableIntStateOf(LyricsLoadingMessages.pickRandomIndex())
    }

    LaunchedEffect(isLoading, trackKey) {
        if (!isLoading) return@LaunchedEffect
        while (isActive) {
            delay(LyricsLoadingMessages.LOADING_MESSAGE_INTERVAL_MS)
            if (!isActive) break
            messageIndex = LyricsLoadingMessages.pickRandomIndex(excludeIndex = messageIndex)
        }
    }

    return LyricsLoadingMessages.messageAt(messageIndex)
}
