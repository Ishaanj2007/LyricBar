package com.example.domain.lyricsengine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class LyricsLoadingMessagesTest {

    @Test
    fun `message pool is non-empty, varied, and avoids naming specific providers or guaranteeing success`() {
        val pool = LyricsLoadingMessages.messages
        assertTrue("Message pool should contain multiple entries", pool.size >= 8)
        assertEquals("Message pool should not contain duplicates", pool.size, pool.distinct().size)

        val forbiddenTerms = listOf(
            "lrclib", "lrc.red", "lyricsplus", "kugou", "lyrica", "liriqo", "unison",
            "guaranteed", "will find", "always found"
        )
        for (msg in pool) {
            assertTrue("Message must be non-blank", msg.isNotBlank())
            val lower = msg.lowercase()
            for (term in forbiddenTerms) {
                assertFalse("Message '$msg' should not contain '$term'", lower.contains(term))
            }
        }
    }

    @Test
    fun `rotation interval is 1_3 seconds`() {
        assertEquals(1300L, LyricsLoadingMessages.LOADING_MESSAGE_INTERVAL_MS)
    }

    @Test
    fun `random nextIndex and pickRandomIndex never repeat immediately and explore pool`() {
        val seeded = Random(seed = 42L)
        var current = LyricsLoadingMessages.pickRandomIndex(random = seeded)
        assertTrue(current in LyricsLoadingMessages.messages.indices)

        val visited = mutableSetOf(current)
        val steps = mutableListOf<Int>()
        repeat(60) {
            val next = LyricsLoadingMessages.nextIndex(current, random = seeded)
            assertNotEquals("nextIndex must never immediately repeat current index", current, next)
            assertTrue(next in LyricsLoadingMessages.messages.indices)
            visited.add(next)
            steps.add(next)
            current = next
        }

        // Across 60 draws over 12 entries, random selection should visit most of the pool
        // and not simply step sequentially (+1) every time.
        assertTrue("Expected varied exploration across pool, visited ${visited.size}", visited.size >= 8)
        val allSequential = steps.zipWithNext().all { (a, b) -> b == (a + 1) % LyricsLoadingMessages.messages.size }
        assertFalse("Message selection should be randomized, not purely sequential", allSequential)
    }

    @Test
    fun `pickInitialIndex remains deterministic per trackKey`() {
        val keyA = "laufey - from the start"
        val firstA = LyricsLoadingMessages.pickInitialIndex(keyA)
        val secondA = LyricsLoadingMessages.pickInitialIndex(keyA)
        assertEquals(firstA, secondA)
        assertTrue(firstA in LyricsLoadingMessages.messages.indices)
    }

    @Test
    fun `messageAt safely normalizes negative and out-of-bounds indices`() {
        val size = LyricsLoadingMessages.messages.size
        assertEquals(LyricsLoadingMessages.messageAt(0), LyricsLoadingMessages.messageAt(size))
        assertEquals(LyricsLoadingMessages.messageAt(size - 1), LyricsLoadingMessages.messageAt(-1))
    }
}
