package com.anchorlocal.llm

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

sealed interface DownloadState {
    data object Idle : DownloadState

    data class Downloading(
        val bytesDownloaded: Long,
        val totalBytes: Long,
        val bytesPerSecond: Long,
    ) : DownloadState {
        val progress: Float
            get() = if (totalBytes > 0L) (bytesDownloaded.toFloat() / totalBytes).coerceIn(0f, 1f) else 0f
    }

    data object Verifying : DownloadState

    data class Paused(
        val bytesDownloaded: Long,
        val totalBytes: Long,
    ) : DownloadState

    data class Completed(
        val file: File,
        val sha256: String,
    ) : DownloadState

    data class Failed(
        val message: String,
        val corruptedHash: Boolean = false,
        val blockedOffline: Boolean = false,
    ) : DownloadState
}

/**
 * Resumable GGUF downloader using OkHttp HTTP Range requests, staging to `.part` files,
 * and strict SHA-256 + GGUF magic-header verification before committing into `filesDir/models/`.
 */
class ModelDownloader(
    private val storage: ModelStorage,
    private val okHttpClient: OkHttpClient,
    private val offlinePolicy: StrictOfflinePolicy,
    private val allowLoopbackHttpForTests: Boolean = false,
) {
    private val _states = MutableStateFlow<Map<String, DownloadState>>(emptyMap())
    val states: StateFlow<Map<String, DownloadState>> = _states.asStateFlow()

    private val activeCalls = ConcurrentHashMap<String, Call>()

    fun stateFor(modelId: String): DownloadState = _states.value[modelId] ?: DownloadState.Idle

    fun cancelOrPause(modelId: String, preservePartial: Boolean = true) {
        activeCalls.remove(modelId)?.cancel()
        val current = _states.value[modelId]
        if (current is DownloadState.Downloading) {
            if (preservePartial) {
                updateState(modelId, DownloadState.Paused(current.bytesDownloaded, current.totalBytes))
            } else {
                updateState(modelId, DownloadState.Idle)
            }
        }
    }

    fun resetState(modelId: String) {
        updateState(modelId, DownloadState.Idle)
    }

    suspend fun download(spec: ModelSpec): DownloadState = withContext(Dispatchers.IO) {
        val url = spec.url
        if (url.isNullOrBlank()) {
            val fail = DownloadState.Failed("This model has no remote download URL.")
            updateState(spec.id, fail)
            return@withContext fail
        }

        if (!isAllowedUrl(url)) {
            val fail = DownloadState.Failed("Rejected non-HTTPS model URL: $url")
            updateState(spec.id, fail)
            return@withContext fail
        }

        if (offlinePolicy.isEnabled()) {
            val fail = DownloadState.Failed(
                message = "Strict Offline Mode is ON. Disable it in the status bar to download models.",
                blockedOffline = true,
            )
            updateState(spec.id, fail)
            return@withContext fail
        }

        val finalFile = storage.finalFileFor(spec.fileName)
        val partFile = storage.partFileFor(spec.fileName)
        val existingBytes = if (partFile.exists()) partFile.length() else 0L

        val requestBuilder = Request.Builder().url(url).get()
        if (existingBytes > 0L) {
            requestBuilder.header("Range", "bytes=$existingBytes-")
        }

        val call = okHttpClient.newCall(requestBuilder.build())
        activeCalls[spec.id] = call

        try {
            updateState(
                spec.id,
                DownloadState.Downloading(
                    bytesDownloaded = existingBytes,
                    totalBytes = spec.sizeBytes,
                    bytesPerSecond = 0L,
                ),
            )

            call.execute().use { response ->
                when (response.code) {
                    206 -> {
                        val total = parseTotalBytesFromPartial(response, existingBytes, spec.sizeBytes)
                        streamBodyToFile(
                            specId = spec.id,
                            response = response,
                            partFile = partFile,
                            append = true,
                            startBytes = existingBytes,
                            expectedTotalBytes = total,
                        )
                    }
                    200 -> {
                        val contentLength = response.body.contentLength().takeIf { it > 0L } ?: spec.sizeBytes
                        streamBodyToFile(
                            specId = spec.id,
                            response = response,
                            partFile = partFile,
                            append = false,
                            startBytes = 0L,
                            expectedTotalBytes = contentLength,
                        )
                    }
                    416 -> {
                        if (!partFile.exists() || partFile.length() == 0L) {
                            throw IOException("Server returned HTTP 416 with no local partial file.")
                        }
                        // Fall through to verify the existing partial file; if corrupt, it will be deleted.
                    }
                    else -> {
                        throw IOException("Download failed with HTTP ${response.code}.")
                    }
                }
            }

            coroutineContext.ensureActive()
            updateState(spec.id, DownloadState.Verifying)

            val check = Sha256Verifier.verifyFile(partFile, spec.sha256)
            if (!check.matches) {
                partFile.delete()
                val fail = DownloadState.Failed(
                    message = "SHA-256 verification failed! Expected ${Sha256Verifier.shortFingerprint(check.expectedHex)}, " +
                        "got ${Sha256Verifier.shortFingerprint(check.actualHex)}. Corrupted file deleted.",
                    corruptedHash = true,
                )
                updateState(spec.id, fail)
                return@withContext fail
            }

            storage.commitVerifiedPart(partFile, finalFile)
            val completed = DownloadState.Completed(file = finalFile, sha256 = check.actualHex)
            updateState(spec.id, completed)
            completed
        } catch (e: StrictOfflineException) {
            val fail = DownloadState.Failed(
                message = e.message ?: "Blocked by Strict Offline Mode.",
                blockedOffline = true,
            )
            updateState(spec.id, fail)
            fail
        } catch (e: CancellationException) {
            val saved = if (partFile.exists()) partFile.length() else 0L
            if (saved > 0L) {
                updateState(spec.id, DownloadState.Paused(saved, spec.sizeBytes))
            } else {
                updateState(spec.id, DownloadState.Idle)
            }
            throw e
        } catch (e: IOException) {
            val saved = if (partFile.exists()) partFile.length() else 0L
            // When user called cancelOrPause(), call.execute() throws IOException("Canceled").
            if (call.isCanceled()) {
                val paused = if (saved > 0L) {
                    DownloadState.Paused(saved, spec.sizeBytes)
                } else {
                    DownloadState.Idle
                }
                updateState(spec.id, paused)
                return@withContext paused
            }
            val fail = DownloadState.Failed(message = e.message ?: "Network error while downloading model.")
            updateState(spec.id, fail)
            fail
        } catch (e: Exception) {
            partFile.delete()
            val fail = DownloadState.Failed(message = e.message ?: "Unexpected download error.")
            updateState(spec.id, fail)
            fail
        } finally {
            activeCalls.remove(spec.id)
        }
    }

    private suspend fun streamBodyToFile(
        specId: String,
        response: Response,
        partFile: File,
        append: Boolean,
        startBytes: Long,
        expectedTotalBytes: Long,
    ) = withContext(Dispatchers.IO) {
        val body = response.body
        var bytesWritten = startBytes
        var lastEmitNs = System.nanoTime()
        var lastBytesAtEmit = startBytes

        body.byteStream().use { input ->
            FileOutputStream(partFile, append).use { output ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    coroutineContext.ensureActive()
                    val read = input.read(buffer)
                    if (read <= 0) break
                    output.write(buffer, 0, read)
                    bytesWritten += read

                    val nowNs = System.nanoTime()
                    val elapsedNs = nowNs - lastEmitNs
                    if (elapsedNs >= PROGRESS_EMIT_INTERVAL_NS) {
                        val deltaBytes = bytesWritten - lastBytesAtEmit
                        val speed = ((deltaBytes * 1_000_000_000.0) / elapsedNs).toLong().coerceAtLeast(0L)
                        updateState(
                            specId,
                            DownloadState.Downloading(
                                bytesDownloaded = bytesWritten,
                                totalBytes = expectedTotalBytes,
                                bytesPerSecond = speed,
                            ),
                        )
                        lastEmitNs = nowNs
                        lastBytesAtEmit = bytesWritten
                    }
                }
                output.flush()
            }
        }

        updateState(
            specId,
            DownloadState.Downloading(
                bytesDownloaded = bytesWritten,
                totalBytes = maxOf(expectedTotalBytes, bytesWritten),
                bytesPerSecond = 0L,
            ),
        )
    }

    private fun parseTotalBytesFromPartial(
        response: Response,
        existingBytes: Long,
        fallbackTotal: Long,
    ): Long {
        val contentRange = response.header("Content-Range")
        if (contentRange != null && contentRange.contains('/')) {
            val totalPart = contentRange.substringAfter('/').trim()
            val parsed = totalPart.toLongOrNull()
            if (parsed != null && parsed > 0L) return parsed
        }
        val bodyLen = response.body.contentLength()
        return if (bodyLen > 0L) existingBytes + bodyLen else fallbackTotal
    }

    private fun isAllowedUrl(url: String): Boolean {
        if (url.startsWith("https://", ignoreCase = true)) return true
        if (allowLoopbackHttpForTests) {
            return url.startsWith("http://127.0.0.1", ignoreCase = true) ||
                url.startsWith("http://localhost", ignoreCase = true)
        }
        return false
    }

    private fun updateState(modelId: String, state: DownloadState) {
        _states.update { current -> current + (modelId to state) }
    }

    companion object {
        private const val PROGRESS_EMIT_INTERVAL_NS = 150_000_000L

        fun createOkHttpClient(offlinePolicy: StrictOfflinePolicy): OkHttpClient =
            OkHttpClient.Builder()
                .addInterceptor(StrictOfflineInterceptor(offlinePolicy))
                .connectTimeout(20, TimeUnit.SECONDS)
                .readTimeout(60, TimeUnit.SECONDS)
                .followRedirects(true)
                .followSslRedirects(true)
                .retryOnConnectionFailure(true)
                .build()
    }
}
