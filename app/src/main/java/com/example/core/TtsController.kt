package com.example.core

import android.content.Context
import android.media.MediaPlayer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest
import java.util.Locale
import java.util.UUID

data class TtsState(
    val isReady: Boolean = false,
    val isSpeaking: Boolean = false,
    val isOfflineVoiceAvailable: Boolean = false,
    val activeVoiceName: String = "Checking...",
    val statusMessage: String = "Initializing speech engine...",
    val currentSentenceIndex: Int = -1,
    /** Installed English device voices the learner can pick in Settings. */
    val availableVoices: List<String> = emptyList(),
    /** True while the optional Gemini AI voice is the one speaking. */
    val aiVoiceActive: Boolean = false
)

/** Pure voice-ranking logic, unit-tested without Android. */
object VoiceSelection {
    data class VoiceInfo(
        val name: String,
        val language: String,
        val country: String,
        val networkRequired: Boolean,
        val quality: Int, // Voice.QUALITY_* : 100 very low .. 500 very high
        val notInstalled: Boolean = false
    )

    /**
     * Higher is more human. Network voices on Google TTS are the neural ones,
     * so they beat the small offline packs when quality is comparable; a
     * not-installed voice is unusable and sinks to the bottom.
     */
    fun score(voice: VoiceInfo, preferUs: Boolean): Int {
        if (voice.language != "en") return Int.MIN_VALUE
        var score = voice.quality / 10
        if (preferUs && voice.country.equals("US", ignoreCase = true)) score += 40
        if (!preferUs && voice.country.equals("GB", ignoreCase = true)) score += 20
        if (voice.networkRequired) score += 25
        val name = voice.name.lowercase()
        if ("neural" in name || "wavenet" in name || "studio" in name || "natural" in name) score += 30
        if (voice.notInstalled) score -= 500
        return score
    }

    fun pickBest(voices: List<VoiceInfo>, preferUs: Boolean, preferredName: String = ""): VoiceInfo? {
        val english = voices.filter { it.language == "en" }
        if (preferredName.isNotBlank()) {
            english.firstOrNull { it.name == preferredName && !it.notInstalled }?.let { return it }
        }
        return english.maxByOrNull { score(it, preferUs) }
    }

    /** Splits long text at sentence ends so TTS pauses naturally between them. */
    fun chunkForSpeech(text: String, maxChars: Int = 220): List<String> {
        val cleaned = text.replace(Regex("\\s+"), " ").trim()
        if (cleaned.isEmpty()) return emptyList()
        if (cleaned.length <= maxChars) return listOf(cleaned)
        val sentences = cleaned.split(Regex("(?<=[.!?…])\\s+")).filter { it.isNotBlank() }
        val chunks = mutableListOf<String>()
        var current = StringBuilder()
        for (sentence in sentences) {
            if (sentence.length > maxChars) {
                if (current.isNotEmpty()) { chunks += current.toString(); current = StringBuilder() }
                // Very long sentence: split on commas/semicolons, then hard-split.
                var rest = sentence
                while (rest.length > maxChars) {
                    val cut = rest.lastIndexOfAny(charArrayOf(',', ';', ':'), maxChars)
                        .takeIf { it > maxChars / 3 } ?: maxChars
                    chunks += rest.substring(0, cut + 1).trim()
                    rest = rest.substring(cut + 1).trim()
                }
                if (rest.isNotBlank()) current.append(rest)
            } else if (current.length + sentence.length + 1 > maxChars) {
                chunks += current.toString()
                current = StringBuilder(sentence)
            } else {
                if (current.isNotEmpty()) current.append(' ')
                current.append(sentence)
            }
        }
        if (current.isNotBlank()) chunks += current.toString()
        return chunks.filter { it.isNotBlank() }
    }
}

/**
 * Speech for reader, audiobook, word pronunciation and speaking chat.
 *
 * Two engines:
 *  - Device TTS (default, offline): picks the most human installed English
 *    voice (see [VoiceSelection]), learner-adjustable speed + pitch, and
 *    sentence chunking for natural pauses.
 *  - Optional Gemini AI voice (Settings, learner's free key): natural neural
 *    speech, cached to files so repeats are instant/free, with automatic
 *    fallback to the device voice on quota/network errors.
 */
