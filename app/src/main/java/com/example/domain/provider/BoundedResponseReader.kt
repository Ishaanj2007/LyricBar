package com.example.domain.provider

import okhttp3.MediaType
import okhttp3.Response
import okhttp3.ResponseBody
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.charset.Charset

/**
 * Thrown when an HTTP lyrics-provider response exceeds the configured byte limit.
 * Extends [IOException] so it integrates cleanly with OkHttp and provider failure handling.
 */
class ResponseTooLargeException(
    val maxBytes: Long,
    val declaredLength: Long? = null,
    message: String = if (declaredLength != null && declaredLength > maxBytes) {
        "Lyrics response declared length ($declaredLength bytes) exceeds limit ($maxBytes bytes)"
    } else {
        "Lyrics response exceeded maximum allowed size ($maxBytes bytes)"
    }
) : IOException(message)

/**
 * Shared streaming reader for lyrics-provider HTTP response bodies.
 *
 * Enforces a hard byte limit while reading from the response stream so oversized,
 * malformed, or misleadingly-sized responses cannot exhaust application memory.
 */
object BoundedResponseReader {

    /**
     * Default maximum allowed size for a lyrics-provider HTTP response body (2 MiB).
     */
    const val MAX_LYRICS_RESPONSE_BYTES: Long = 2L * 1024L * 1024L

    private const val READ_BUFFER_SIZE: Int = 8192

    /**
     * Reads [body] into a [String] while enforcing [maxBytes] on the raw byte stream.
     *
     * - Immediately rejects responses whose declared `Content-Length` exceeds [maxBytes].
     * - Never trusts `Content-Length` alone; reads at most `maxBytes + 1` bytes to detect overflow.
     * - Preserves BOM detection (UTF-8, UTF-16BE/LE, UTF-32BE/LE) and `Content-Type` charset.
     * - Always closes [body] and its underlying stream on success, empty body, or failure.
     *
     * @throws ResponseTooLargeException if the response exceeds [maxBytes].
     */
    fun readString(
        body: ResponseBody?,
        maxBytes: Long = MAX_LYRICS_RESPONSE_BYTES
    ): String {
        require(maxBytes >= 0L) { "maxBytes must be non-negative, was $maxBytes" }
        if (body == null) return ""

        return body.use { responseBody ->
            val declaredLength = responseBody.contentLength()
            if (declaredLength > maxBytes) {
                throw ResponseTooLargeException(
                    maxBytes = maxBytes,
                    declaredLength = declaredLength
                )
            }

            val contentType = responseBody.contentType()
            val bytes = responseBody.byteStream().use { input ->
                val chunk = ByteArray(READ_BUFFER_SIZE)
                val out = ByteArrayOutputStream()
                var totalRead = 0L

                while (true) {
                    val toRead = if (totalRead < maxBytes) {
                        minOf(chunk.size.toLong(), maxBytes - totalRead).toInt()
                    } else {
                        // Probe one byte past maxBytes to detect overflow without reading the rest.
                        1
                    }
                    val read = input.read(chunk, 0, toRead)
                    if (read == -1) break
                    if (totalRead + read > maxBytes) {
                        throw ResponseTooLargeException(
                            maxBytes = maxBytes,
                            declaredLength = declaredLength.takeIf { it >= 0L }
                        )
                    }
                    out.write(chunk, 0, read)
                    totalRead += read
                }

                out.toByteArray()
            }

            decodeWithBomOrCharset(bytes, contentType)
        }
    }

    private fun decodeWithBomOrCharset(bytes: ByteArray, contentType: MediaType?): String {
        if (bytes.isEmpty()) return ""
        return when {
            bytes.size >= 3 &&
                bytes[0] == 0xEF.toByte() &&
                bytes[1] == 0xBB.toByte() &&
                bytes[2] == 0xBF.toByte() ->
                String(bytes, 3, bytes.size - 3, Charsets.UTF_8)

            bytes.size >= 4 &&
                bytes[0] == 0x00.toByte() &&
                bytes[1] == 0x00.toByte() &&
                bytes[2] == 0xFE.toByte() &&
                bytes[3] == 0xFF.toByte() ->
                String(bytes, 4, bytes.size - 4, Charset.forName("UTF-32BE"))

            bytes.size >= 4 &&
                bytes[0] == 0xFF.toByte() &&
                bytes[1] == 0xFE.toByte() &&
                bytes[2] == 0x00.toByte() &&
                bytes[3] == 0x00.toByte() ->
                String(bytes, 4, bytes.size - 4, Charset.forName("UTF-32LE"))

            bytes.size >= 2 &&
                bytes[0] == 0xFE.toByte() &&
                bytes[1] == 0xFF.toByte() ->
                String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)

            bytes.size >= 2 &&
                bytes[0] == 0xFF.toByte() &&
                bytes[1] == 0xFE.toByte() ->
                String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE)

            else -> {
                val charset = contentType?.charset(Charsets.UTF_8) ?: Charsets.UTF_8
                String(bytes, charset)
            }
        }
    }
}

/**
 * Convenience extension to read this [Response]'s body with [BoundedResponseReader].
 */
fun Response.readBoundedBodyString(
    maxBytes: Long = BoundedResponseReader.MAX_LYRICS_RESPONSE_BYTES
): String = BoundedResponseReader.readString(body, maxBytes)
