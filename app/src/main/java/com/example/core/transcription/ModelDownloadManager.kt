package com.example.core.transcription

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

data class DownloadProgress(
    val downloadedBytes: Long,
    val totalBytes: Long,
    val percent: Int
)

sealed interface ModelDownloadResult {
    data class Success(val modelFile: File, val sha256: String, val sizeBytes: Long) : ModelDownloadResult
    data class Failure(val error: LocalTranscriptionError) : ModelDownloadResult
}

/**
 * Resumable, streaming HTTPS downloader with disk-space check, SHA-256 verification,
 * and atomic rename into app-private model storage.
 */
class ModelDownloadManager(
    private val modelsDir: File,
    private val freeSpaceProvider: (File) -> Long = { dir ->
        if (!dir.exists()) dir.mkdirs()
        dir.usableSpace
    },
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()
) {

    init {
        if (!modelsDir.exists()) modelsDir.mkdirs()
    }

    fun getFinalModelFile(spec: ModelSpec): File {
        require(ModelRegistry.isSafeFileName(spec.fileName)) { "Unsafe model filename: ${spec.fileName}" }
        return File(modelsDir, spec.fileName)
    }

    fun getPartialModelFile(spec: ModelSpec): File {
        require(ModelRegistry.isSafeFileName(spec.fileName)) { "Unsafe model filename: ${spec.fileName}" }
        return File(modelsDir, "${spec.fileName}.part")
    }

    suspend fun downloadAndVerify(
        spec: ModelSpec,
        onProgress: (DownloadProgress) -> Unit,
        onVerifying: () -> Unit
    ): ModelDownloadResult = withContext(Dispatchers.IO) {
        if (!spec.downloadUrl.startsWith("https://", ignoreCase = true)) {
            return@withContext ModelDownloadResult.Failure(
                LocalTranscriptionError(
                    LocalTranscriptionErrorCode.DOWNLOAD_FAILED,
                    "Model downloads require a secure HTTPS URL."
                )
            )
        }
        if (!ModelRegistry.isSafeFileName(spec.fileName)) {
            return@withContext ModelDownloadResult.Failure(
                LocalTranscriptionError(
                    LocalTranscriptionErrorCode.DOWNLOAD_FAILED,
                    "Invalid model filename."
                )
            )
        }

        if (!modelsDir.exists() && !modelsDir.mkdirs()) {
            return@withContext ModelDownloadResult.Failure(
                LocalTranscriptionError(
                    LocalTranscriptionErrorCode.STORAGE_ERROR,
                    "Could not create private model storage directory."
                )
            )
        }

        val finalFile = getFinalModelFile(spec)
        val partFile = getPartialModelFile(spec)

        // Reserve extra safety margin (32 MiB) beyond remaining bytes to download.
        val existingBytes = if (partFile.exists()) partFile.length().coerceAtLeast(0L) else 0L
        val remainingNeeded = (spec.expectedSizeBytes - existingBytes).coerceAtLeast(0L) + STORAGE_SAFETY_MARGIN_BYTES
        val available = freeSpaceProvider(modelsDir)
        if (available in 1 until remainingNeeded) {
            val needMb = remainingNeeded / (1024 * 1024)
            val freeMb = available / (1024 * 1024)
            return@withContext ModelDownloadResult.Failure(
                LocalTranscriptionError(
                    LocalTranscriptionErrorCode.INSUFFICIENT_STORAGE,
                    "Not enough storage to download ${spec.displayName}. Need about $needMb MB free, but only $freeMb MB is available."
                )
            )
        }

        try {
            var resumeFrom = if (partFile.exists() && partFile.length() in 1 until spec.expectedSizeBytes) {
                partFile.length()
            } else {
                if (partFile.exists() && partFile.length() >= spec.expectedSizeBytes) {
                    // Attempt direct verification first if a complete .part file is already present.
                    onVerifying()
                    val existingHash = computeSha256(partFile)
                    if (existingHash.equals(spec.sha256, ignoreCase = true) &&
                        partFile.length() == spec.expectedSizeBytes
                    ) {
                        atomicReplace(partFile, finalFile)
                        return@withContext ModelDownloadResult.Success(finalFile, existingHash, finalFile.length())
                    }
                    partFile.delete()
                }
                0L
            }

            val reqBuilder = Request.Builder().url(spec.downloadUrl)
            if (resumeFrom > 0L) {
                reqBuilder.header("Range", "bytes=$resumeFrom-")
            }

            val call = client.newCall(reqBuilder.build())
            call.execute().use { response ->
                val code = response.code
                if (code == 416) {
                    // Requested range not satisfiable -> restart cleanly
                    partFile.delete()
                    return@withContext ModelDownloadResult.Failure(
                        LocalTranscriptionError(
                            LocalTranscriptionErrorCode.DOWNLOAD_FAILED,
                            "Partial download was out of sync with the server. Tap Download to restart cleanly."
                        )
                    )
                }
                if (!response.isSuccessful) {
                    return@withContext ModelDownloadResult.Failure(
                        LocalTranscriptionError(
                            LocalTranscriptionErrorCode.DOWNLOAD_FAILED,
                            "Model server returned HTTP $code. Please retry when online."
                        )
                    )
                }

                val isPartialContent = (code == 206 && resumeFrom > 0L)
                if (!isPartialContent && resumeFrom > 0L) {
                    // Server ignored Range header; start over to avoid corrupting the file.
                    resumeFrom = 0L
                }

                val body = response.body ?: return@withContext ModelDownloadResult.Failure(
                    LocalTranscriptionError(
                        LocalTranscriptionErrorCode.DOWNLOAD_FAILED,
                        "Empty response received from model server."
                    )
                )

                val totalBytes = if (spec.expectedSizeBytes > 0L) {
                    spec.expectedSizeBytes
                } else {
                    (resumeFrom + body.contentLength().coerceAtLeast(0L)).coerceAtLeast(1L)
                }

                var downloaded = resumeFrom
                var lastPercent = -1
                val buffer = ByteArray(64 * 1024)

                FileOutputStream(partFile, isPartialContent).use { out ->
                    body.byteStream().use { input ->
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val read = input.read(buffer)
                            if (read <= 0) break
                            out.write(buffer, 0, read)
                            downloaded += read
                            val pct = ((downloaded * 100L) / totalBytes).toInt().coerceIn(0, 100)
                            if (pct != lastPercent) {
                                lastPercent = pct
                                onProgress(DownloadProgress(downloaded, totalBytes, pct))
                            }
                        }
                        out.flush()
                    }
                }
            }

            currentCoroutineContext().ensureActive()
            onVerifying()

            val actualSize = partFile.length()
            if (spec.expectedSizeBytes > 0L && actualSize != spec.expectedSizeBytes) {
                partFile.delete()
                return@withContext ModelDownloadResult.Failure(
                    LocalTranscriptionError(
                        LocalTranscriptionErrorCode.CHECKSUM_MISMATCH,
                        "Downloaded model size mismatch (got $actualSize bytes, expected ${spec.expectedSizeBytes}). Please retry download."
                    )
                )
            }

            val actualHash = computeSha256(partFile)
            if (!actualHash.equals(spec.sha256, ignoreCase = true)) {
                partFile.delete()
                return@withContext ModelDownloadResult.Failure(
                    LocalTranscriptionError(
                        LocalTranscriptionErrorCode.CHECKSUM_MISMATCH,
                        "Model integrity verification failed (SHA-256 mismatch). Corrupted file was removed."
                    )
                )
            }

            atomicReplace(partFile, finalFile)
            ModelDownloadResult.Success(finalFile, actualHash, finalFile.length())
        } catch (ce: CancellationException) {
            // Keep .part file so the user can resume cleanly next time!
            throw ce
        } catch (io: IOException) {
            val message = io.message.orEmpty()
            val isNoSpace = message.contains("ENOSPC", ignoreCase = true) ||
                message.contains("No space left", ignoreCase = true)
            if (isNoSpace) {
                ModelDownloadResult.Failure(
                    LocalTranscriptionError(
                        LocalTranscriptionErrorCode.INSUFFICIENT_STORAGE,
                        "Device ran out of storage while downloading ${spec.displayName}. Free up space and retry."
                    )
                )
            } else {
                ModelDownloadResult.Failure(
                    LocalTranscriptionError(
                        LocalTranscriptionErrorCode.NETWORK_UNAVAILABLE,
                        "Download interrupted (${io.message ?: "network error"}). Progress was saved so you can resume."
                    )
                )
            }
        } catch (t: Throwable) {
            ModelDownloadResult.Failure(
                LocalTranscriptionError(
                    LocalTranscriptionErrorCode.UNKNOWN,
                    "Unexpected download error: ${t.message ?: t.javaClass.simpleName}"
                )
            )
        }
    }

    private fun atomicReplace(tempFile: File, targetFile: File) {
        if (targetFile.exists()) {
            targetFile.delete()
        }
        if (!tempFile.renameTo(targetFile)) {
            tempFile.copyTo(targetFile, overwrite = true)
            tempFile.delete()
        }
    }

    companion object {
        const val STORAGE_SAFETY_MARGIN_BYTES = 32L * 1024L * 1024L

        fun computeSha256(file: File): String {
            val digest = MessageDigest.getInstance("SHA-256")
            val buffer = ByteArray(64 * 1024)
            FileInputStream(file).use { input ->
                while (true) {
                    val read = input.read(buffer)
                    if (read <= 0) break
                    digest.update(buffer, 0, read)
                }
            }
            return digest.digest().joinToString("") { "%02x".format(it) }
        }
    }
}
