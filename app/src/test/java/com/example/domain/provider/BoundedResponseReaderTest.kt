package com.example.domain.provider

import okhttp3.MediaType
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody
import okio.BufferedSource
import okio.buffer
import okio.source
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.FilterInputStream
import java.nio.charset.Charset

class BoundedResponseReaderTest {

    private class TrackingInputStream(data: ByteArray) : FilterInputStream(ByteArrayInputStream(data)) {
        var closed: Boolean = false
        var bytesRead: Long = 0L

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            val count = super.read(b, off, len)
            if (count > 0) bytesRead += count
            return count
        }

        override fun close() {
            closed = true
            super.close()
        }
    }

    private fun trackingBody(
        data: ByteArray,
        declaredLength: Long = data.size.toLong(),
        mediaType: MediaType? = "text/plain; charset=utf-8".toMediaType()
    ): Pair<ResponseBody, TrackingInputStream> {
        val stream = TrackingInputStream(data)
        val body = object : ResponseBody() {
            override fun contentType(): MediaType? = mediaType
            override fun contentLength(): Long = declaredLength
            override fun source(): BufferedSource = stream.source().buffer()
        }
        return body to stream
    }

    @Test
    fun readString_validResponseBelowLimit_returnsTextAndClosesStream() {
        val payload = "[00:01.00]Hello world".toByteArray(Charsets.UTF_8)
        val (body, stream) = trackingBody(payload)

        val result = BoundedResponseReader.readString(body, maxBytes = 64L)

        assertEquals("[00:01.00]Hello world", result)
        assertTrue(stream.closed)
    }

    @Test
    fun readString_responseExactlyAtLimit_succeeds() {
        val payload = "0123456789".toByteArray(Charsets.UTF_8)
        val (body, stream) = trackingBody(payload)

        val result = BoundedResponseReader.readString(body, maxBytes = 10L)

        assertEquals("0123456789", result)
        assertTrue(stream.closed)
    }

    @Test
    fun readString_responseOneByteOverLimit_throwsAndClosesStream() {
        val payload = "0123456789X".toByteArray(Charsets.UTF_8)
        val (body, stream) = trackingBody(payload, declaredLength = -1L)

        try {
            BoundedResponseReader.readString(body, maxBytes = 10L)
            fail("Expected ResponseTooLargeException")
        } catch (e: ResponseTooLargeException) {
            assertEquals(10L, e.maxBytes)
            assertTrue(stream.closed)
            assertTrue("Expected at most maxBytes+1 read", stream.bytesRead <= 11L)
        }
    }

    @Test
    fun readString_missingContentLength_enforcesStreamLimit() {
        val payload = ByteArray(100) { 'a'.code.toByte() }
        val (body, stream) = trackingBody(payload, declaredLength = -1L)

        try {
            BoundedResponseReader.readString(body, maxBytes = 32L)
            fail("Expected ResponseTooLargeException")
        } catch (_: ResponseTooLargeException) {
            assertTrue(stream.closed)
        }
    }

    @Test
    fun readString_misleadingSmallerContentLength_enforcesStreamLimit() {
        val payload = ByteArray(50) { 'b'.code.toByte() }
        val (body, stream) = trackingBody(payload, declaredLength = 10L)

        try {
            BoundedResponseReader.readString(body, maxBytes = 20L)
            fail("Expected ResponseTooLargeException")
        } catch (_: ResponseTooLargeException) {
            assertTrue(stream.closed)
        }
    }

    @Test
    fun readString_declaredContentLengthLargerThanLimit_rejectsBeforeReading() {
        val payload = ByteArray(10) { 'c'.code.toByte() }
        val (body, stream) = trackingBody(payload, declaredLength = 999L)

        try {
            BoundedResponseReader.readString(body, maxBytes = 20L)
            fail("Expected ResponseTooLargeException")
        } catch (e: ResponseTooLargeException) {
            assertEquals(999L, e.declaredLength)
            assertEquals(0L, stream.bytesRead)
            assertTrue(stream.closed)
        }
    }

    @Test
    fun readString_emptyAndNullBody_returnsEmptyString() {
        assertEquals("", BoundedResponseReader.readString(null, maxBytes = 10L))

        val (body, stream) = trackingBody(ByteArray(0))
        assertEquals("", BoundedResponseReader.readString(body, maxBytes = 10L))
        assertTrue(stream.closed)
    }

    @Test
    fun readString_preservesCharsetAndBomDecoding() {
        val text = "Café — lyrics"
        val latin1Text = "Café lyrics"

        // Explicit ISO-8859-1 charset (only ISO-8859-1 representable characters; em dash is not)
        val latin1 = latin1Text.toByteArray(Charset.forName("ISO-8859-1"))
        val (latinBody, latinStream) = trackingBody(
            latin1,
            mediaType = "text/plain; charset=ISO-8859-1".toMediaType()
        )
        assertEquals(latin1Text, BoundedResponseReader.readString(latinBody, maxBytes = 64L))
        assertTrue(latinStream.closed)

        // UTF-8 BOM
        val utf8Bom = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) +
            text.toByteArray(Charsets.UTF_8)
        val (utf8Body, utf8Stream) = trackingBody(utf8Bom, mediaType = null)
        assertEquals(text, BoundedResponseReader.readString(utf8Body, maxBytes = 64L))
        assertTrue(utf8Stream.closed)

        // UTF-16LE BOM
        val utf16LeBom = byteArrayOf(0xFF.toByte(), 0xFE.toByte()) +
            text.toByteArray(Charsets.UTF_16LE)
        val (utf16Body, utf16Stream) = trackingBody(utf16LeBom, mediaType = null)
        assertEquals(text, BoundedResponseReader.readString(utf16Body, maxBytes = 128L))
        assertTrue(utf16Stream.closed)
    }
}
