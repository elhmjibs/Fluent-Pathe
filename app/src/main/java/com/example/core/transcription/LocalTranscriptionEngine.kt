package com.example.core.transcription

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

sealed interface EngineTranscribeOutcome {
    data class Success(val result: LocalTranscriptionResult) : EngineTranscribeOutcome
    data class Failure(val error: LocalTranscriptionError) : EngineTranscribeOutcome
}

/**
 * Thread-safe orchestrator around [WhisperNative].
 *
 * Guarantees:
 * - Single active Whisper model in memory at a time (mutex-guarded).
 * - Never silently falls back to a different model or cloud API on error.
 * - Cleanly supports cancellation and releases native model memory when requested.
 */
class LocalTranscriptionEngine(
    private val modelManager: ModelManager
) {
    private val engineMutex = Mutex()

    @Volatile
    private var activeModelId: String? = null

    fun requestCancel() {
        WhisperNative.requestCancel()
    }

    suspend fun releaseIdleModel() {
        if (engineMutex.tryLock()) {
            try {
                val prev = activeModelId
                WhisperNative.releaseModel()
                activeModelId = null
                if (prev != null) {
                    modelManager.setModelInUse(prev, false)
                }
            } finally {
                engineMutex.unlock()
            }
        }
    }

    suspend fun transcribe(
        pcmFile: File,
        modelSpec: ModelSpec,
        language: String,
        autoDetect: Boolean,
        threads: Int,
        useTokenTimestamps: Boolean = true,
        onProgress: (Int) -> Unit = {}
    ): EngineTranscribeOutcome = withContext(Dispatchers.IO) {
        if (!WhisperNative.isAvailable()) {
            return@withContext EngineTranscribeOutcome.Failure(
                LocalTranscriptionError(
                    LocalTranscriptionErrorCode.NATIVE_UNAVAILABLE,
                    "On-device Whisper engine could not be loaded on this device architecture (${WhisperNative.getLoadError() ?: "unsupported ABI"})."
                )
            )
        }

        if (!pcmFile.exists() || pcmFile.length() == 0L) {
            return@withContext EngineTranscribeOutcome.Failure(
                LocalTranscriptionError(
                    LocalTranscriptionErrorCode.EMPTY_AUDIO,
                    "Preprocessed audio file is missing or empty."
                )
            )
        }

        engineMutex.lock()
        var markedInUse = false
        try {
            val modelFile = modelManager.getModelFileIfReady(modelSpec.id)
                ?: return@withContext EngineTranscribeOutcome.Failure(
                    LocalTranscriptionError(
                        LocalTranscriptionErrorCode.MODEL_NOT_INSTALLED,
                        "${modelSpec.displayName} is not downloaded yet."
                    )
                )

            modelManager.setModelInUse(modelSpec.id, true)
            markedInUse = true

            // Load or switch model strictly under mutex
            if (activeModelId != modelSpec.id || !WhisperNative.isModelLoaded()) {
                val loadStatus = WhisperNative.loadModel(modelFile.absolutePath)
                if (loadStatus != WhisperNative.STATUS_OK) {
                    activeModelId = null
                    val errText = WhisperNative.getLastError()
                    val code = when (loadStatus) {
                        WhisperNative.STATUS_OUT_OF_MEMORY -> LocalTranscriptionErrorCode.INSUFFICIENT_MEMORY
                        WhisperNative.STATUS_FILE_ERROR -> LocalTranscriptionErrorCode.MODEL_CORRUPTED
                        else -> LocalTranscriptionErrorCode.MODEL_INIT_FAILED
                    }
                    return@withContext EngineTranscribeOutcome.Failure(
                        LocalTranscriptionError(code, errText.ifBlank { "Failed to initialize ${modelSpec.displayName}." })
                    )
                }
                activeModelId = modelSpec.id
            }

            val rawResponse = WhisperNative.transcribePcmFile(
                pcmFilePath = pcmFile.absolutePath,
                language = if (modelSpec.isMultilingual) language else "en",
                autoDetect = modelSpec.isMultilingual && autoDetect,
                nThreads = threads,
                useTokenTimestamps = useTokenTimestamps,
                progressListener = { percent, _, _ -> onProgress(percent) }
            )

            if (rawResponse.startsWith("__ERR__:")) {
                val parts = rawResponse.split(":", limit = 3)
                val statusInt = parts.getOrNull(1)?.toIntOrNull() ?: WhisperNative.STATUS_TRANSCRIBE_FAILED
                val message = parts.getOrNull(2).orEmpty().ifBlank { WhisperNative.getLastError() }
                val code = when (statusInt) {
                    WhisperNative.STATUS_CANCELLED -> LocalTranscriptionErrorCode.CANCELLED
                    WhisperNative.STATUS_OUT_OF_MEMORY -> LocalTranscriptionErrorCode.INSUFFICIENT_MEMORY
                    WhisperNative.STATUS_MODEL_NOT_LOADED -> LocalTranscriptionErrorCode.MODEL_INIT_FAILED
                    WhisperNative.STATUS_FILE_ERROR -> LocalTranscriptionErrorCode.MEDIA_DECODE_FAILED
                    WhisperNative.STATUS_INVALID_ARGUMENT -> LocalTranscriptionErrorCode.EMPTY_AUDIO
                    else -> LocalTranscriptionErrorCode.NATIVE_TRANSCRIBE_FAILED
                }
                return@withContext EngineTranscribeOutcome.Failure(LocalTranscriptionError(code, message))
            }

            val parsedRaw = TranscriptPostProcessor.parseRawJson(rawResponse).getOrElse { err ->
                return@withContext EngineTranscribeOutcome.Failure(
                    LocalTranscriptionError(
                        LocalTranscriptionErrorCode.NATIVE_TRANSCRIBE_FAILED,
                        "Could not parse native transcription output: ${err.message}"
                    )
                )
            }

            val processed = TranscriptPostProcessor.buildResult(parsedRaw, modelSpec)
            if (processed.cues.isEmpty()) {
                return@withContext EngineTranscribeOutcome.Failure(
                    LocalTranscriptionError(
                        LocalTranscriptionErrorCode.NO_SPEECH_DETECTED,
                        "No clear speech was detected in this recording. Check the audio volume or try a different model."
                    )
                )
            }

            EngineTranscribeOutcome.Success(processed)
        } catch (ce: CancellationException) {
            WhisperNative.requestCancel()
            throw ce
        } finally {
            if (markedInUse) {
                modelManager.setModelInUse(modelSpec.id, false)
            }
            engineMutex.unlock()
        }
    }
}
