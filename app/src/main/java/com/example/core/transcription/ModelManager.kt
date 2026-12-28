package com.example.core.transcription

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.StatFs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Manages installed on-device Whisper models in app-private storage (`filesDir/whisper_models`).
 * Models persist across app updates and are never downloaded without explicit user action.
 */
class ModelManager(
    private val context: Context,
    private val modelsDir: File = File(context.filesDir, "whisper_models"),
    private val downloadManager: ModelDownloadManager = ModelDownloadManager(modelsDir)
) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val stateMutex = Mutex()
    private val activeDownloads = mutableMapOf<String, Job>()
    private val inUseModelIds = mutableSetOf<String>()

    private val _statuses = MutableStateFlow<Map<String, ModelStatusInfo>>(
        ModelRegistry.MODELS.associate { it.id to ModelStatusInfo(it, ModelState.NOT_DOWNLOADED) }
    )
    val statuses: StateFlow<Map<String, ModelStatusInfo>> = _statuses.asStateFlow()

    init {
        if (!modelsDir.exists()) modelsDir.mkdirs()
        scope.launch { refreshAllStatuses(verifyChecksums = false) }
    }

    fun getModelsDirectory(): File {
        if (!modelsDir.exists()) modelsDir.mkdirs()
        return modelsDir
    }

    fun getAvailableStorageBytes(): Long {
        return runCatching {
            val dir = getModelsDirectory()
            val stat = StatFs(dir.absolutePath)
            stat.availableBytes
        }.getOrElse { getModelsDirectory().usableSpace }
    }

    fun getTotalInstalledBytes(): Long {
        return _statuses.value.values
            .filter { it.state == ModelState.INSTALLED }
            .sumOf { File(it.localPath ?: "").takeIf(File::exists)?.length() ?: it.spec.expectedSizeBytes }
    }

    fun isNetworkAvailable(): Boolean {
        return runCatching {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return false
            val net = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(net) ?: return false
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        }.getOrDefault(false)
    }

    fun isUnmeteredNetwork(): Boolean {
        return runCatching {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return false
            val net = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(net) ?: return false
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
        }.getOrDefault(false)
    }

    fun getModelFileIfReady(modelId: String): File? {
        val spec = ModelRegistry.findById(modelId) ?: return null
        val file = downloadManager.getFinalModelFile(spec)
        if (!file.exists()) return null
        if (spec.expectedSizeBytes > 0L && file.length() != spec.expectedSizeBytes) return null
        return file
    }

    fun isModelInstalled(modelId: String): Boolean = getModelFileIfReady(modelId) != null

    suspend fun setModelInUse(modelId: String, inUse: Boolean) {
        stateMutex.withLock {
            if (inUse) inUseModelIds.add(modelId) else inUseModelIds.remove(modelId)
        }
        _statuses.update { map ->
            val current = map[modelId] ?: return@update map
            map + (modelId to current.copy(isInUse = inUse))
        }
    }

    suspend fun refreshAllStatuses(verifyChecksums: Boolean = false) = withContext(Dispatchers.IO) {
        val currentMap = _statuses.value.toMutableMap()
        val inUseCopy = stateMutex.withLock { inUseModelIds.toSet() }
        val activeCopy = stateMutex.withLock { activeDownloads.keys.toSet() }

        for (spec in ModelRegistry.MODELS) {
            if (spec.id in activeCopy) continue
            val finalFile = downloadManager.getFinalModelFile(spec)
            val partFile = downloadManager.getPartialModelFile(spec)

            val info = when {
                finalFile.exists() -> {
                    val length = finalFile.length()
                    if (length != spec.expectedSizeBytes) {
                        ModelStatusInfo(
                            spec = spec,
                            state = ModelState.CORRUPTED,
                            downloadedBytes = length,
                            localPath = finalFile.absolutePath,
                            lastError = "File size mismatch ($length of ${spec.expectedSizeBytes} bytes). Delete and re-download.",
                            isInUse = spec.id in inUseCopy
                        )
                    } else if (verifyChecksums) {
                        val hash = runCatching { ModelDownloadManager.computeSha256(finalFile) }.getOrNull()
                        if (hash.equals(spec.sha256, ignoreCase = true)) {
                            ModelStatusInfo(
                                spec = spec,
                                state = ModelState.INSTALLED,
                                downloadedBytes = length,
                                progressPercent = 100,
                                localPath = finalFile.absolutePath,
                                verifiedSha256 = hash,
                                isInUse = spec.id in inUseCopy
                            )
                        } else {
                            ModelStatusInfo(
                                spec = spec,
                                state = ModelState.CORRUPTED,
                                downloadedBytes = length,
                                localPath = finalFile.absolutePath,
                                lastError = "SHA-256 verification failed. Delete and re-download.",
                                isInUse = spec.id in inUseCopy
                            )
                        }
                    } else {
                        ModelStatusInfo(
                            spec = spec,
                            state = ModelState.INSTALLED,
                            downloadedBytes = length,
                            progressPercent = 100,
                            localPath = finalFile.absolutePath,
                            verifiedSha256 = currentMap[spec.id]?.verifiedSha256,
                            isInUse = spec.id in inUseCopy
                        )
                    }
                }
                partFile.exists() && partFile.length() > 0L -> {
                    val partLen = partFile.length()
                    val pct = ((partLen * 100L) / spec.expectedSizeBytes.coerceAtLeast(1L)).toInt().coerceIn(0, 99)
                    ModelStatusInfo(
                        spec = spec,
                        state = ModelState.NOT_DOWNLOADED,
                        downloadedBytes = partLen,
                        progressPercent = pct,
                        lastError = "Paused download (${pct}%). Tap Download to resume."
                    )
                }
                else -> ModelStatusInfo(spec = spec, state = ModelState.NOT_DOWNLOADED)
            }
            currentMap[spec.id] = info
        }
        _statuses.value = currentMap
    }

    suspend fun verifyInstalledModel(modelId: String): Result<File> = withContext(Dispatchers.IO) {
        val spec = ModelRegistry.findById(modelId)
            ?: return@withContext Result.failure(IllegalArgumentException("Unknown model: $modelId"))
        val file = downloadManager.getFinalModelFile(spec)
        if (!file.exists()) {
            refreshAllStatuses(verifyChecksums = false)
            return@withContext Result.failure(IllegalStateException("${spec.displayName} is not installed."))
        }
        if (file.length() != spec.expectedSizeBytes) {
            markCorrupted(spec, "Model file is incomplete or corrupted.")
            return@withContext Result.failure(IllegalStateException("Model file size does not match expected size."))
        }
        val hash = runCatching { ModelDownloadManager.computeSha256(file) }.getOrNull()
        if (!hash.equals(spec.sha256, ignoreCase = true)) {
            markCorrupted(spec, "Model SHA-256 verification failed. Delete and re-download.")
            return@withContext Result.failure(IllegalStateException("Model SHA-256 checksum mismatch."))
        }
        _statuses.update { map ->
            val current = map[modelId] ?: ModelStatusInfo(spec, ModelState.INSTALLED)
            map + (modelId to current.copy(
                state = ModelState.INSTALLED,
                downloadedBytes = file.length(),
                progressPercent = 100,
                localPath = file.absolutePath,
                verifiedSha256 = hash,
                lastError = null
            ))
        }
        Result.success(file)
    }

    fun startDownload(
        modelId: String,
        allowMobileData: Boolean,
        onComplete: ((ModelDownloadResult) -> Unit)? = null
    ) {
        val spec = ModelRegistry.findById(modelId) ?: return
        if (!isNetworkAvailable()) {
            _statuses.update { map ->
                val cur = map[modelId] ?: ModelStatusInfo(spec, ModelState.ERROR)
                map + (modelId to cur.copy(
                    state = ModelState.ERROR,
                    lastError = "You are offline. Connect to Wi-Fi or the internet to download this model."
                ))
            }
            onComplete?.invoke(
                ModelDownloadResult.Failure(
                    LocalTranscriptionError(
                        LocalTranscriptionErrorCode.NETWORK_UNAVAILABLE,
                        "No internet connection available for model download."
                    )
                )
            )
            return
        }
        if (!allowMobileData && !isUnmeteredNetwork()) {
            val msg = "Model downloads are set to Wi-Fi only. Enable mobile data downloads in Settings to continue."
            _statuses.update { map ->
                val cur = map[modelId] ?: ModelStatusInfo(spec, ModelState.ERROR)
                map + (modelId to cur.copy(state = ModelState.ERROR, lastError = msg))
            }
            onComplete?.invoke(
                ModelDownloadResult.Failure(
                    LocalTranscriptionError(LocalTranscriptionErrorCode.NETWORK_UNAVAILABLE, msg)
                )
            )
            return
        }

        scope.launch {
            val alreadyRunning = stateMutex.withLock { activeDownloads.containsKey(modelId) }
            if (alreadyRunning) return@launch

            val job = scope.launch {
                _statuses.update { map ->
                    val cur = map[modelId] ?: ModelStatusInfo(spec, ModelState.DOWNLOADING)
                    map + (modelId to cur.copy(
                        state = ModelState.DOWNLOADING,
                        lastError = null
                    ))
                }

                val result = try {
                    downloadManager.downloadAndVerify(
                        spec = spec,
                        onProgress = { prog ->
                            _statuses.update { map ->
                                val cur = map[modelId] ?: ModelStatusInfo(spec, ModelState.DOWNLOADING)
                                map + (modelId to cur.copy(
                                    state = ModelState.DOWNLOADING,
                                    downloadedBytes = prog.downloadedBytes,
                                    totalBytes = prog.totalBytes,
                                    progressPercent = prog.percent,
                                    lastError = null
                                ))
                            }
                        },
                        onVerifying = {
                            _statuses.update { map ->
                                val cur = map[modelId] ?: ModelStatusInfo(spec, ModelState.VERIFYING)
                                map + (modelId to cur.copy(
                                    state = ModelState.VERIFYING,
                                    progressPercent = 100,
                                    lastError = null
                                ))
                            }
                        }
                    )
                } catch (ce: CancellationException) {
                    val partLen = downloadManager.getPartialModelFile(spec).takeIf(File::exists)?.length() ?: 0L
                    val pct = ((partLen * 100L) / spec.expectedSizeBytes.coerceAtLeast(1L)).toInt().coerceIn(0, 99)
                    _statuses.update { map ->
                        map + (modelId to ModelStatusInfo(
                            spec = spec,
                            state = ModelState.NOT_DOWNLOADED,
                            downloadedBytes = partLen,
                            progressPercent = pct,
                            lastError = "Download paused (${pct}%). Tap Download to resume."
                        ))
                    }
                    throw ce
                } finally {
                    stateMutex.withLock { activeDownloads.remove(modelId) }
                }

                when (result) {
                    is ModelDownloadResult.Success -> {
                        _statuses.update { map ->
                            map + (modelId to ModelStatusInfo(
                                spec = spec,
                                state = ModelState.INSTALLED,
                                downloadedBytes = result.sizeBytes,
                                totalBytes = result.sizeBytes,
                                progressPercent = 100,
                                localPath = result.modelFile.absolutePath,
                                verifiedSha256 = result.sha256,
                                lastError = null
                            ))
                        }
                    }
                    is ModelDownloadResult.Failure -> {
                        val partLen = downloadManager.getPartialModelFile(spec).takeIf(File::exists)?.length() ?: 0L
                        val pct = ((partLen * 100L) / spec.expectedSizeBytes.coerceAtLeast(1L)).toInt().coerceIn(0, 99)
                        _statuses.update { map ->
                            map + (modelId to ModelStatusInfo(
                                spec = spec,
                                state = ModelState.ERROR,
                                downloadedBytes = partLen,
                                progressPercent = pct,
                                lastError = result.error.message
                            ))
                        }
                    }
                }
                onComplete?.invoke(result)
            }

            stateMutex.withLock { activeDownloads[modelId] = job }
        }
    }

    fun cancelDownload(modelId: String) {
        scope.launch {
            val job = stateMutex.withLock { activeDownloads.remove(modelId) }
            job?.cancel()
        }
    }

    suspend fun deleteModel(modelId: String): Result<Unit> = withContext(Dispatchers.IO) {
        val spec = ModelRegistry.findById(modelId)
            ?: return@withContext Result.failure(IllegalArgumentException("Unknown model: $modelId"))

        val isInUse = stateMutex.withLock { modelId in inUseModelIds }
        if (isInUse) {
            return@withContext Result.failure(
                IllegalStateException("Cannot delete ${spec.displayName} while it is actively transcribing.")
            )
        }

        // Cancel any active download for this model first
        stateMutex.withLock { activeDownloads.remove(modelId) }?.cancel()

        _statuses.update { map ->
            val cur = map[modelId] ?: ModelStatusInfo(spec, ModelState.DELETING)
            map + (modelId to cur.copy(state = ModelState.DELETING))
        }

        val finalFile = downloadManager.getFinalModelFile(spec)
        val partFile = downloadManager.getPartialModelFile(spec)
        val deletedFinal = !finalFile.exists() || finalFile.delete()
        if (partFile.exists()) partFile.delete()

        if (!deletedFinal) {
            refreshAllStatuses(verifyChecksums = false)
            return@withContext Result.failure(IllegalStateException("Could not delete model file."))
        }

        _statuses.update { map ->
            map + (modelId to ModelStatusInfo(spec = spec, state = ModelState.NOT_DOWNLOADED))
        }
        Result.success(Unit)
    }

    suspend fun cleanTempPartialFiles() = withContext(Dispatchers.IO) {
        val activeCopy = stateMutex.withLock { activeDownloads.keys.toSet() }
        for (spec in ModelRegistry.MODELS) {
            if (spec.id in activeCopy) continue
            val part = downloadManager.getPartialModelFile(spec)
            if (part.exists() && part.length() == 0L) part.delete()
        }
    }

    private fun markCorrupted(spec: ModelSpec, reason: String) {
        _statuses.update { map ->
            val file = downloadManager.getFinalModelFile(spec)
            map + (spec.id to ModelStatusInfo(
                spec = spec,
                state = ModelState.CORRUPTED,
                downloadedBytes = if (file.exists()) file.length() else 0L,
                localPath = file.absolutePath,
                lastError = reason
            ))
        }
    }
}
