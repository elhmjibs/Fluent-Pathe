package com.example.core.transcription

/**
 * Explicit timing provenance for every saved transcript cue.
 *
 * HONESTY CONTRACT:
 * - whisper.cpp token_timestamps produces [ENGINE_TOKEN_DERIVED], never [FORCED_ALIGNMENT].
 * - [FORCED_ALIGNMENT] is reserved for genuine forced-alignment tools (e.g., WebVTT inline
 *   timestamps from an aligner, or a dedicated alignment model).
 * - [CAPTION_TRACK_WORDS] is per-word timing supplied by a caption track itself
 *   (e.g. YouTube ASR segment offsets) — real, but not forced alignment.
 * - [SENTENCE_ONLY] indicates real sentence/cue timestamps without reliable per-word boundaries.
 * - [UNTIMED] indicates plain text with no genuine media timestamps.
 */
enum class TimingProvenance(val label: String, val badgeText: String) {
    ENGINE_TOKEN_DERIVED("Whisper token timing", "Word timing (Whisper tokens)"),
    FORCED_ALIGNMENT("Forced alignment", "Word timing (aligned)"),
    CAPTION_TRACK_WORDS("Caption-track word timing", "Word timing (YouTube captions)"),
    SENTENCE_ONLY("Sentence timing only", "Sentence sync"),
    UNTIMED("Untimed text", "Untimed text");

    companion object {
        fun fromString(raw: String?): TimingProvenance {
            return entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: SENTENCE_ONLY
        }
    }
}

enum class ModelState(val label: String) {
    NOT_DOWNLOADED("Not downloaded"),
    DOWNLOADING("Downloading"),
    VERIFYING("Verifying"),
    INSTALLED("Installed"),
    CORRUPTED("Corrupted"),
    DELETING("Deleting"),
    ERROR("Error")
}

enum class ModelProfile(val label: String) {
    LIGHTWEIGHT("Lightweight"),
    BALANCED("Balanced"),
    HIGH_QUALITY("Higher quality")
}

data class ModelSpec(
    val id: String,
    val displayName: String,
    val fileName: String,
    val downloadUrl: String,
    val sha256: String,
    val expectedSizeBytes: Long,
    val languageSupport: String,
    val isEnglishOnly: Boolean,
    val isMultilingual: Boolean,
    val profile: ModelProfile,
    val recommendedRamMb: Int,
    val recommendedFor: String,
    val isDefault: Boolean = false
) {
    val sizeMb: Double get() = expectedSizeBytes / (1024.0 * 1024.0)
}

data class ModelStatusInfo(
    val spec: ModelSpec,
    val state: ModelState,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = spec.expectedSizeBytes,
    val progressPercent: Int = 0,
    val localPath: String? = null,
    val verifiedSha256: String? = null,
    val lastError: String? = null,
    val isInUse: Boolean = false
) {
    val isUsable: Boolean get() = state == ModelState.INSTALLED && !localPath.isNullOrBlank()
}

enum class TranscriptionStage(val label: String, val isTerminal: Boolean = false) {
    IDLE("Idle"),
    DOWNLOADING_MODEL("Downloading model"),
    VERIFYING_MODEL("Verifying model"),
    PREPARING_MEDIA("Preparing media"),
    EXTRACTING_AUDIO("Extracting audio"),
    TRANSCRIBING("Transcribing on device"),
    PROCESSING_TIMESTAMPS("Processing timestamps"),
    SAVING_TRANSCRIPT("Saving transcript"),
    COMPLETED("Completed", isTerminal = true),
    FAILED("Failed", isTerminal = true),
    CANCELLED("Cancelled", isTerminal = true)
}

