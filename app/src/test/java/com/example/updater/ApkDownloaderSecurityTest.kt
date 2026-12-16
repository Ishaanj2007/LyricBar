package com.example.updater

import com.example.data.updater.ApkDownloader
import com.example.data.updater.ApkVerifier
import com.example.data.updater.DownloadState
import com.example.data.updater.ReleaseAsset
import com.example.data.updater.ReleaseInfo
import com.example.data.updater.UpdateRepository
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.BufferedSource
import okio.buffer
import okio.source
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.util.Locale

class ApkDownloaderSecurityTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `valid HTTPS download succeeds and reaches ApkVerifier intact`() {
        val cacheDir = tempFolder.newFolder("cache_valid")
        val payload = ByteArray(1024) { idx -> (idx % 251).toByte() }
        val expectedSha = sha256Hex(payload)

        var networkCalled = false
        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                networkCalled = true
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(payload.toResponseBody("application/vnd.android.package-archive".toMediaType()))
                    .build()
            }
            .build()

        val downloader = ApkDownloader(cacheDir = cacheDir, client = client)
        val asset = ReleaseAsset(
            name = "LyricBar-2.7.5-universal.apk",
            downloadUrl = "https://github.com/Ishaanj2007/LyricBar/releases/download/v2.7.5/LyricBar-2.7.5-universal.apk",
            sizeBytes = payload.size.toLong(),
            contentType = "application/vnd.android.package-archive"
        )

        val state = downloader.executeDownload(asset = asset, maxBytes = 4096L)
        assertTrue(networkCalled)
        assertTrue("Expected Completed state, got $state", state is DownloadState.Completed)
        val completed = state as DownloadState.Completed
        assertTrue(completed.apkFile.exists())
        assertArrayEquals(payload, completed.apkFile.readBytes())
        assertFalse(File(completed.apkFile.parentFile, "${completed.apkFile.name}.tmp").exists())

        // Existing ApkVerifier checksum calculation operates cleanly on the downloaded file
        assertEquals(expectedSha, ApkVerifier.calculateSha256(completed.apkFile))
    }

    @Test
    fun `HTTP URLs are rejected at both UpdateRepository and ApkDownloader boundaries`() {
        val cacheDir = tempFolder.newFolder("cache_http")
        var networkCalled = false
        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                networkCalled = true
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body("apk".toResponseBody())
                    .build()
            }
            .build()

        val downloader = ApkDownloader(cacheDir = cacheDir, client = client)
        val httpAsset = ReleaseAsset(
            name = "LyricBar-2.7.5.apk",
            downloadUrl = "http://github.com/Ishaanj2007/LyricBar/releases/download/v2.7.5/LyricBar-2.7.5.apk",
            sizeBytes = 100L,
            contentType = "application/vnd.android.package-archive"
        )

        val state = downloader.executeDownload(httpAsset)
        assertFalse("HTTP URL must never reach network layer", networkCalled)
        assertTrue("Expected Failed state for HTTP URL, got $state", state is DownloadState.Failed)

        val repo = UpdateRepository(client = client)
        val release = ReleaseInfo(
            tagName = "v2.7.5",
            name = "v2.7.5",
            publishedAt = "2026-12-16T00:00:00Z",
            body = "",
            htmlUrl = "https://github.com/Ishaanj2007/LyricBar/releases/tag/v2.7.5",
            isDraft = false,
            isPrerelease = false,
            apkAsset = httpAsset
        )
        assertFalse("UpdateRepository must reject HTTP release assets", repo.isValidStableReleaseWithApk(release))
    }

    @Test
    fun `unsupported schemes and malformed URLs are rejected without network call`() {
        val cacheDir = tempFolder.newFolder("cache_schemes")
        var networkCalled = false
        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                networkCalled = true
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body("apk".toResponseBody())
                    .build()
            }
            .build()
        val downloader = ApkDownloader(cacheDir = cacheDir, client = client)

        val invalidUrls = listOf(
            "",
            "   ",
            "ftp://example.com/LyricBar.apk",
            "file:///sdcard/LyricBar.apk",
            "content://com.example/LyricBar.apk",
            "https://",
            "not-a-valid-url"
        )

        for (badUrl in invalidUrls) {
            val asset = ReleaseAsset(
                name = "LyricBar-2.7.5.apk",
                downloadUrl = badUrl,
                sizeBytes = 100L,
                contentType = "application/vnd.android.package-archive"
            )
            val state = downloader.executeDownload(asset)
            assertFalse("Invalid URL '$badUrl' must not reach network", networkCalled)
            assertTrue("Expected Failed state for '$badUrl'", state is DownloadState.Failed)
            assertFalse(ApkDownloader.isValidHttpsUrl(badUrl))
        }
    }

    @Test
    fun `filename traversal, separators, empty names, and non-apk names are rejected`() {
        val cacheDir = tempFolder.newFolder("cache_filenames")
        var networkCalled = false
        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                networkCalled = true
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body("apk".toResponseBody())
                    .build()
            }
            .build()
        val downloader = ApkDownloader(cacheDir = cacheDir, client = client)

        val maliciousNames = listOf(
            "",
            "   ",
            "../evil.apk",
            "..\\evil.apk",
            "sub/dir/LyricBar.apk",
            "sub\\dir\\LyricBar.apk",
            "LyricBar..apk",
            ".hidden.apk",
            "LyricBar.apk\u0000.txt",
            "LyricBar.zip",
            "LyricBar update.apk"
        )

        for (badName in maliciousNames) {
            val asset = ReleaseAsset(
                name = badName,
                downloadUrl = "https://github.com/Ishaanj2007/LyricBar/releases/download/v2.7.5/app.apk",
                sizeBytes = 100L,
                contentType = "application/vnd.android.package-archive"
            )
            val state = downloader.executeDownload(asset)
            assertFalse("Malicious filename '$badName' must not reach network", networkCalled)
            assertTrue("Expected Failed state for '$badName'", state is DownloadState.Failed)
        }
    }

    @Test
    fun `canonical containment check rejects paths escaping updates directory`() {
        val baseDir = tempFolder.newFolder("updates_base")
        val insideFile = File(baseDir, "LyricBar-2.7.5.apk")
        val parentEscape = File(baseDir, "../outside.apk")
        val nestedDir = File(baseDir, "nested/LyricBar-2.7.5.apk")

        assertTrue(ApkDownloader.isContainedInDirectory(baseDir, insideFile))
        assertFalse(ApkDownloader.isContainedInDirectory(baseDir, parentEscape))
        assertFalse(ApkDownloader.isContainedInDirectory(baseDir, nestedDir))
        assertFalse(ApkDownloader.isContainedInDirectory(baseDir, baseDir))
    }

    @Test
    fun `stream exceeding byte limit stops immediately and cleans up partial files`() {
        val cacheDir = tempFolder.newFolder("cache_limit")
        val oversizedPayload = ByteArray(2048) { 0x5A }

        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(oversizedPayload.toResponseBody("application/vnd.android.package-archive".toMediaType()))
                    .build()
            }
            .build()

        val downloader = ApkDownloader(cacheDir = cacheDir, client = client)
        val asset = ReleaseAsset(
            name = "LyricBar-oversized.apk",
            downloadUrl = "https://github.com/Ishaanj2007/LyricBar/releases/download/v2.7.5/LyricBar-oversized.apk",
            sizeBytes = 100L,
            contentType = "application/vnd.android.package-archive"
        )

        val state = downloader.executeDownload(asset = asset, maxBytes = 512L)
        assertTrue("Expected Failed state when stream exceeds maxBytes, got $state", state is DownloadState.Failed)
        assertTrue(downloader.updatesDir.listFiles().isNullOrEmpty())
    }

    @Test
    fun `missing and misleading Content-Length headers still enforce streamed byte limit`() {
        val cacheDir = tempFolder.newFolder("cache_misleading_length")
        val actualBytes = ByteArray(1024) { 0x33 }

        // Body reports Content-Length = 16 (misleading) or -1 (missing), while stream yields 1024 bytes
        for (reportedLength in listOf(-1L, 16L)) {
            val client = OkHttpClient.Builder()
                .addInterceptor { chain ->
                    val fakeBody = object : ResponseBody() {
                        override fun contentType() = "application/vnd.android.package-archive".toMediaType()
                        override fun contentLength(): Long = reportedLength
                        override fun source(): BufferedSource = ByteArrayInputStream(actualBytes).source().buffer()
                    }
                    Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body(fakeBody)
                        .build()
                }
                .build()

            val downloader = ApkDownloader(cacheDir = cacheDir, client = client)
            val asset = ReleaseAsset(
                name = "LyricBar-misleading.apk",
                downloadUrl = "https://github.com/Ishaanj2007/LyricBar/releases/download/v2.7.5/LyricBar-misleading.apk",
                sizeBytes = 16L,
                contentType = "application/vnd.android.package-archive"
            )

            val state = downloader.executeDownload(asset = asset, maxBytes = 256L)
            assertTrue(
                "Streamed limit must fail regardless of Content-Length=$reportedLength, got $state",
                state is DownloadState.Failed
            )
            assertTrue(downloader.updatesDir.listFiles().isNullOrEmpty())
        }
    }

    @Test
    fun `interrupted download cleans up partial temporary and destination files`() {
        val cacheDir = tempFolder.newFolder("cache_interrupted")
        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val failingStream = object : InputStream() {
                    private var count = 0
                    override fun read(): Int {
                        if (count++ >= 128) throw IOException("Simulated connection reset")
                        return 0x41
                    }
                }
                val failingBody = object : ResponseBody() {
                    override fun contentType() = "application/vnd.android.package-archive".toMediaType()
                    override fun contentLength(): Long = 4096L
                    override fun source(): BufferedSource = failingStream.source().buffer()
                }
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(failingBody)
                    .build()
            }
            .build()

        val downloader = ApkDownloader(cacheDir = cacheDir, client = client)
        val asset = ReleaseAsset(
            name = "LyricBar-interrupted.apk",
            downloadUrl = "https://github.com/Ishaanj2007/LyricBar/releases/download/v2.7.5/LyricBar-interrupted.apk",
            sizeBytes = 4096L,
            contentType = "application/vnd.android.package-archive"
        )

        val state = downloader.executeDownload(asset = asset, maxBytes = 8192L)
        assertTrue("Expected Failed state on stream interruption, got $state", state is DownloadState.Failed)
        assertTrue(
            "All partial .tmp and .apk files must be cleaned up after failure",
            downloader.updatesDir.listFiles().isNullOrEmpty()
        )
    }

    private fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString("") { String.format(Locale.US, "%02x", it) }
    }
}
