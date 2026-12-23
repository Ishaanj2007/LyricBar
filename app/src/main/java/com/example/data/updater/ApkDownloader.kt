package com.example.data.updater

import android.content.Context
import android.os.StatFs
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import okhttp3.Call
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

sealed interface DownloadState {
    object Idle : DownloadState
    data class Progress(
        val bytesDownloaded: Long,
        val totalBytes: Long,
        val progressFraction: Float
    ) : DownloadState
    data class Completed(val apkFile: File) : DownloadState
    data class Failed(val reason: String) : DownloadState
    object Cancelled : DownloadState
}

class ApkDownloader private constructor(
    private val context: Context?,
    private val cacheDirOverride: File?,
    private val client: OkHttpClient,
    private val availableBytesProvider: (File) -> Long
) {

    constructor(
        context: Context,
        client: OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .build()
    ) : this(
        context = context,
        cacheDirOverride = null,
        client = client,
        availableBytesProvider = { dir -> StatFs(dir.absolutePath).availableBytes }
    )

    internal constructor(
        cacheDir: File,
        client: OkHttpClient,
        availableBytesProvider: (File) -> Long = { Long.MAX_VALUE }
    ) : this(
        context = null,
        cacheDirOverride = cacheDir,
        client = client,
        availableBytesProvider = availableBytesProvider
    )

    private val _downloadState = MutableStateFlow<DownloadState>(DownloadState.Idle)
    val downloadState: StateFlow<DownloadState> = _downloadState.asStateFlow()

    private val stateLock = Any()
    private val finalizeLock = Any()
    private val activeGeneration = AtomicLong(0L)
    private var activeJob: Job? = null
    private val activeCallRef = AtomicReference<Call?>(null)

    internal var maxDownloadBytes: Long = MAX_APK_DOWNLOAD_BYTES

    private val baseCacheDir: File
        get() = cacheDirOverride ?: requireNotNull(context) { "Context or cacheDir is required" }.cacheDir

    private val userAgentValue: String
        get() = try {
            "LyricBar-Updater/${com.example.BuildConfig.VERSION_NAME}"
        } catch (_: Throwable) {
            "LyricBar-Updater"
        }

    val updatesDir: File
        get() = File(baseCacheDir, "updates").apply {
            if (!exists()) mkdirs()
        }

    fun startDownload(asset: ReleaseAsset, scope: CoroutineScope) {
        val token: Long
        val previousCall: Call?
        val previousJob: Job?
        synchronized(stateLock) {
            if (_downloadState.value is DownloadState.Progress) {
                // Download already in progress
                return
            }
            token = activeGeneration.incrementAndGet()
            previousCall = activeCallRef.getAndSet(null)
            previousJob = activeJob
            _downloadState.value = DownloadState.Progress(0L, asset.sizeBytes.coerceAtLeast(0L), 0f)
            activeJob = scope.launch(Dispatchers.IO) {
                val result = executeDownload(
                    asset = asset,
                    targetDir = updatesDir,
                    maxBytes = maxDownloadBytes,
                    onProgress = { progress ->
                        synchronized(stateLock) {
                            if (activeGeneration.get() == token && isActive) {
                                _downloadState.value = progress
                            }
                        }
                    },
                    isCancelled = { !isActive || activeGeneration.get() != token },
                    operationToken = token
                )
                synchronized(stateLock) {
                    if (activeGeneration.get() == token) {
                        _downloadState.value = result
                    }
                }
            }
        }
        previousCall?.cancel()
        previousJob?.cancel()
    }

    internal fun executeDownload(
        asset: ReleaseAsset,
        targetDir: File = updatesDir,
        maxBytes: Long = maxDownloadBytes,
        onProgress: (DownloadState.Progress) -> Unit = { _downloadState.value = it },
        isCancelled: () -> Boolean = { false },
        operationToken: Long? = null
    ): DownloadState {
        val ownedToken = operationToken ?: activeGeneration.incrementAndGet()
        val isCurrent = { activeGeneration.get() == ownedToken }
        var destinationFile: File? = null
        var tempFile: File? = null
        var currentCall: Call? = null

        return try {
            val validatedUrl = validateHttpsDownloadUrl(asset.downloadUrl)
            if (!targetDir.exists() && !targetDir.mkdirs()) {
                throw IOException("Unable to create updates directory")
            }

            val (resolvedDestination, resolvedTemp) = resolveContainedApkTargets(
                baseDir = targetDir,
                rawFilename = asset.name,
                uniqueToken = ownedToken
            )
            destinationFile = resolvedDestination
            tempFile = resolvedTemp

            val safeMaxBytes = maxBytes.coerceAtLeast(1L)
            val clampedAssetSize = asset.sizeBytes.coerceIn(0L, safeMaxBytes)
            val requiredBytes = if (clampedAssetSize > 0L) {
                clampedAssetSize + STORAGE_HEADROOM_BYTES
            } else {
                DEFAULT_REQUIRED_STORAGE_BYTES
            }
            val availableBytes = availableBytesProvider(targetDir.canonicalFile)
            if (availableBytes < requiredBytes) {
                return DownloadState.Failed("Insufficient storage space to download update.")
            }

            // Ensure this operation's unique temp file starts clean without touching any other job's files
            if (resolvedTemp.exists()) resolvedTemp.delete()

            val request = Request.Builder()
                .url(validatedUrl)
                .header("User-Agent", userAgentValue)
                .build()

            if (isCancelled() || !isCurrent()) {
                return DownloadState.Cancelled
            }

            onProgress(DownloadState.Progress(0L, asset.sizeBytes.coerceAtLeast(0L), 0f))

            val call = client.newCall(request)
            synchronized(stateLock) {
                if (isCancelled() || !isCurrent()) {
                    call.cancel()
                    return DownloadState.Cancelled
                }
                currentCall = call
                activeCallRef.set(call)
            }

            call.execute().use { response ->
                if (!response.request.url.isHttps) {
                    throw SecurityException("Refused non-HTTPS redirect during APK download")
                }
                if (!response.isSuccessful) {
                    throw IOException("Server returned HTTP ${response.code} downloading APK")
                }

                val body = response.body ?: throw IOException("Empty response body from APK download")
                val reportedLength = body.contentLength()
                val contentLength = if (reportedLength > 0L) {
                    reportedLength
                } else {
                    asset.sizeBytes.coerceAtLeast(0L)
                }

                body.byteStream().use { input ->
                    FileOutputStream(resolvedTemp).use { output ->
                        val buffer = ByteArray(8192)
                        var bytesRead: Int
                        var totalBytesRead = 0L
                        var lastEmitTime = 0L

                        while (input.read(buffer).also { bytesRead = it } != -1) {
                            if (isCancelled() || !isCurrent()) {
                                resolvedTemp.delete()
                                return DownloadState.Cancelled
                            }

                            val nextTotal = totalBytesRead + bytesRead
                            if (nextTotal > safeMaxBytes) {
                                throw IOException("APK download exceeded maximum allowed size of $safeMaxBytes bytes")
                            }

                            output.write(buffer, 0, bytesRead)
                            totalBytesRead = nextTotal

                            val now = System.currentTimeMillis()
                            if (now - lastEmitTime > 80 || (contentLength > 0L && totalBytesRead == contentLength)) {
                                lastEmitTime = now
                                val fraction = if (contentLength > 0L) {
                                    (totalBytesRead.toFloat() / contentLength.toFloat()).coerceIn(0f, 1f)
                                } else 0f
                                onProgress(
                                    DownloadState.Progress(
                                        bytesDownloaded = totalBytesRead,
                                        totalBytes = contentLength,
                                        progressFraction = fraction
                                    )
                                )
                            }
                        }
                        output.flush()
                    }
                }

                // Serialize final-file promotion and verify this operation is still current
                synchronized(finalizeLock) {
                    if (isCancelled() || !isCurrent()) {
                        resolvedTemp.delete()
                        return DownloadState.Cancelled
                    }
                    // Re-verify canonical containment before finalizing destination file
                    if (!isContainedInDirectory(targetDir, resolvedTemp) ||
                        !isContainedInDirectory(targetDir, resolvedDestination)
                    ) {
                        throw SecurityException("Download destination escaped the updates directory")
                    }
                    if (resolvedDestination.exists() && !resolvedDestination.delete()) {
                        throw IOException("Failed to replace existing APK file")
                    }
                    // Rename temp to final only after successful, complete write
                    if (!resolvedTemp.renameTo(resolvedDestination)) {
                        throw IOException("Failed to finalize downloaded APK file")
                    }
                    DownloadState.Completed(resolvedDestination)
                }
            }
        } catch (e: CancellationException) {
            tempFile?.delete()
            DownloadState.Cancelled
        } catch (e: IOException) {
            tempFile?.delete()
            if (isCancelled() || !isCurrent() || currentCall?.isCanceled() == true) {
                DownloadState.Cancelled
            } else {
                if (isCurrent()) {
                    destinationFile?.delete()
                }
                DownloadState.Failed(
                    e.localizedMessage?.takeIf { it.isNotBlank() } ?: "Download failed"
                )
            }
        } catch (e: Exception) {
            tempFile?.delete()
            if (isCurrent()) {
                destinationFile?.delete()
            }
            DownloadState.Failed(
                e.localizedMessage?.takeIf { it.isNotBlank() } ?: "Download failed"
            )
        } finally {
            currentCall?.let { call ->
                activeCallRef.compareAndSet(call, null)
            }
        }
    }

    fun cancelDownload() {
        val callToCancel: Call?
        val jobToCancel: Job?
        synchronized(stateLock) {
            activeGeneration.incrementAndGet()
            callToCancel = activeCallRef.getAndSet(null)
            jobToCancel = activeJob
            activeJob = null
            _downloadState.value = DownloadState.Cancelled
        }
        callToCancel?.cancel()
        jobToCancel?.cancel()
    }

    fun reset() {
        val callToCancel: Call?
        val jobToCancel: Job?
        synchronized(stateLock) {
            activeGeneration.incrementAndGet()
            callToCancel = activeCallRef.getAndSet(null)
            jobToCancel = activeJob
            activeJob = null
            _downloadState.value = DownloadState.Idle
        }
        callToCancel?.cancel()
        jobToCancel?.cancel()
    }

    fun cleanUp() {
        try {
            updatesDir.listFiles()?.forEach { file ->
                if (file.name.endsWith(".tmp") || file.name.endsWith(".apk")) {
                    file.delete()
                }
            }
        } catch (_: Exception) {
        }
    }

    companion object {
        const val MAX_APK_DOWNLOAD_BYTES: Long = 100L * 1024L * 1024L
        private const val STORAGE_HEADROOM_BYTES: Long = 20L * 1024L * 1024L
        private const val DEFAULT_REQUIRED_STORAGE_BYTES: Long = 50L * 1024L * 1024L
        private const val MAX_FILENAME_LENGTH = 128
        private val SAFE_APK_FILENAME_REGEX = Regex("^[A-Za-z0-9][A-Za-z0-9._-]{0,127}$")

        fun isValidHttpsUrl(rawUrl: String): Boolean {
            val trimmed = rawUrl.trim()
            if (trimmed.isEmpty()) return false
            val parsed = trimmed.toHttpUrlOrNull() ?: return false
            return parsed.scheme.equals("https", ignoreCase = true) && parsed.host.isNotBlank()
        }

        internal fun validateHttpsDownloadUrl(rawUrl: String): HttpUrl {
            val trimmed = rawUrl.trim()
            val parsed = trimmed.toHttpUrlOrNull()
                ?: throw IllegalArgumentException("Malformed APK download URL")
            if (!parsed.scheme.equals("https", ignoreCase = true) || parsed.host.isBlank()) {
                throw SecurityException("Only HTTPS URLs are permitted for APK downloads")
            }
            return parsed
        }

        internal fun sanitizeAndValidateApkFilename(rawName: String): String {
            val trimmed = rawName.trim()
            if (trimmed.isEmpty()) {
                throw IllegalArgumentException("Invalid APK filename: filename is empty")
            }
            if (trimmed.length > MAX_FILENAME_LENGTH) {
                throw IllegalArgumentException("Invalid APK filename: exceeds maximum length")
            }
            if (trimmed.contains('/') || trimmed.contains('\\') || trimmed.contains("..") || trimmed.indexOf('\u0000') >= 0) {
                throw SecurityException("Invalid APK filename: path traversal or separator is not allowed")
            }
            if (!SAFE_APK_FILENAME_REGEX.matches(trimmed) || !trimmed.lowercase(Locale.US).endsWith(".apk")) {
                throw IllegalArgumentException("Invalid APK filename: must be a safe .apk filename")
            }
            return trimmed
        }

        internal fun resolveContainedApkTargets(
            baseDir: File,
            rawFilename: String,
            uniqueToken: Long? = null
        ): Pair<File, File> {
            val sanitizedName = sanitizeAndValidateApkFilename(rawFilename)
            val canonicalBase = baseDir.canonicalFile
            val destinationFile = File(canonicalBase, sanitizedName).canonicalFile
            val tempName = if (uniqueToken != null) {
                "$sanitizedName.$uniqueToken.tmp"
            } else {
                "$sanitizedName.tmp"
            }
            val tempFile = File(canonicalBase, tempName).canonicalFile
            if (!isContainedInDirectory(canonicalBase, destinationFile) ||
                !isContainedInDirectory(canonicalBase, tempFile)
            ) {
                throw SecurityException("Resolved download path escapes the intended updates directory")
            }
            return destinationFile to tempFile
        }

        internal fun isContainedInDirectory(baseDir: File, targetFile: File): Boolean {
            val canonicalBase = baseDir.canonicalFile
            val canonicalTarget = targetFile.canonicalFile
            val basePath = canonicalBase.path
            val targetPath = canonicalTarget.path
            val prefix = if (basePath.endsWith(File.separator)) basePath else basePath + File.separator
            return targetPath.startsWith(prefix) && canonicalTarget.parentFile == canonicalBase
        }
    }
}
