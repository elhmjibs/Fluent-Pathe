package com.example.core.transcription

/**
 * Registry of verified official GGML Whisper models hosted on Hugging Face
 * (`https://huggingface.co/ggerganov/whisper.cpp`).
 *
 * Every byte size and SHA-256 digest below was verified directly against the
 * Hugging Face repository metadata before integration. Models are NEVER bundled
 * inside the APK; they are downloaded explicitly by the user into app-private storage.
 */
object ModelRegistry {

    const val DEFAULT_MODEL_ID = "ggml-base.en-q5_1"
    const val REPOSITORY_URL = "https://huggingface.co/ggerganov/whisper.cpp"

    val MODELS: List<ModelSpec> = listOf(
        ModelSpec(
            id = "ggml-base.en-q5_1",
            displayName = "Base English (Q5_1)",
            fileName = "ggml-base.en-q5_1.bin",
            downloadUrl = "https://huggingface.co/ggerganov/whisper.cpp/resolve/main/ggml-base.en-q5_1.bin",
            sha256 = "4baf70dd0d7c4247ba2b81fafd9c01005ac77c2f9ef064e00dcf195d0e2fdd2f",
            expectedSizeBytes = 59_721_011L,
            languageSupport = "English only",
            isEnglishOnly = true,
            isMultilingual = false,
            profile = ModelProfile.BALANCED,
            recommendedRamMb = 388,
            recommendedFor = "Best balance of English accuracy, speed, and download size.",
            isDefault = true
        ),
        ModelSpec(
            id = "ggml-tiny.en-q5_1",
            displayName = "Tiny English (Q5_1)",
            fileName = "ggml-tiny.en-q5_1.bin",
            downloadUrl = "https://huggingface.co/ggerganov/whisper.cpp/resolve/main/ggml-tiny.en-q5_1.bin",
            sha256 = "c77c5766f1cef09b6b7d47f21b546cbddd4157886b3b5d6d4f709e91e66c7c2b",
            expectedSizeBytes = 32_166_155L,
            languageSupport = "English only",
            isEnglishOnly = true,
            isMultilingual = false,
            profile = ModelProfile.LIGHTWEIGHT,
            recommendedRamMb = 273,
            recommendedFor = "Fastest transcription for low-RAM or older phones."
        ),
        ModelSpec(
            id = "ggml-base-q5_1",
            displayName = "Base Multilingual (Q5_1)",
            fileName = "ggml-base-q5_1.bin",
            downloadUrl = "https://huggingface.co/ggerganov/whisper.cpp/resolve/main/ggml-base-q5_1.bin",
            sha256 = "422f1ae452ade6f30a004d7e5c6a43195e4433bc370bf23fac9cc591f01a8898",
            expectedSizeBytes = 59_707_625L,
            languageSupport = "99 languages + auto-detect",
            isEnglishOnly = false,
            isMultilingual = true,
            profile = ModelProfile.BALANCED,
            recommendedRamMb = 388,
            recommendedFor = "Use when videos mix English with Arabic or other languages."
        ),
        ModelSpec(
            id = "ggml-small.en-q5_1",
            displayName = "Small English (Q5_1)",
            fileName = "ggml-small.en-q5_1.bin",
            downloadUrl = "https://huggingface.co/ggerganov/whisper.cpp/resolve/main/ggml-small.en-q5_1.bin",
            sha256 = "bfdff4894dcb76bbf647d56263ea2a96645423f1669176f4844a1bf8e478ad30",
            expectedSizeBytes = 190_098_681L,
            languageSupport = "English only",
            isEnglishOnly = true,
            isMultilingual = false,
            profile = ModelProfile.HIGH_QUALITY,
            recommendedRamMb = 852,
            recommendedFor = "Higher English accuracy on accents or noisy recordings. Uses more RAM and time."
        )
    )

    fun findById(id: String?): ModelSpec? {
        if (id.isNullOrBlank()) return null
        return MODELS.firstOrNull { it.id == id }
    }

    fun defaultModel(): ModelSpec = MODELS.first { it.isDefault }

    /**
     * Ensures a requested file name cannot escape the model storage directory.
     */
    fun isSafeFileName(fileName: String): Boolean {
        return fileName.isNotBlank() &&
            !fileName.contains('/') &&
            !fileName.contains('\\') &&
            !fileName.contains("..") &&
            fileName.endsWith(".bin")
    }
}