data class TranscriptionProgress(
    val materialId: Long = -1L,
    val stage: TranscriptionStage = TranscriptionStage.IDLE,
    val progressPercent: Int = 0,
    val message: String = "",
    val modelId: String = "",
    val detectedLanguage: String? = null,
    val timingProvenance: TimingProvenance? = null,
    val errorCode: String? = null,
    val errorMessage: String? = null,
    val cueCount: Int = 0,
    val wordTimedCueCount: Int = 0,
    val elapsedMs: Long = 0L
) {
    val isActive: Boolean
        get() = stage != TranscriptionStage.IDLE && !stage.isTerminal
}

enum class LocalTranscriptionErrorCode {
    MODEL_NOT_INSTALLED,
    MODEL_CORRUPTED,
    MODEL_INIT_FAILED,
    NETWORK_UNAVAILABLE,
    DOWNLOAD_FAILED,
    CHECKSUM_MISMATCH,
    INSUFFICIENT_STORAGE,
    INSUFFICIENT_MEMORY,
    UNSUPPORTED_MEDIA,
    MISSING_AUDIO_TRACK,
    MEDIA_DECODE_FAILED,
    EMPTY_AUDIO,
    NO_SPEECH_DETECTED,
    NATIVE_UNAVAILABLE,
    NATIVE_TRANSCRIBE_FAILED,
    STORAGE_ERROR,
    CANCELLED,
    UNKNOWN
}

data class LocalTranscriptionError(
    val code: LocalTranscriptionErrorCode,
    val message: String,
    val recoverable: Boolean = true
)

data class RawWhisperToken(
    val text: String,
    val id: Int,
    val probability: Float,
    val timestampProbability: Float,
    val timestampProbabilitySum: Float,
    val startMs: Long,
    val endMs: Long
)

data class RawWhisperSegment(
    val startMs: Long,
    val endMs: Long,
    val text: String,
    val noSpeechProb: Float,
    val tokens: List<RawWhisperToken>
)

data class RawWhisperOutput(
    val language: String,
    val autoDetected: Boolean,
    val durationMs: Long,
    val elapsedMs: Long,
    val threadsUsed: Int,
    val tokenTimestampsEnabled: Boolean,
    val modelType: String,
    val whisperVersion: String,
    val multilingual: Boolean,
    val segments: List<RawWhisperSegment>
)

data class ProcessedWord(
    val orderIndex: Int,
    val word: String,
    val startMs: Long,
    val endMs: Long,
    val confidence: Float = 0f
)

data class ProcessedCue(
    val orderIndex: Int,
    val startMs: Long,
    val endMs: Long,
    val text: String,
    val provenance: TimingProvenance,
    val words: List<ProcessedWord> = emptyList()
)

data class LocalTranscriptionResult(
    val cues: List<ProcessedCue>,
    val overallProvenance: TimingProvenance,
    val detectedLanguage: String,
    val autoDetected: Boolean,
    val audioDurationMs: Long,
    val elapsedMs: Long,
    val modelId: String,
    val modelDisplayName: String,
    val engineVersion: String,
    val warnings: List<String> = emptyList()
)

data class LanguageOption(
    val code: String,
    val label: String
)

object SupportedLanguages {
    val ENGLISH = LanguageOption("en", "English")
    val ALL: List<LanguageOption> = listOf(
        LanguageOption("en", "English"),
        LanguageOption("ar", "Arabic"),
        LanguageOption("es", "Spanish"),
        LanguageOption("fr", "French"),
        LanguageOption("de", "German"),
        LanguageOption("it", "Italian"),
        LanguageOption("pt", "Portuguese"),
        LanguageOption("ru", "Russian"),
        LanguageOption("tr", "Turkish"),
        LanguageOption("hi", "Hindi"),
        LanguageOption("zh", "Chinese"),
        LanguageOption("ja", "Japanese"),
        LanguageOption("ko", "Korean")
    )

    fun labelFor(code: String): String {
        if (code.equals("auto", ignoreCase = true)) return "Auto-detect"
        return ALL.firstOrNull { it.code.equals(code, ignoreCase = true) }?.label ?: code.uppercase()
    }
}
