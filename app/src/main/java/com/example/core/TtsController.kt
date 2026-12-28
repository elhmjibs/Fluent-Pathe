package com.example.core

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale
import java.util.UUID

data class TtsState(
    val isReady: Boolean = false,
    val isSpeaking: Boolean = false,
    val isOfflineVoiceAvailable: Boolean = false,
    val activeVoiceName: String = "Checking...",
    val statusMessage: String = "Initializing speech engine...",
    val currentSentenceIndex: Int = -1
)

class TtsController(context: Context) : TextToSpeech.OnInitListener {
    private val appContext = context.applicationContext
    private var tts: TextToSpeech? = null
    private var speechRate: Float = 0.95f
    private var preferUs: Boolean = true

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
                val finishedIdx = activeIndex
                onSentenceFinished?.invoke(finishedIdx)
                if (autoAdvance && finishedIdx >= 0 && finishedIdx + 1 < sentenceQueue.size) {
                    speakSentenceAt(finishedIdx + 1, autoAdvanceNext = true)
                } else {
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

    fun updatePreferences(rate: Float, preferAmerican: Boolean) {
        speechRate = rate.coerceIn(0.5f, 1.8f)
        preferUs = preferAmerican
        tts?.setSpeechRate(speechRate)
        if (_state.value.isReady) {
            applyVoicePreference()
        }
    }

    private fun applyVoicePreference() {
        val engine = tts ?: return
        val targetLocale = if (preferUs) Locale.US else Locale.ENGLISH
        val langResult = engine.setLanguage(targetLocale)
        if (langResult == TextToSpeech.LANG_MISSING_DATA || langResult == TextToSpeech.LANG_NOT_SUPPORTED) {
            engine.setLanguage(Locale.ENGLISH)
        }

        val voices = runCatching { engine.voices }.getOrNull().orEmpty()
        val chosen = voices
            .filter { it.locale.language == "en" }
            .sortedWith(
                compareByDescending<android.speech.tts.Voice> {
                    if (preferUs) it.locale.country.equals("US", ignoreCase = true) else true
                }.thenBy { it.isNetworkConnectionRequired }
            )
            .firstOrNull()

        if (chosen != null) {
            runCatching { engine.voice = chosen }
        }
        engine.setSpeechRate(speechRate)

        val offlineAvailable = chosen != null && !chosen.isNetworkConnectionRequired
        val voiceLabel = chosen?.let { "${it.locale.displayCountry.ifBlank { "English" }} · ${it.name}" }
            ?: "System English Voice"
        val message = when {
            langResult == TextToSpeech.LANG_MISSING_DATA ->
                "English voice data is missing. Install an offline US English voice in Android Settings."
            offlineAvailable ->
                "Offline American English voice ready."
            else ->
                "Using device voice (may require network if offline pack is not installed)."
        }

        _state.value = _state.value.copy(
            isReady = langResult != TextToSpeech.LANG_NOT_SUPPORTED,
            isOfflineVoiceAvailable = offlineAvailable,
            activeVoiceName = voiceLabel,
            statusMessage = message
        )
    }

    fun speakWord(text: String) {
        val engine = tts ?: return
        if (!_state.value.isReady || text.isBlank()) return
        autoAdvance = false
        activeIndex = -1
        engine.setSpeechRate(speechRate)
        engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, "word_${UUID.randomUUID()}")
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
        val engine = tts ?: return
        if (!_state.value.isReady || index !in sentenceQueue.indices) return
        activeIndex = index
        autoAdvance = autoAdvanceNext
        _state.value = _state.value.copy(currentSentenceIndex = index, isSpeaking = true)
        engine.setSpeechRate(speechRate)
        engine.speak(
            sentenceQueue[index],
            TextToSpeech.QUEUE_FLUSH,
            null,
            "sentence_${index}_${UUID.randomUUID()}"
        )
    }

    fun stop() {
        autoAdvance = false
        tts?.stop()
        _state.value = _state.value.copy(isSpeaking = false)
    }

    fun release() {
        stop()
        tts?.shutdown()
        tts = null
    }
}