class TtsController(context: Context) : TextToSpeech.OnInitListener {
    private val appContext = context.applicationContext
    private var tts: TextToSpeech? = null
    private var speechRate: Float = 0.95f
    private var pitch: Float = 1.0f
    private var preferUs: Boolean = true
    private var preferredVoiceName: String = ""

    private var aiVoiceEnabled: Boolean = false
    private var aiVoiceName: String = "Kore"
    private var geminiApiKey: String = ""
    private val geminiClient = GeminiClient()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var aiJob: Job? = null
    private var mediaPlayer: MediaPlayer? = null
    private var playbackGeneration: Int = 0

    private var sentenceQueue: List<String> = emptyList()
    private var activeIndex: Int = -1
    private var autoAdvance: Boolean = false
    private var onSentenceFinished: ((Int) -> Unit)? = null

    private val _state = MutableStateFlow(TtsState())
    val state: StateFlow<TtsState> = _state.asStateFlow()

    init {
        runCatching {
            tts = TextToSpeech(appContext, this)
        }.onFailure {
            _state.value = TtsState(
                isReady = false,
                statusMessage = "Text-to-Speech is unavailable on this device."
            )
        }
    }

    override fun onInit(status: Int) {
        val engine = tts ?: return
        if (status != TextToSpeech.SUCCESS) {
            _state.value = TtsState(
                isReady = false,
                statusMessage = "Speech engine failed to initialize."
            )
            return
        }

        engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {
                _state.value = _state.value.copy(isSpeaking = true)
            }

            override fun onDone(utteranceId: String?) {
                // Chunked speakWord queues several utterances; only the
                // sentence-playback flow advances on completion.
                if (utteranceId?.startsWith("sentence_") == true) {
                    val finishedIdx = activeIndex
                    onSentenceFinished?.invoke(finishedIdx)
                    if (autoAdvance && finishedIdx >= 0 && finishedIdx + 1 < sentenceQueue.size) {
                        speakSentenceAt(finishedIdx + 1, autoAdvanceNext = true)
                    } else {
                        _state.value = _state.value.copy(isSpeaking = false)
                    }
                } else if (utteranceId?.startsWith("word_last_") == true) {
                    _state.value = _state.value.copy(isSpeaking = false)
                }
            }

            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                _state.value = _state.value.copy(isSpeaking = false)
            }
        })

        applyVoicePreference()
    }

    fun updatePreferences(settings: UserSettings) {
        speechRate = settings.ttsSpeechRate.coerceIn(0.5f, 1.8f)
        pitch = settings.ttsPitch.coerceIn(0.7f, 1.4f)
        preferUs = settings.preferAmericanEnglish
        preferredVoiceName = settings.ttsVoiceName
        aiVoiceEnabled = settings.aiVoiceEnabled
        aiVoiceName = settings.aiVoiceName.ifBlank { "Kore" }
        geminiApiKey = settings.geminiApiKey
        tts?.setSpeechRate(speechRate)
        tts?.setPitch(pitch)
        if (_state.value.isReady) {
            applyVoicePreference()
        }
    }

    /** Backwards-compatible overload. */
    fun updatePreferences(rate: Float, preferAmerican: Boolean) {
        speechRate = rate.coerceIn(0.5f, 1.8f)
        preferUs = preferAmerican
        tts?.setSpeechRate(speechRate)
        if (_state.value.isReady) applyVoicePreference()
    }

    private fun applyVoicePreference() {
        val engine = tts ?: return
        val targetLocale = if (preferUs) Locale.US else Locale.ENGLISH
        val langResult = engine.setLanguage(targetLocale)
        if (langResult == TextToSpeech.LANG_MISSING_DATA || langResult == TextToSpeech.LANG_NOT_SUPPORTED) {
            engine.setLanguage(Locale.ENGLISH)
        }

        val voices = runCatching { engine.voices }.getOrNull().orEmpty()
        val infos = voices.map { voice ->
            VoiceSelection.VoiceInfo(
                name = voice.name,
                language = voice.locale.language,
                country = voice.locale.country,
                networkRequired = voice.isNetworkConnectionRequired,
                quality = voice.quality,
                notInstalled = voice.features?.contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED) == true
            )
        }
        val chosenInfo = VoiceSelection.pickBest(infos, preferUs, preferredVoiceName)
        val chosen: Voice? = voices.firstOrNull { it.name == chosenInfo?.name }
        if (chosen != null) {
            runCatching { engine.voice = chosen }
        }
        engine.setSpeechRate(speechRate)
        engine.setPitch(pitch)

        val offlineAvailable = chosen != null && !chosen.isNetworkConnectionRequired
        val voiceLabel = when {
            aiVoiceEnabled && geminiApiKey.isNotBlank() -> "AI voice · $aiVoiceName (Gemini)"
            chosen != null -> "${chosen.locale.displayCountry.ifBlank { "English" }} · ${chosen.name}" +
                if (chosen.isNetworkConnectionRequired) " · natural (online)" else " · offline"
            else -> "System English Voice"
        }
        val message = when {
            langResult == TextToSpeech.LANG_MISSING_DATA ->
                "English voice data is missing. Install a US English voice: Android Settings → Accessibility → Text-to-speech → install voice data."
            aiVoiceEnabled && geminiApiKey.isBlank() ->
                "AI voice is on but no Gemini key is set, so the device voice is used. Add your free key above."
            aiVoiceEnabled ->
                "Natural AI voice on (uses your free Gemini key, cached after first play). Falls back to device voice offline."
            chosen?.isNetworkConnectionRequired == true ->
                "Using the natural online voice. For offline, install US English voice data in Android TTS settings."
            offlineAvailable ->
                "Offline voice ready. Tip: the AI voice above sounds much more human."
            else ->
                "Using device voice. Tip: enable the AI voice above for natural speech."
        }

        _state.value = _state.value.copy(
            isReady = langResult != TextToSpeech.LANG_NOT_SUPPORTED,
            isOfflineVoiceAvailable = offlineAvailable,
            activeVoiceName = voiceLabel,
            statusMessage = message,
            availableVoices = infos
                .filter { it.language == "en" && !it.notInstalled }
                .sortedByDescending { VoiceSelection.score(it, preferUs) }
                .map { it.name }
                .distinct()
                .take(12),
            aiVoiceActive = aiVoiceEnabled && geminiApiKey.isNotBlank()
        )
    }

    private val useAiVoice: Boolean get() = aiVoiceEnabled && geminiApiKey.isNotBlank()

    fun speakWord(text: String) {
        if (text.isBlank()) return
        stopAiPlayback()
        autoAdvance = false
        activeIndex = -1
        if (useAiVoice) {
            val generation = ++playbackGeneration
            _state.value = _state.value.copy(isSpeaking = true)
            aiJob = scope.launch {
                val played = playAiVoice(text, generation)
                if (generation == playbackGeneration && !played) {
                    speakWithDevice(text)
                }
            }
        } else {
            speakWithDevice(text)
        }
    }

    private fun speakWithDevice(text: String) {
        val engine = tts ?: return
        if (!_state.value.isReady) return
        engine.setSpeechRate(speechRate)
        engine.setPitch(pitch)
        val chunks = VoiceSelection.chunkForSpeech(text)
        chunks.forEachIndexed { index, chunk ->
            val queueMode = if (index == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
            val id = if (index == chunks.lastIndex) "word_last_${UUID.randomUUID()}" else "word_${UUID.randomUUID()}"
            engine.speak(chunk, queueMode, null, id)
            if (index < chunks.lastIndex) {
                // Short natural pause between sentences.
                engine.playSilentUtterance(180L, TextToSpeech.QUEUE_ADD, "pause_${UUID.randomUUID()}")
            }
        }
        _state.value = _state.value.copy(isSpeaking = true)
    }

    fun startSentencePlayback(
        sentences: List<String>,
        startIndex: Int,
        onProgress: ((Int) -> Unit)? = null
    ) {
        sentenceQueue = sentences
        onSentenceFinished = onProgress
        if (sentences.isEmpty()) return
        val safeIdx = startIndex.coerceIn(0, sentences.lastIndex)
        speakSentenceAt(safeIdx, autoAdvanceNext = true)
    }

    fun speakSentenceAt(index: Int, autoAdvanceNext: Boolean = false) {
        if (index !in sentenceQueue.indices) return
        activeIndex = index
        autoAdvance = autoAdvanceNext
        _state.value = _state.value.copy(currentSentenceIndex = index, isSpeaking = true)
        val text = sentenceQueue[index]
        if (useAiVoice) {
            stopAiPlayback()
            val generation = ++playbackGeneration
            aiJob = scope.launch {
                val played = playAiVoice(text, generation) {
                    if (generation == playbackGeneration) onAiSentenceDone()
                }
                if (generation == playbackGeneration && !played) {
                    speakSentenceWithDevice(index)
                }
            }
        } else {
            speakSentenceWithDevice(index)
        }
    }

    private fun onAiSentenceDone() {
        val finishedIdx = activeIndex
        onSentenceFinished?.invoke(finishedIdx)
        if (autoAdvance && finishedIdx >= 0 && finishedIdx + 1 < sentenceQueue.size) {
            speakSentenceAt(finishedIdx + 1, autoAdvanceNext = true)
        } else {
            _state.value = _state.value.copy(isSpeaking = false)
        }
    }

    private fun speakSentenceWithDevice(index: Int) {
        val engine = tts ?: return
        if (!_state.value.isReady) return
        engine.setSpeechRate(speechRate)
        engine.setPitch(pitch)
        engine.speak(
            sentenceQueue[index],
            TextToSpeech.QUEUE_FLUSH,
            null,
            "sentence_${index}_${UUID.randomUUID()}"
        )
    }

    /**
     * Fetches (or reuses the cached) AI-voice WAV and plays it.
     * Returns false on any failure so the caller can fall back to device TTS.
     */
    private suspend fun playAiVoice(
        text: String,
        generation: Int,
        onComplete: (() -> Unit)? = null
    ): Boolean {
        val cacheFile = aiVoiceCacheFile(text)
        if (!cacheFile.exists() || cacheFile.length() == 0L) {
            when (val result = geminiClient.generateSpeech(geminiApiKey, text, aiVoiceName)) {
                is GeminiClient.SpeechResult.Error -> {
                    _state.value = _state.value.copy(
                        statusMessage = "AI voice unavailable (${result.message}) Using device voice."
                    )
                    return false
                }
                is GeminiClient.SpeechResult.Success -> withContext(Dispatchers.IO) {
                    cacheFile.parentFile?.mkdirs()
                    cacheFile.writeBytes(result.wavBytes)
                }
            }
        }
        if (generation != playbackGeneration) return true // superseded; not a failure
        return withContext(Dispatchers.Main) {
            runCatching {
                mediaPlayer?.release()
                mediaPlayer = MediaPlayer().apply {
                    setDataSource(cacheFile.absolutePath)
                    setOnCompletionListener {
                        _state.value = _state.value.copy(isSpeaking = false)
                        onComplete?.invoke()
                    }
                    setOnErrorListener { _, _, _ ->
                        _state.value = _state.value.copy(isSpeaking = false)
                        onComplete?.invoke()
                        true
                    }
                    prepare()
                    start()
                }
                _state.value = _state.value.copy(isSpeaking = true)
                true
            }.getOrElse { false }
        }
    }

    private fun aiVoiceCacheFile(text: String): File {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest("$aiVoiceName|$text".toByteArray())
            .joinToString("") { "%02x".format(it) }
        return File(File(appContext.cacheDir, "ai-voice"), "$digest.wav")
    }

    private fun stopAiPlayback() {
        aiJob?.cancel()
        aiJob = null
        runCatching { mediaPlayer?.stop() }
        mediaPlayer?.release()
        mediaPlayer = null
    }

    fun stop() {
        autoAdvance = false
        playbackGeneration++
        stopAiPlayback()
        tts?.stop()
        _state.value = _state.value.copy(isSpeaking = false)
    }

    fun release() {
        stop()
        tts?.shutdown()
        tts = null
    }
}
