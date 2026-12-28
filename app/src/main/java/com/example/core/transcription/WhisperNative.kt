package com.example.core.transcription

/**
 * Callback interface invoked from C++ JNI during whisper.cpp decoding.
 * Method signature `(III)V` is referenced directly by `whisper_jni.cpp`.
 */
fun interface WhisperProgressListener {
    fun onProgress(percent: Int, chunkIndex: Int, chunkCount: Int)
}

/**
 * Safe JNI gateway to `libwhisper_jni.so` (whisper.cpp v1.9.6 CPU build).
 */
object WhisperNative {

    const val STATUS_OK = 0
    const val STATUS_CANCELLED = 1
    const val STATUS_MODEL_NOT_LOADED = 2
    const val STATUS_FILE_ERROR = 3
    const val STATUS_INIT_FAILED = 4
    const val STATUS_TRANSCRIBE_FAILED = 5
    const val STATUS_INVALID_ARGUMENT = 6
    const val STATUS_OUT_OF_MEMORY = 7

    private val loadAttemptedAndSucceeded: Boolean by lazy {
        runCatching {
            System.loadLibrary("whisper_jni")
            true
        }.getOrElse {
            lastLoadError = it.message ?: it.javaClass.simpleName
            false
        }
    }

    @Volatile
    private var lastLoadError: String? = null

    fun isAvailable(): Boolean = loadAttemptedAndSucceeded

    fun getLoadError(): String? = lastLoadError

    fun loadModel(modelPath: String): Int {
        if (!loadAttemptedAndSucceeded) return STATUS_INIT_FAILED
        return nativeLoadModel(modelPath)
    }

    fun releaseModel() {
        if (!loadAttemptedAndSucceeded) return
        nativeReleaseModel()
    }

    fun requestCancel() {
        if (!loadAttemptedAndSucceeded) return
        nativeRequestCancel()
    }

    fun isModelLoaded(): Boolean {
        if (!loadAttemptedAndSucceeded) return false
        return nativeIsModelLoaded()
    }

    fun isMultilingual(): Boolean {
        if (!loadAttemptedAndSucceeded) return false
        return nativeIsMultilingual()
    }

    fun getModelType(): String {
        if (!loadAttemptedAndSucceeded) return ""
        return nativeGetModelType()
    }

    fun getVersion(): String {
        if (!loadAttemptedAndSucceeded) return "unavailable"
        return nativeGetVersion()
    }

    fun getSystemInfo(): String {
        if (!loadAttemptedAndSucceeded) return ""
        return nativeGetSystemInfo()
    }

    fun getLastError(): String {
        if (!loadAttemptedAndSucceeded) return lastLoadError ?: "Native library libwhisper_jni.so failed to load."
        return nativeGetLastError()
    }

    fun transcribePcmFile(
        pcmFilePath: String,
        language: String,
        autoDetect: Boolean,
        nThreads: Int,
        useTokenTimestamps: Boolean,
        progressListener: WhisperProgressListener?
    ): String {
        if (!loadAttemptedAndSucceeded) {
            return "__ERR__:$STATUS_INIT_FAILED:${lastLoadError ?: "Native library unavailable."}"
        }
        return nativeTranscribePcmFile(
            pcmFilePath = pcmFilePath,
            language = language,
            autoDetect = autoDetect,
            nThreads = nThreads,
            useTokenTimestamps = useTokenTimestamps,
            progressListener = progressListener
        )
    }

    private external fun nativeLoadModel(modelPath: String): Int
    private external fun nativeReleaseModel()
    private external fun nativeRequestCancel()
    private external fun nativeIsModelLoaded(): Boolean
    private external fun nativeIsMultilingual(): Boolean
    private external fun nativeGetModelType(): String
    private external fun nativeGetVersion(): String
    private external fun nativeGetSystemInfo(): String
    private external fun nativeGetLastError(): String
    private external fun nativeTranscribePcmFile(
        pcmFilePath: String,
        language: String,
        autoDetect: Boolean,
        nThreads: Int,
        useTokenTimestamps: Boolean,
        progressListener: WhisperProgressListener?
    ): String
}
