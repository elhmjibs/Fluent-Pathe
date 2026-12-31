package com.example.ui.viewmodel

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.FluentPathApp
import com.example.core.AiExtractedWord
import com.example.core.AiResult
import com.example.core.AiWordDetail
import com.example.core.AudioPlaybackState
import com.example.core.FileImportHelper
import com.example.core.LearningAnalytics
import com.example.core.LearningAnalyticsEngine
import com.example.core.NotificationScheduler
import com.example.core.OfflineLexicon
import com.example.core.ReviewRating
import com.example.core.SubtitleParser
import com.example.core.ThemeMode
import com.example.core.TtsState
import com.example.core.UserSettings
import com.example.core.AudiobookEntry
import com.example.core.DailyArticleLogic
import com.example.core.GeminiClient
import com.example.core.ReviewQueueLogic
import com.example.core.SpeakChatLogic
import com.example.core.SpeakMessage
import com.example.core.VocabAudiobookLogic
import com.example.core.YouTubeCaptionFetchResult
import com.example.data.local.CollectionEntity
import com.example.data.local.LearningMaterialEntity
import com.example.data.local.NotificationScheduleEntity
import com.example.data.local.ReviewEventEntity
import com.example.data.local.ReviewSessionEntity
import com.example.data.local.SubtitleCueEntity
import com.example.data.local.VocabEntity
import com.example.data.local.VocabWithDetails
import com.example.core.SubtitleFormat
import com.example.core.transcription.ModelRegistry
import com.example.core.transcription.ModelStatusInfo
import com.example.core.transcription.TranscriptionProgress
import com.example.core.transcription.TranscriptionStage
import com.example.data.local.SubtitleCueWithWords
import com.example.data.local.TranscriptionJobEntity
import com.example.core.learning.ExerciseGrader
import com.example.core.learning.ExerciseSelector
import com.example.core.learning.ExerciseTypeStats
import com.example.core.learning.GradeResult
import com.example.data.local.CompanionMemoryEntity
import com.example.data.local.CompanionProfileEntity
import com.example.data.local.SavedSentenceEntity
import com.example.data.local.SavedSentenceWithVocab
import com.example.data.repository.SaveSentenceResult
import com.example.data.repository.AttachTranscriptResult
import com.example.data.repository.SaveVocabResult
import com.example.data.repository.VocabDraft
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class ReviewExerciseType(val title: String, val instruction: String) {
    EN_TO_MEANING("Word to Meaning", "Recall the English definition and Arabic translation."),
    AR_TO_EN("Arabic to English", "Recall the English word or phrase from its Arabic meaning."),
    FILL_BLANK("Fill in the Blank", "Supply the missing vocabulary word inside this sentence."),
    SENTENCE_COMPLETION("Sentence Completion", "Choose the best word to complete the sentence."),
    LISTENING("Listening Recognition", "Listen to the spoken word and recall its meaning."),
    CONTEXT_QUIZ("Context Question", "Pick the word that matches this definition in context."),
    // Stage 3 graded types
    CONTEXT_RECOGNITION("Context Recognition", "Which sentence uses this word correctly?"),
    SYNONYM_COLLOCATION("Synonym & Collocation", "Choose the synonym or natural word partner."),
    SENTENCE_CREATION("Sentence Creation", "Write your own sentence using this word.")
}

data class ReviewCard(
    val vocabDetails: VocabWithDetails,
    val exerciseType: ReviewExerciseType,
    val promptText: String,
    val choices: List<String> = emptyList(),
    val correctChoiceIndex: Int = -1,
    /** Accepted typed answers for graded cards (term + synonyms). */
    val acceptedAnswers: List<String> = emptyList()
)

data class ReviewSessionUiState(
    val isActive: Boolean = false,
    val sessionId: Long? = null,
    val cards: List<ReviewCard> = emptyList(),
    val currentIndex: Int = 0,
    val isAnswerRevealed: Boolean = false,
    val selectedChoiceIndex: Int = -1,
    val typedGuess: String = "",
    /** Stage 3: deterministic grade of the learner's actual answer, once revealed. */
    val lastGrade: GradeResult? = null,
    val cardShownAtMs: Long = 0L,
    val totalAnswered: Int = 0,
    val correctCount: Int = 0,
    val responseTimesMs: List<Long> = emptyList(),
    val isFinished: Boolean = false
)

sealed interface WordPopupAiState {
    data object Idle : WordPopupAiState
    data object Loading : WordPopupAiState
    data class Loaded(val detail: AiWordDetail, val fromCache: Boolean) : WordPopupAiState
    data class Error(val message: String) : WordPopupAiState
}

data class WordPopupState(
    val term: String,
    val contextSentence: String,
    val sourceLabel: String,
    val sourceMaterialId: Long? = null,
    val existingVocab: VocabWithDetails? = null,
    val arabicTranslation: String = "",
    val englishDefinition: String = "",
    val partOfSpeech: String = "word",
    val ipa: String = "",
    val difficultyLevel: String = "Intermediate",
    val entryType: String = "Single Word",
    val synonyms: List<String> = emptyList(),
    val examples: List<String> = emptyList(),
    val fromOfflineLexicon: Boolean = false,
    val aiState: WordPopupAiState = WordPopupAiState.Idle
)

sealed interface AiHelperState {
    data object Idle : AiHelperState
    data object Loading : AiHelperState
    data class TextSuccess(val title: String, val body: String, val fromCache: Boolean) : AiHelperState
    data class ExtractedSuccess(val words: List<AiExtractedWord>, val fromCache: Boolean) : AiHelperState
    data class Error(val message: String) : AiHelperState
}

data class UiFeedbackEvent(val message: String)

sealed interface TranscriptStatusState {
    data object Idle : TranscriptStatusState
    data class Loading(val message: String) : TranscriptStatusState
    data class Info(val message: String, val warnings: List<String> = emptyList()) : TranscriptStatusState
    data class Error(val message: String, val showSettingsAction: Boolean = false) : TranscriptStatusState
}

data class DailyArticleUiState(
    val isLoading: Boolean = false,
    val materialId: Long? = null,
    val title: String = "",
    val topic: String = "",
    val message: String = ""
)

data class AudiobookUiState(
    val entries: List<AudiobookEntry> = emptyList(),
    val currentIndex: Int = -1,
    val isPlaying: Boolean = false
)

data class SpeakChatUiState(
    val messages: List<SpeakMessage> = listOf(
        SpeakMessage(false, "Hello! I'm your speaking partner. What did you do today?")
    ),
    val isThinking: Boolean = false,
    val lastTip: String = ""
)

class MainViewModel(application: Application) : AndroidViewModel(application) {
    companion object { const val DAILY_REMINDER_LABEL = "Daily vocabulary" }

    private val app = application as FluentPathApp
    private val repository = app.container.repository
    private val prefsStore = app.container.preferencesStore
    private val aiService = app.container.aiService
    val modelManager = app.container.modelManager
    val transcriptionManager = app.container.transcriptionManager
    val ttsController = app.container.ttsController
    val audioPlayer = app.container.audioPlayer
    private val youTubeCaptionFetcher = app.container.youTubeCaptionFetcher
    private val geminiClient = GeminiClient()

    val settings: StateFlow<UserSettings> = prefsStore.settings
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), UserSettings())

    val collections: StateFlow<List<CollectionEntity>> = repository.collections
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val materials: StateFlow<List<LearningMaterialEntity>> = repository.materials
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val vocabulary: StateFlow<List<VocabWithDetails>> = repository.vocabulary
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val reviewSessions: StateFlow<List<ReviewSessionEntity>> = repository.reviewSessions
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val reviewEvents: StateFlow<List<ReviewEventEntity>> = repository.reviewEvents
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val notificationSchedules: StateFlow<List<NotificationScheduleEntity>> = repository.notificationSchedules
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val savedSentences: StateFlow<List<SavedSentenceWithVocab>> = repository.savedSentences
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val companionProfile: StateFlow<CompanionProfileEntity?> = repository.companionProfile
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val companionMemories: StateFlow<List<CompanionMemoryEntity>> = repository.companionMemories
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val analytics: StateFlow<LearningAnalytics> = combine(
        vocabulary,
        reviewEvents,
        reviewSessions
    ) { vocabList, events, sessions ->
        LearningAnalyticsEngine.compute(
            vocab = vocabList.map { it.vocab },
            events = events,
            sessions = sessions
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), LearningAnalytics())

    val ttsState: StateFlow<TtsState> = ttsController.state
    val audioState: StateFlow<AudioPlaybackState> = audioPlayer.state

    private val _wordPopup = MutableStateFlow<WordPopupState?>(null)
    val wordPopup: StateFlow<WordPopupState?> = _wordPopup.asStateFlow()

    private val _reviewState = MutableStateFlow(ReviewSessionUiState())
    val reviewState: StateFlow<ReviewSessionUiState> = _reviewState.asStateFlow()

    private val _aiHelperState = MutableStateFlow<AiHelperState>(AiHelperState.Idle)
    val aiHelperState: StateFlow<AiHelperState> = _aiHelperState.asStateFlow()

    private val _events = MutableSharedFlow<UiFeedbackEvent>()
    val events = _events.asSharedFlow()

    private val _pendingNavRoute = MutableStateFlow<String?>(null)
    val pendingNavRoute: StateFlow<String?> = _pendingNavRoute.asStateFlow()

    private val _transcriptStatus = MutableStateFlow<TranscriptStatusState>(TranscriptStatusState.Idle)
    val transcriptStatus: StateFlow<TranscriptStatusState> = _transcriptStatus.asStateFlow()

    val modelStatuses: StateFlow<Map<String, ModelStatusInfo>> = modelManager.statuses
    val transcriptionProgressMap: StateFlow<Map<Long, TranscriptionProgress>> =
        transcriptionManager.progressByMaterial

    private val _dailyArticleState = MutableStateFlow(DailyArticleUiState())
    val dailyArticleState: StateFlow<DailyArticleUiState> = _dailyArticleState.asStateFlow()

    private val _audiobookState = MutableStateFlow(AudiobookUiState())
    val audiobookState: StateFlow<AudiobookUiState> = _audiobookState.asStateFlow()

    private val _speakChatState = MutableStateFlow(SpeakChatUiState())
    val speakChatState: StateFlow<SpeakChatUiState> = _speakChatState.asStateFlow()

    private val _availableStorageBytes = MutableStateFlow(0L)
    val availableStorageBytes: StateFlow<Long> = _availableStorageBytes.asStateFlow()

    init {
        viewModelScope.launch {
            repository.ensureSeededIfFirstLaunch()
            // Companion A: seed profile/memory once, from real settings only.
            val current = prefsStore.getCurrent()
            repository.ensureCompanionSeeded(
                englishLevel = current.englishLevel,
                articleTopics = current.articleTopics,
                dailyReviewGoal = current.dailyReviewGoal
            )
            NotificationScheduler.rescheduleAll(app)
            refreshStorageStats()
            modelManager.cleanTempPartialFiles()
        }
        viewModelScope.launch {
            settings.collect { s ->
                ttsController.updatePreferences(s)
            }
        }
        viewModelScope.launch {
            repository.observeTranscriptionJobs().collect { jobs ->
                jobs.forEach { transcriptionManager.restoreFromEntity(it) }
            }
        }
    }

    fun refreshStorageStats() {
        viewModelScope.launch(Dispatchers.IO) {
            _availableStorageBytes.value = modelManager.getAvailableStorageBytes()
        }
    }

    fun emitMessage(message: String) {
        viewModelScope.launch { _events.emit(UiFeedbackEvent(message)) }
    }

    fun consumePendingNav() {
        _pendingNavRoute.value = null
    }

    fun requestNavigate(route: String) {
        _pendingNavRoute.value = route
    }

    fun observeMaterial(id: Long): Flow<LearningMaterialEntity?> = repository.observeMaterial(id)
    fun observeSubtitles(id: Long): Flow<List<SubtitleCueEntity>> = repository.observeSubtitles(id)
    fun observeSubtitlesWithWords(id: Long): Flow<List<SubtitleCueWithWords>> = repository.observeSubtitlesWithWords(id)
    fun observeVocabDetail(id: Long): Flow<VocabWithDetails?> = repository.observeVocabDetail(id)
    fun observeVocabHistory(id: Long): Flow<List<ReviewEventEntity>> = repository.observeVocabHistory(id)

    fun clearTranscriptStatus() {
        _transcriptStatus.value = TranscriptStatusState.Idle
    }

    fun handleSharedText(sharedText: String) {
        val url = SubtitleParser.extractFirstUrl(sharedText) ?: sharedText.trim()
        val videoId = SubtitleParser.extractYouTubeVideoId(url)
        viewModelScope.launch {
            if (videoId != null) {
                val id = repository.addLearningMaterial(
                    title = "YouTube Video ($videoId)",
                    contentType = "YOUTUBE",
                    sourceRef = SubtitleParser.normalizeYouTubeWatchUrl(videoId),
                    extractedText = "",
                    category = "Video",
                    youtubeVideoId = videoId,
                    statusNote = "Video added from Share menu. Fetching its YouTube captions..."
                )
                emitMessage("YouTube video added to your library.")
                _pendingNavRoute.value = "video_player/$id"
                fetchYouTubeTranscript(id, videoId)
            } else if (sharedText.length > 20) {
                val id = repository.addLearningMaterial(
                    title = sharedText.trim().take(36) + "...",
                    contentType = "ARTICLE",
                    sourceRef = "Shared text",
                    extractedText = sharedText.trim(),
                    category = "Reading"
                )
                emitMessage("Shared text saved to your library.")
                _pendingNavRoute.value = "reader/$id"
            }
        }
    }

    // --- Library Actions ---
    fun addYouTubeMaterial(url: String, customTitle: String, rawSubtitles: String, collectionId: Long?) {
        val videoId = SubtitleParser.extractYouTubeVideoId(url)
        if (videoId == null) {
            emitMessage("Please enter a valid YouTube URL (youtube.com, youtu.be, shorts, embed, or live).")
            return
        }
        viewModelScope.launch {
            val id = repository.addLearningMaterial(
                title = customTitle.trim().ifBlank { "YouTube Video ($videoId)" },
                contentType = "YOUTUBE",
                sourceRef = SubtitleParser.normalizeYouTubeWatchUrl(videoId),
                extractedText = rawSubtitles.trim(),
                category = "Video",
                collectionId = collectionId,
                youtubeVideoId = videoId
            )
            emitMessage("Video added to library.")
            _pendingNavRoute.value = "video_player/$id"
            if (rawSubtitles.isBlank()) {
                fetchYouTubeTranscript(id, videoId)
            }
        }
    }

    /**
     * Fetches the video's caption track automatically and stores it in Room.
     * Used right after a YouTube link is added/shared, and as a manual retry
     * action for existing YouTube items without a transcript.
     */
    fun fetchYouTubeTranscript(materialId: Long, videoId: String? = null) {
        _transcriptStatus.value =
            TranscriptStatusState.Loading("Fetching YouTube captions...")
        viewModelScope.launch {
            val resolvedVideoId = videoId ?: run {
                val material = repository.observeMaterial(materialId).first()
                material?.youtubeVideoId
                    ?: material?.sourceRef?.let { SubtitleParser.extractYouTubeVideoId(it) }
            }
            if (resolvedVideoId.isNullOrBlank()) {
                val msg = "This item does not have a valid YouTube video ID."
                _transcriptStatus.value = TranscriptStatusState.Error(msg)
                emitMessage(msg)
                return@launch
            }
            when (val result = youTubeCaptionFetcher.fetchTranscript(resolvedVideoId)) {
                is YouTubeCaptionFetchResult.Success -> {
                    when (val saved = repository.saveFetchedYouTubeTranscript(materialId, result)) {
                        is AttachTranscriptResult.Success -> {
                            val trackLabel = if (result.track.isAutoGenerated) {
                                "${result.track.displayName} (auto-generated)"
                            } else {
                                result.track.displayName
                            }
                            val msg = "Fetched ${saved.cueCount} caption cues ($trackLabel). " +
                                "Tap any word while it plays."
                            _transcriptStatus.value =
                                TranscriptStatusState.Info(msg, saved.warnings)
                            emitMessage(msg)
                        }
                        is AttachTranscriptResult.Failure -> {
                            _transcriptStatus.value = TranscriptStatusState.Error(saved.message)
                            emitMessage(saved.message)
                        }
                    }
                }
                is YouTubeCaptionFetchResult.Failure -> {
                    _transcriptStatus.value = TranscriptStatusState.Error(result.message)
                    emitMessage(result.message)
                }
            }
        }
    }

    fun addTextMaterial(
        title: String,
        contentType: String,
        text: String,
        category: String,
        collectionId: Long?
    ) {
        if (text.isBlank()) {
            emitMessage("Please paste or enter some English text.")
            return
        }
        viewModelScope.launch {
            val id = repository.addLearningMaterial(
                title = title,
                contentType = contentType,
                sourceRef = "Manual input",
                extractedText = text,
                category = category,
                collectionId = collectionId
            )
            emitMessage("Saved to your library.")
            _pendingNavRoute.value = "reader/$id"
        }
    }

    fun importFileMaterial(context: Context, uri: Uri, collectionId: Long?) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                FileImportHelper.readDocument(context, uri)
            }
            result.onSuccess { imported ->
                val id = repository.addLearningMaterial(
                    title = imported.displayName,
                    contentType = imported.contentType,
                    sourceRef = uri.toString(),
                    extractedText = imported.extractedText,
                    category = when (imported.contentType) {
                        "AUDIO" -> "Listening"
                        "VIDEO" -> "Video"
                        else -> "Imported"
                    },
                    collectionId = collectionId,
                    statusNote = imported.statusNote
                )
                emitMessage(
                    if (imported.extractedText.isBlank() && imported.contentType == "PDF") {
                        "PDF added (no readable text found — may be scanned)."
                    } else {
                        "Imported ${imported.displayName}."
                    }
                )
                when (imported.contentType) {
                    "SRT", "VTT", "AUDIO", "VIDEO" -> _pendingNavRoute.value = "video_player/$id"
                    else -> if (imported.extractedText.isNotBlank()) _pendingNavRoute.value = "reader/$id"
                }
            }.onFailure { err ->
                emitMessage("Import failed: ${err.localizedMessage ?: "unable to read file."}")
            }
        }
    }

    fun importSubtitlesForMaterial(context: Context, materialId: Long, uri: Uri) {
        _transcriptStatus.value = TranscriptStatusState.Loading("Reading and validating subtitle file...")
        viewModelScope.launch {
            val readResult = withContext(Dispatchers.IO) {
                runCatching {
                    val fileName = FileImportHelper.queryDisplayName(context, uri)
                    val text = FileImportHelper.readUtf8Text(context, uri)
                    fileName to text
                }
            }
            readResult.onSuccess { (fileName, text) ->
                when (val res = repository.attachSubtitlesToMaterial(materialId, text, filenameHint = fileName)) {
                    is AttachTranscriptResult.Success -> {
                        val msg = when {
                            res.format == SubtitleFormat.UNTIMED_TEXT ->
                                "Attached ${res.cueCount} untimed sentence(s) — no timestamps available."
                            res.wordTimedCueCount > 0 ->
                                "Imported ${res.cueCount} cues (${res.format.label}) with word-level timing."
                            else ->
                                "Imported ${res.cueCount} cues (${res.format.label}) with sentence-level timing."
                        }
                        _transcriptStatus.value = TranscriptStatusState.Info(msg, res.warnings)
                        emitMessage(msg)
                    }
                    is AttachTranscriptResult.Failure -> {
                        _transcriptStatus.value = TranscriptStatusState.Error(res.message)
                        emitMessage(res.message)
                    }
                }
            }.onFailure { err ->
                val msg = "Could not read subtitle file: ${err.localizedMessage ?: "unsupported or unreadable file."}"
                _transcriptStatus.value = TranscriptStatusState.Error(msg)
                emitMessage(msg)
            }
        }
    }

    fun attachManualTranscript(materialId: Long, text: String) {
        _transcriptStatus.value = TranscriptStatusState.Loading("Validating transcript...")
        viewModelScope.launch {
            when (val res = repository.attachSubtitlesToMaterial(materialId, text)) {
                is AttachTranscriptResult.Success -> {
                    val msg = when {
                        res.format == SubtitleFormat.UNTIMED_TEXT ->
                            "Attached ${res.cueCount} untimed sentence(s). Auto-sync disabled (no timestamps)."
                        res.wordTimedCueCount > 0 ->
                            "Attached ${res.cueCount} cues with real word-level timing."
                        else ->
                            "Attached ${res.cueCount} cues with sentence-level timing."
                    }
                    _transcriptStatus.value = TranscriptStatusState.Info(msg, res.warnings)
                    emitMessage(msg)
                }
                is AttachTranscriptResult.Failure -> {
                    _transcriptStatus.value = TranscriptStatusState.Error(res.message)
                    emitMessage(res.message)
                }
            }
        }
    }

    fun startLocalTranscription(material: LearningMaterialEntity) {
        val currentSettings = settings.value
        val modelSpec = ModelRegistry.findById(currentSettings.selectedModelId) ?: ModelRegistry.defaultModel()

        if (material.contentType.equals("YOUTUBE", ignoreCase = true)) {
            _transcriptStatus.value = TranscriptStatusState.Error(
                message = "The official YouTube player does not expose audio streams to the app. Import a local audio/video file for offline Whisper transcription, or import SRT/VTT captions for YouTube videos."
            )
            return
        }
        if (material.sourceRef.isBlank()) {
            _transcriptStatus.value = TranscriptStatusState.Error(
                message = "This item does not link to a local audio or video file."
            )
            return
        }
        if (!modelManager.isModelInstalled(modelSpec.id)) {
            _transcriptStatus.value = TranscriptStatusState.Error(
                message = "${modelSpec.displayName} is not downloaded yet (${"%.1f".format(modelSpec.sizeMb)} MB). Download it below or in Settings.",
                showSettingsAction = true
            )
            return
        }

        _transcriptStatus.value = TranscriptStatusState.Idle
        val lang = if (modelSpec.isMultilingual) currentSettings.transcriptionLanguage else "en"
        val autoDetect = modelSpec.isMultilingual && currentSettings.transcriptionAutoDetect
        val threads = if (currentSettings.balancedMode) {
            com.example.core.defaultRecommendedThreads()
        } else {
            currentSettings.transcriptionThreads
        }

        transcriptionManager.startTranscription(
            materialId = material.id,
            mediaUri = material.sourceRef,
            modelId = modelSpec.id,
            language = lang,
            autoDetect = autoDetect,
            threads = threads,
            useTokenTimestamps = true
        )
    }

    fun cancelLocalTranscription(materialId: Long) {
        transcriptionManager.cancelTranscription(materialId)
        emitMessage("Transcription cancelled. Existing transcript was preserved.")
    }

    fun dismissTranscriptionProgress(materialId: Long) {
        transcriptionManager.clearProgress(materialId)
    }

    fun downloadModel(modelId: String) {
        val allowMobile = settings.value.allowMobileDataModelDownloads
        modelManager.startDownload(modelId, allowMobileData = allowMobile) { result ->
            refreshStorageStats()
            when (result) {
                is com.example.core.transcription.ModelDownloadResult.Success -> {
                    val spec = ModelRegistry.findById(modelId)
                    emitMessage("${spec?.displayName ?: "Model"} verified and ready for offline use.")
                }
                is com.example.core.transcription.ModelDownloadResult.Failure -> {
                    emitMessage(result.error.message)
                }
            }
        }
    }

    fun cancelModelDownload(modelId: String) {
        modelManager.cancelDownload(modelId)
    }

    fun deleteModel(modelId: String) {
        viewModelScope.launch {
            val res = modelManager.deleteModel(modelId)
            refreshStorageStats()
            res.onSuccess {
                emitMessage("Model removed from device storage.")
            }.onFailure { err ->
                emitMessage(err.message ?: "Could not delete model.")
            }
        }
    }

    fun verifyModel(modelId: String) {
        viewModelScope.launch {
            val res = modelManager.verifyInstalledModel(modelId)
            res.onSuccess {
                emitMessage("Model SHA-256 checksum verified.")
            }.onFailure { err ->
                emitMessage(err.message ?: "Model verification failed.")
            }
        }
    }

    fun setSelectedModel(modelId: String) {
        viewModelScope.launch {
            prefsStore.setSelectedModelId(modelId)
        }
    }

    fun setTranscriptionLanguage(code: String, autoDetect: Boolean) {
        viewModelScope.launch {
            prefsStore.setTranscriptionLanguage(code, autoDetect)
        }
    }

    fun setTranscriptionThreads(threads: Int) {
        viewModelScope.launch {
            prefsStore.setTranscriptionThreads(threads)
        }
    }

    fun setBalancedMode(enabled: Boolean) {
        viewModelScope.launch {
            prefsStore.setBalancedMode(enabled)
        }
    }

    fun setAllowMobileDataModelDownloads(allow: Boolean) {
        viewModelScope.launch {
            prefsStore.setAllowMobileDataModelDownloads(allow)
        }
    }

    fun updateMaterial(material: LearningMaterialEntity) {
        viewModelScope.launch {
            repository.updateMaterial(material)
            emitMessage("Material updated.")
        }
    }

    fun deleteMaterial(material: LearningMaterialEntity) {
        viewModelScope.launch {
            repository.deleteMaterial(material)
            emitMessage("Removed from library. Vocabulary saved from it was preserved.")
        }
    }

    fun createCollection(name: String, category: String = "General") {
        if (name.isBlank()) return
        viewModelScope.launch {
            repository.createCollection(name, category)
            emitMessage("Collection \"$name\" ready.")
        }
    }

    fun saveReadingProgress(materialId: Long, sentenceIndex: Int, totalSentences: Int, positionMs: Long = 0L) {
        viewModelScope.launch {
            repository.saveReadingProgress(materialId, sentenceIndex, totalSentences, positionMs)
        }
    }

    suspend fun loadReadingProgress(materialId: Long) = repository.getReadingProgress(materialId)

    // --- Word Popup & Vocabulary ---
    fun openWordPopup(
        rawWord: String,
        contextSentence: String,
        sourceLabel: String,
        sourceMaterialId: Long? = null
    ) {
        val cleaned = SubtitleParser.cleanWord(rawWord)
        if (cleaned.isBlank()) return
        viewModelScope.launch {
            val existingEntity = repository.findDuplicateVocab(cleaned)
            val existingDetails = existingEntity?.let { entity ->
                vocabulary.value.firstOrNull { it.vocab.id == entity.id }
            }
            val lex = OfflineLexicon.lookup(cleaned)

            _wordPopup.value = WordPopupState(
                term = existingDetails?.vocab?.term ?: lex?.term?.replaceFirstChar { it.uppercase() } ?: cleaned,
                contextSentence = contextSentence,
                sourceLabel = sourceLabel,
                sourceMaterialId = sourceMaterialId,
                existingVocab = existingDetails,
                arabicTranslation = existingDetails?.vocab?.arabicTranslation ?: lex?.arabicTranslation.orEmpty(),
                englishDefinition = existingDetails?.vocab?.englishDefinition ?: lex?.englishDefinition.orEmpty(),
                partOfSpeech = existingDetails?.vocab?.partOfSpeech ?: lex?.partOfSpeech ?: "word",
                ipa = existingDetails?.vocab?.ipaPronunciation ?: lex?.ipa.orEmpty(),
                difficultyLevel = existingDetails?.vocab?.difficultyLevel ?: lex?.difficultyLevel ?: "Intermediate",
                entryType = existingDetails?.vocab?.entryType ?: lex?.entryType ?: "Single Word",
                synonyms = existingDetails?.synonyms?.map { it.synonym }?.ifEmpty { null } ?: lex?.synonyms.orEmpty(),
                examples = existingDetails?.examples?.map { it.sentence }?.ifEmpty { null } ?: lex?.examples.orEmpty(),
                fromOfflineLexicon = existingDetails == null && lex != null,
                aiState = WordPopupAiState.Idle
            )
        }
    }

    fun dismissWordPopup() {
        _wordPopup.value = null
    }

    fun enrichPopupWithAi(forceRefresh: Boolean = false) {
        val current = _wordPopup.value ?: return
        _wordPopup.value = current.copy(aiState = WordPopupAiState.Loading)
        viewModelScope.launch {
            when (val res = aiService.lookupWordDetails(current.term, current.contextSentence, forceRefresh)) {
                is AiResult.Success -> {
                    val d = res.data
                    _wordPopup.value = _wordPopup.value?.copy(
                        term = d.term.ifBlank { current.term },
                        arabicTranslation = d.arabicTranslation,
                        englishDefinition = d.englishDefinition,
                        partOfSpeech = d.partOfSpeech,
                        ipa = d.ipa,
                        difficultyLevel = d.difficultyLevel,
                        entryType = d.entryType,
                        synonyms = d.synonyms,
                        examples = d.examples,
                        fromOfflineLexicon = false,
                        aiState = WordPopupAiState.Loaded(d, res.fromCache)
                    )
                }
                is AiResult.Error -> {
                    _wordPopup.value = _wordPopup.value?.copy(aiState = WordPopupAiState.Error(res.message))
                }
            }
        }
    }

    fun saveWordFromPopup(
        arabic: String,
        definition: String,
        partOfSpeech: String,
        ipa: String,
        synonyms: List<String>,
        examples: List<String>,
        updateIfDuplicate: Boolean = false
    ) {
        val current = _wordPopup.value ?: return
        viewModelScope.launch {
            val draft = VocabDraft(
                term = current.term,
                arabicTranslation = arabic,
                englishDefinition = definition,
                partOfSpeech = partOfSpeech,
                ipaPronunciation = ipa,
                difficultyLevel = current.difficultyLevel,
                entryType = current.entryType,
                sourceLabel = current.sourceLabel,
                sourceMaterialId = current.sourceMaterialId,
                contextSentence = current.contextSentence,
                synonyms = synonyms,
                examples = examples
            )
            val existing = current.existingVocab?.vocab ?: repository.findDuplicateVocab(current.term)
            if (existing != null) {
                if (updateIfDuplicate) {
                    repository.updateExistingVocab(existing, draft, preserveHistory = true, incrementEncounter = true)
                    emitMessage("Updated \"${existing.term}\" (learning history preserved).")
                } else {
                    repository.incrementVocabEncounter(existing.id)
                    emitMessage("\"${existing.term}\" is already saved — encounter count updated.")
                }
            } else {
                repository.saveNewVocab(draft)
                emitMessage("Saved \"${current.term}\" to vocabulary.")
            }
            _wordPopup.value = null
        }
    }

    fun saveManualVocab(draft: VocabDraft, onResult: (SaveVocabResult) -> Unit) {
        viewModelScope.launch {
            val res = repository.saveNewVocab(draft)
            if (res is SaveVocabResult.Created) {
                emitMessage("Added \"${draft.term}\".")
            }
            onResult(res)
        }
    }

    fun updateVocab(existing: VocabEntity, draft: VocabDraft, preserveHistory: Boolean = true) {
        viewModelScope.launch {
            repository.updateExistingVocab(existing, draft, preserveHistory = preserveHistory)
            emitMessage("Updated \"${draft.term}\".")
        }
    }

    fun deleteVocab(id: Long) {
        viewModelScope.launch {
            repository.deleteVocab(id)
            emitMessage("Vocabulary item deleted.")
        }
    }

    fun saveExtractedWord(word: AiExtractedWord, sourceLabel: String, materialId: Long?) {
        viewModelScope.launch {
            val draft = VocabDraft(
                term = word.term,
                arabicTranslation = word.arabicTranslation,
                englishDefinition = word.shortDefinition,
                partOfSpeech = word.partOfSpeech,
                difficultyLevel = word.difficultyLevel,
                sourceLabel = sourceLabel,
                sourceMaterialId = materialId
            )
            when (val res = repository.saveNewVocab(draft)) {
                is SaveVocabResult.Created -> emitMessage("Saved \"${word.term}\".")
                is SaveVocabResult.DuplicateFound -> {
                    repository.incrementVocabEncounter(res.existing.id)
                    emitMessage("\"${word.term}\" is already in your vocabulary.")
                }
            }
        }
    }

    // --- AI Helper actions ---
    fun clearAiHelper() {
        _aiHelperState.value = AiHelperState.Idle
    }

    fun extractVocabWithAi(text: String) {
        _aiHelperState.value = AiHelperState.Loading
        viewModelScope.launch {
            when (val res = aiService.extractUsefulVocabulary(text)) {
                is AiResult.Success -> _aiHelperState.value = AiHelperState.ExtractedSuccess(res.data, res.fromCache)
                is AiResult.Error -> _aiHelperState.value = AiHelperState.Error(res.message)
            }
        }
    }

    fun enrichVocabDetailWithAi(details: VocabWithDetails) {
        _aiHelperState.value = AiHelperState.Loading
        viewModelScope.launch {
            when (val res = aiService.lookupWordDetails(details.vocab.term, details.vocab.contextSentence, forceRefresh = false)) {
                is AiResult.Success -> {
                    val d = res.data
                    val draft = VocabDraft(
                        term = details.vocab.term,
                        arabicTranslation = d.arabicTranslation.ifBlank { details.vocab.arabicTranslation },
                        englishDefinition = d.englishDefinition.ifBlank { details.vocab.englishDefinition },
                        partOfSpeech = d.partOfSpeech,
                        ipaPronunciation = d.ipa,
                        difficultyLevel = d.difficultyLevel,
                        entryType = d.entryType,
                        contextSentence = details.vocab.contextSentence,
                        synonyms = d.synonyms,
                        examples = d.examples,
                        notes = if (d.usageNote.isNotBlank()) d.usageNote else details.vocab.notes
                    )
                    repository.updateExistingVocab(details.vocab, draft, preserveHistory = true)
                    _aiHelperState.value = AiHelperState.TextSuccess(
                        title = if (res.fromCache) "Updated from local cache" else "Enriched with Gemini AI",
                        body = d.usageNote.ifBlank { "Updated definition, Arabic translation, IPA, 3 synonyms, and 3 example sentences." },
                        fromCache = res.fromCache
                    )
                }
                is AiResult.Error -> _aiHelperState.value = AiHelperState.Error(res.message)
            }
        }
    }

    fun explainSimilarWords(term: String, synonyms: List<String>) {
        val synText = if (synonyms.isNotEmpty()) synonyms.joinToString(", ") else "common synonyms"
        val prompt = "Briefly compare the English word \"$term\" with its close alternatives ($synText). Explain nuance, tone, and give one short example for each in clear American English."
        _aiHelperState.value = AiHelperState.Loading
        viewModelScope.launch {
            when (val res = aiService.explainTextHelper("compare:${SubtitleParser.normalizeTerm(term)}", prompt)) {
                is AiResult.Success -> _aiHelperState.value = AiHelperState.TextSuccess(
                    title = "Comparing \"$term\" & similar words",
                    body = res.data,
                    fromCache = res.fromCache
                )
                is AiResult.Error -> _aiHelperState.value = AiHelperState.Error(res.message)
            }
        }
    }

    fun explainIdiomOrUsage(term: String, context: String) {
        val prompt = "Explain the nuance, literal vs. natural meaning, and typical everyday American English usage of \"$term\"${if (context.isNotBlank()) " in: \"$context\"" else ""}. Keep it concise and clear."
        _aiHelperState.value = AiHelperState.Loading
        viewModelScope.launch {
            when (val res = aiService.explainTextHelper("idiom:${SubtitleParser.normalizeTerm(term)}", prompt)) {
                is AiResult.Success -> _aiHelperState.value = AiHelperState.TextSuccess(
                    title = "Usage & Idiom Guide",
                    body = res.data,
                    fromCache = res.fromCache
                )
                is AiResult.Error -> _aiHelperState.value = AiHelperState.Error(res.message)
            }
        }
    }

    // --- FSRS Offline Review Engine ---
    fun startReviewSession(practiceAllIfNoneDue: Boolean = false) {
        viewModelScope.launch {
            val all = repository.getAllVocabularySnapshot()
            val currentSettings = prefsStore.getCurrent()
            val queueEntities = ReviewQueueLogic.selectQueue(
                vocab = all.map { it.vocab },
                dailyGoal = currentSettings.dailyReviewGoal,
                newWordsPerDay = currentSettings.newWordsPerDay
            )
            val byId = all.associateBy { it.vocab.id }
            val queued = queueEntities.mapNotNull { byId[it.id] }
            val sourcePool = when {
                queued.isNotEmpty() -> queued
                practiceAllIfNoneDue && all.isNotEmpty() -> all.shuffled().take(15)
                else -> emptyList()
            }
            if (sourcePool.isEmpty()) {
                emitMessage("No vocabulary words available to review yet.")
                return@launch
            }
            val sessionId = repository.startReviewSession()
            val recentEvents = repository.getRecentReviewEvents()
            val stats = ExerciseSelector.statsFromEvents(
                recentEvents.map { Triple(it.exerciseType, it.wasCorrect, it.reviewedAt) }
            )
            val cards = buildReviewCards(sourcePool, all, stats)
            _reviewState.value = ReviewSessionUiState(
                isActive = true,
                sessionId = sessionId,
                cards = cards,
                currentIndex = 0,
                isAnswerRevealed = false,
                cardShownAtMs = System.currentTimeMillis()
            )
        }
    }

    private fun buildReviewCards(
        targets: List<VocabWithDetails>,
        allPool: List<VocabWithDetails>,
        stats: Map<String, ExerciseTypeStats> = emptyMap()
    ): List<ReviewCard> {
        val types = ReviewExerciseType.entries
        return targets.mapIndexed { idx, item ->
            // Stage 3: adaptive selection — weakest/least-tried exercise types
            // first, based on graded history, instead of fixed rotation.
            val preferredType = ExerciseSelector.chooseType(
                available = types,
                stats = types.associateWith { stats[it.name] ?: ExerciseTypeStats() },
                cardIndex = idx
            )
            val hasSentence = item.examples.isNotEmpty() || item.vocab.contextSentence.isNotBlank()
            val actualType = when {
                preferredType == ReviewExerciseType.AR_TO_EN && item.vocab.arabicTranslation.isBlank() ->
                    ReviewExerciseType.EN_TO_MEANING
                (preferredType == ReviewExerciseType.FILL_BLANK || preferredType == ReviewExerciseType.SENTENCE_COMPLETION) &&
                    !hasSentence ->
                    ReviewExerciseType.EN_TO_MEANING
                (preferredType == ReviewExerciseType.CONTEXT_QUIZ || preferredType == ReviewExerciseType.SENTENCE_COMPLETION) &&
                    allPool.size < 3 ->
                    ReviewExerciseType.EN_TO_MEANING
                preferredType == ReviewExerciseType.CONTEXT_RECOGNITION &&
                    (!hasSentence || allPool.count { it.vocab.id != item.vocab.id && it.examples.isNotEmpty() } < 2) ->
                    ReviewExerciseType.EN_TO_MEANING
                preferredType == ReviewExerciseType.SYNONYM_COLLOCATION &&
                    (item.synonyms.isEmpty() && item.collocations.isEmpty() || allPool.size < 3) ->
                    ReviewExerciseType.EN_TO_MEANING
                else -> preferredType
            }

            val sentenceSource = item.examples.firstOrNull()?.sentence
                ?: item.vocab.contextSentence
            val blanked = if (sentenceSource.isNotBlank()) {
                sentenceSource.replace(Regex("\\b${Regex.escape(item.vocab.term)}\\b", RegexOption.IGNORE_CASE), "________")
            } else ""

            val distractors = allPool
                .filter { it.vocab.id != item.vocab.id }
                .shuffled()
                .take(3)
                .map { it.vocab.term }

            val accepted = listOf(item.vocab.term) + item.synonyms.map { it.synonym }
            when (actualType) {
                ReviewExerciseType.EN_TO_MEANING ->
                    ReviewCard(item, actualType, item.vocab.term, acceptedAnswers = accepted)
                ReviewExerciseType.AR_TO_EN ->
                    ReviewCard(item, actualType, item.vocab.arabicTranslation, acceptedAnswers = accepted)
                ReviewExerciseType.FILL_BLANK ->
                    ReviewCard(item, actualType, blanked.ifBlank { item.vocab.englishDefinition }, acceptedAnswers = accepted)
                ReviewExerciseType.SENTENCE_COMPLETION -> {
                    val options = (distractors + item.vocab.term).shuffled()
                    ReviewCard(item, actualType, blanked, options, options.indexOf(item.vocab.term), accepted)
                }
                ReviewExerciseType.LISTENING ->
                    ReviewCard(item, actualType, "Listen carefully and recall the word and meaning.", acceptedAnswers = accepted)
                ReviewExerciseType.CONTEXT_QUIZ -> {
                    val options = (distractors + item.vocab.term).shuffled()
                    val prompt = item.vocab.englishDefinition.ifBlank { blanked }
                    ReviewCard(item, actualType, prompt, options, options.indexOf(item.vocab.term), accepted)
                }
                ReviewExerciseType.CONTEXT_RECOGNITION -> {
                    val correctSentence = sentenceSource
                    val wrongSentences = allPool
                        .filter { it.vocab.id != item.vocab.id }
                        .flatMap { it.examples.map { ex -> ex.sentence } }
                        .filter { !ExerciseGrader.sentenceUsesTerm(it, item.vocab.term) }
                        .shuffled().take(3)
                    val options = (wrongSentences + correctSentence).shuffled()
                    ReviewCard(
                        item, actualType,
                        "Which sentence uses \"${item.vocab.term}\" correctly?",
                        options, options.indexOf(correctSentence), accepted
                    )
                }
                ReviewExerciseType.SYNONYM_COLLOCATION -> {
                    val correctOption = item.collocations.firstOrNull()?.collocation
                        ?: item.synonyms.firstOrNull()?.synonym
                        ?: item.vocab.term
                    val options = (distractors + correctOption).distinct().shuffled()
                    ReviewCard(
                        item, actualType,
                        "Which is a synonym or natural partner of \"${item.vocab.term}\"?",
                        options, options.indexOf(correctOption), accepted
                    )
                }
                ReviewExerciseType.SENTENCE_CREATION ->
                    ReviewCard(
                        item, actualType,
                        "Write your own sentence using \"${item.vocab.term}\" (${item.vocab.englishDefinition}).",
                        acceptedAnswers = accepted
                    )
            }
        }
    }

    fun selectReviewChoice(index: Int) {
        val state = _reviewState.value
        val card = state.cards.getOrNull(state.currentIndex)
        val responseMs = (System.currentTimeMillis() - state.cardShownAtMs).coerceAtLeast(300L)
        val grade = card?.let {
            ExerciseGrader.gradeChoice(index, it.correctChoiceIndex, responseMs)
        }
        _reviewState.value = state.copy(
            selectedChoiceIndex = index,
            isAnswerRevealed = true,
            lastGrade = grade
        )
    }

    fun updateReviewGuess(guess: String) {
        _reviewState.value = _reviewState.value.copy(typedGuess = guess)
    }

    fun revealReviewAnswer() {
        val state = _reviewState.value
        val card = state.cards.getOrNull(state.currentIndex)
        val responseMs = (System.currentTimeMillis() - state.cardShownAtMs).coerceAtLeast(300L)
        // Stage 3: grade the typed answer when there is one. Cards with no typed
        // answer (pure recall) stay self-assessed — lastGrade remains null.
        val grade = when {
            card == null -> null
            card.exerciseType == ReviewExerciseType.SENTENCE_CREATION ->
                ExerciseGrader.gradeSentenceCreation(state.typedGuess, card.vocabDetails.vocab.term)
            state.typedGuess.isNotBlank() && card.acceptedAnswers.isNotEmpty() ->
                ExerciseGrader.gradeTyped(state.typedGuess, card.acceptedAnswers, responseMs)
            else -> null
        }
        _reviewState.value = state.copy(isAnswerRevealed = true, lastGrade = grade)
    }

    fun submitReviewRating(rating: ReviewRating) {
        val state = _reviewState.value
        val card = state.cards.getOrNull(state.currentIndex) ?: return
        val responseMs = (System.currentTimeMillis() - state.cardShownAtMs).coerceAtLeast(300L)

        viewModelScope.launch {
            repository.recordReview(
                vocab = card.vocabDetails.vocab,
                sessionId = state.sessionId,
                rating = rating,
                exerciseType = card.exerciseType.name,
                responseTimeMs = responseMs,
                gradedCorrect = state.lastGrade?.correct,
                skill = "VOCAB",
                itemRefType = "VOCAB",
                itemRefId = card.vocabDetails.vocab.id
            )

            val newTotal = state.totalAnswered + 1
            // Honest accuracy: graded result when available, else self-rating.
            val wasCorrect = state.lastGrade?.correct ?: (rating != ReviewRating.AGAIN)
            val newCorrect = state.correctCount + if (wasCorrect) 1 else 0
            val times = state.responseTimesMs + responseMs
            val nextIdx = state.currentIndex + 1

            if (nextIdx >= state.cards.size) {
                state.sessionId?.let { sid ->
                    repository.completeReviewSession(sid, newTotal, newCorrect, times.average().toLong())
                }
                _reviewState.value = state.copy(
                    totalAnswered = newTotal,
                    correctCount = newCorrect,
                    responseTimesMs = times,
                    isFinished = true,
                    isAnswerRevealed = false
                )
            } else {
                _reviewState.value = state.copy(
                    currentIndex = nextIdx,
                    isAnswerRevealed = false,
                    selectedChoiceIndex = -1,
                    typedGuess = "",
                    lastGrade = null,
                    cardShownAtMs = System.currentTimeMillis(),
                    totalAnswered = newTotal,
                    correctCount = newCorrect,
                    responseTimesMs = times
                )
            }
        }
    }

    fun exitReviewSession() {
        _reviewState.value = ReviewSessionUiState()
    }

    // --- Stage 3: sentence mining ---
    fun saveSentence(
        text: String,
        sourceLabel: String = "Manual",
        sourceMaterialId: Long? = null,
        sourceCueId: Long? = null,
        startMs: Long? = null,
        endMs: Long? = null,
        timingProvenance: String = "MANUAL"
    ) {
        if (text.isBlank()) return
        viewModelScope.launch {
            when (repository.saveSentence(
                text = text,
                sourceLabel = sourceLabel,
                sourceMaterialId = sourceMaterialId,
                sourceCueId = sourceCueId,
                startMs = startMs,
                endMs = endMs,
                timingProvenance = timingProvenance
            )) {
                is SaveSentenceResult.Created -> emitMessage("Sentence saved for practice.")
                is SaveSentenceResult.AlreadySaved -> emitMessage("That sentence is already saved.")
            }
        }
    }

    fun deleteSavedSentence(id: Long) {
        viewModelScope.launch {
            repository.deleteSavedSentence(id)
            emitMessage("Saved sentence deleted.")
        }
    }

    fun observeSavedSentencesForVocab(vocabId: Long): Flow<List<SavedSentenceEntity>> =
        repository.observeSavedSentencesForVocab(vocabId)

    /**
     * Graded saved-sentence practice from the Words tab: completion (type the
     * missing linked word) or reconstruction (type the sentence from shuffled
     * words). Result feeds the sentence counters and, when a word is linked,
     * that word's FSRS schedule.
     */
    fun submitSavedSentencePractice(
        sentenceWithVocab: SavedSentenceWithVocab,
        exerciseType: String,
        gradedCorrect: Boolean,
        responseTimeMs: Long
    ) {
        viewModelScope.launch {
            val linkedVocab = sentenceWithVocab.vocab.firstOrNull()
            repository.recordSentenceReview(
                sentence = sentenceWithVocab.sentence,
                vocab = linkedVocab,
                sessionId = null,
                rating = if (gradedCorrect) ReviewRating.GOOD else ReviewRating.AGAIN,
                exerciseType = exerciseType,
                gradedCorrect = gradedCorrect,
                responseTimeMs = responseTimeMs
            )
        }
    }

    // --- Stage 3 / Companion A: memory the learner controls ---
    fun addCompanionMemory(kind: String, content: String) {
        if (content.isBlank()) return
        viewModelScope.launch {
            repository.addCompanionMemory(kind, content)
            emitMessage("Memory saved.")
        }
    }

    fun correctCompanionMemory(memory: CompanionMemoryEntity, newContent: String) {
        if (newContent.isBlank()) return
        viewModelScope.launch {
            repository.correctCompanionMemory(memory, newContent)
            emitMessage("Memory corrected.")
        }
    }

    fun deleteCompanionMemory(id: Long) {
        viewModelScope.launch {
            repository.deleteCompanionMemory(id)
            emitMessage("Memory deleted.")
        }
    }

    fun deleteAllCompanionMemories() {
        viewModelScope.launch {
            repository.deleteAllCompanionMemories()
            emitMessage("All companion memories deleted.")
        }
    }

    fun updateCompanionProfile(profile: CompanionProfileEntity) {
        viewModelScope.launch { repository.updateCompanionProfile(profile) }
    }

    // --- Settings & Notifications ---
    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch { prefsStore.setThemeMode(mode) }
    }

    fun setDailyGoal(goal: Int) {
        viewModelScope.launch { prefsStore.setDailyReviewGoal(goal) }
    }

    fun setReadingFontSize(sizeSp: Float) {
        viewModelScope.launch { prefsStore.setReadingFontSize(sizeSp) }
    }

    fun setTtsRate(rate: Float) {
        viewModelScope.launch { prefsStore.setTtsSpeechRate(rate) }
    }

    fun setTtsPitch(pitch: Float) {
        viewModelScope.launch { prefsStore.setTtsPitch(pitch) }
    }

    fun setTtsVoiceName(name: String) {
        viewModelScope.launch { prefsStore.setTtsVoiceName(name) }
    }

    fun setAiVoiceEnabled(enabled: Boolean) {
        viewModelScope.launch { prefsStore.setAiVoiceEnabled(enabled) }
    }

    fun setAiVoiceName(name: String) {
        viewModelScope.launch { prefsStore.setAiVoiceName(name) }
    }

    fun setPreferUsVoice(prefer: Boolean) {
        viewModelScope.launch { prefsStore.setPreferAmericanEnglish(prefer) }
    }

    fun setNotificationsEnabled(enabled: Boolean) {
        viewModelScope.launch {
            prefsStore.setNotificationsEnabled(enabled)
            NotificationScheduler.rescheduleAll(app)
        }
    }

    fun setQuietHours(enabled: Boolean, startHour: Int, endHour: Int) {
        viewModelScope.launch { prefsStore.setQuietHours(enabled, startHour, endHour) }
    }

    fun addReminderSchedule(label: String, hour: Int, minute: Int) {
        viewModelScope.launch {
            val id = repository.addNotificationSchedule(label, hour, minute)
            NotificationScheduler.scheduleReminder(app, id, hour, minute)
            emitMessage("Reminder scheduled for %02d:%02d.".format(hour, minute))
        }
    }

    fun toggleReminderSchedule(schedule: NotificationScheduleEntity, enabled: Boolean) {
        viewModelScope.launch {
            repository.updateNotificationSchedule(schedule.copy(isEnabled = enabled))
            if (enabled) NotificationScheduler.scheduleReminder(app, schedule.id, schedule.hour, schedule.minute)
            else NotificationScheduler.cancelReminder(app, schedule.id)
        }
    }

    fun deleteReminderSchedule(schedule: NotificationScheduleEntity) {
        viewModelScope.launch {
            NotificationScheduler.cancelReminder(app, schedule.id)
            repository.deleteNotificationSchedule(schedule)
            emitMessage("Reminder removed.")
        }
    }

    fun sendTestNotificationNow() {
        viewModelScope.launch {
            val sent = NotificationScheduler.sendWordNotificationNow(app, forceIgnoreQuietHours = true)
            emitMessage(
                if (sent) "Local vocabulary reminder sent!"
                else "Enable notification permission or add a vocabulary word first."
            )
        }
    }

    // ------------------------------------------------ vocabulary-first rebuild

    fun ensureDailyArticle(forceNewTopic: String? = null) {
        if (_dailyArticleState.value.isLoading) return
        viewModelScope.launch {
            _dailyArticleState.value = _dailyArticleState.value.copy(isLoading = true, message = "")
            val dateKey = DailyArticleLogic.dateKey()
            val existing = if (forceNewTopic == null) repository.findDailyArticle(dateKey) else null
            if (existing != null) {
                _dailyArticleState.value = DailyArticleUiState(
                    materialId = existing.id,
                    title = existing.title,
                    topic = existing.category.removePrefix("Daily article · "),
                    message = "Today's article is ready. Tap any word you don't know."
                )
                return@launch
            }
            val currentSettings = prefsStore.getCurrent()
            val topic = forceNewTopic ?: DailyArticleLogic.topicForDay(currentSettings.articleTopics)
            val focusWords = ReviewQueueLogic.weakWords(vocabulary.value.map { it.vocab }, limit = 6)
                .map { it.term }
            var message = ""
            val article = if (currentSettings.geminiApiKey.isNotBlank()) {
                when (val result = geminiClient.generate(
                    currentSettings.geminiApiKey,
                    DailyArticleLogic.articlePrompt(topic, currentSettings.englishLevel, focusWords)
                )) {
                    is GeminiClient.Result.Success ->
                        DailyArticleLogic.parseArticleResponse(result.text, topic)
                            ?: DailyArticleLogic.bundledForDay().also {
                                message = "Gemini's article was unclear, so here is an offline article."
                            }
                    is GeminiClient.Result.Error -> DailyArticleLogic.bundledForDay().also {
                        message = result.message + " Showing an offline article instead."
                    }
                }
            } else {
                message = "Offline article. Add a free Gemini key in Settings for a new AI article every day."
                DailyArticleLogic.bundledForDay()
            }
            val saveKey = if (forceNewTopic == null) dateKey
                else dateKey + "-" + System.currentTimeMillis()
            val id = repository.saveDailyArticle(saveKey, article)
            _dailyArticleState.value = DailyArticleUiState(
                materialId = id,
                title = article.title,
                topic = article.topic,
                message = message.ifBlank { "New article ready (${article.source}). Tap any word you don't know." }
            )
        }
    }

    fun startAudiobook() {
        val vocab = vocabulary.value
        if (vocab.isEmpty()) {
            emitMessage("Save some words first, then listen to them here.")
            return
        }
        val entries = VocabAudiobookLogic.buildQueue(
            vocab = vocab.map { it.vocab },
            examplesByVocabId = vocab.associate { it.vocab.id to it.examples.map { e -> e.sentence } }
        )
        _audiobookState.value = AudiobookUiState(entries = entries, currentIndex = 0, isPlaying = true)
        playAudiobookFrom(0)
    }

    private fun playAudiobookFrom(index: Int) {
        val entries = _audiobookState.value.entries
        if (index !in entries.indices) return
        _audiobookState.value = _audiobookState.value.copy(currentIndex = index, isPlaying = true)
        ttsController.startSentencePlayback(entries.map { it.script }, index) { finished ->
            val next = finished + 1
            _audiobookState.value = if (next < entries.size) {
                _audiobookState.value.copy(currentIndex = next, isPlaying = true)
            } else {
                _audiobookState.value.copy(isPlaying = false)
            }
        }
    }

    fun pauseAudiobook() {
        ttsController.stop()
        _audiobookState.value = _audiobookState.value.copy(isPlaying = false)
    }

    fun resumeAudiobook() {
        val state = _audiobookState.value
        if (state.entries.isEmpty()) startAudiobook()
        else playAudiobookFrom(state.currentIndex.coerceAtLeast(0))
    }

    fun nextAudiobook() {
        val state = _audiobookState.value
        playAudiobookFrom(VocabAudiobookLogic.nextIndex(state.currentIndex, state.entries.size))
    }

    fun previousAudiobook() {
        val state = _audiobookState.value
        playAudiobookFrom(VocabAudiobookLogic.previousIndex(state.currentIndex, state.entries.size))
    }

    fun sendSpeakMessage(text: String) {
        val clean = text.trim()
        if (clean.isBlank() || _speakChatState.value.isThinking) return
        val history = _speakChatState.value.messages
        _speakChatState.value = _speakChatState.value.copy(
            messages = history + SpeakMessage(true, clean),
            isThinking = true
        )
        viewModelScope.launch {
            val currentSettings = prefsStore.getCurrent()
            val focusWords = ReviewQueueLogic.weakWords(vocabulary.value.map { it.vocab }, limit = 6)
                .map { it.term }
            val reply = if (currentSettings.geminiApiKey.isNotBlank()) {
                when (val result = geminiClient.generate(
                    currentSettings.geminiApiKey,
                    SpeakChatLogic.chatPrompt(history, clean, currentSettings.englishLevel, focusWords)
                )) {
                    is GeminiClient.Result.Success -> SpeakChatLogic.parseReply(result.text)
                    is GeminiClient.Result.Error ->
                        SpeakChatLogic.offlineReply(clean, history.size).copy(tip = result.message)
                }
            } else {
                SpeakChatLogic.offlineReply(clean, history.size)
            }
            _speakChatState.value = _speakChatState.value.copy(
                messages = _speakChatState.value.messages +
                    SpeakMessage(false, reply.reply, reply.correction),
                isThinking = false,
                lastTip = reply.tip
            )
            ttsController.speakWord(reply.reply)
        }
    }

    fun speakText(text: String) = ttsController.speakWord(text)

    fun setGeminiApiKey(key: String) {
        viewModelScope.launch {
            prefsStore.setGeminiApiKey(key)
            emitMessage(if (key.isBlank()) "Gemini key removed." else "Gemini key saved on this device.")
        }
    }

    fun setNewWordsPerDay(count: Int) {
        viewModelScope.launch { prefsStore.setNewWordsPerDay(count) }
    }

    fun setArticleTopics(topics: String) {
        viewModelScope.launch { prefsStore.setArticleTopics(topics) }
    }

    fun setEnglishLevel(level: String) {
        viewModelScope.launch { prefsStore.setEnglishLevel(level) }
    }

    fun setTranscriptSyncOffsetMs(offsetMs: Int) {
        viewModelScope.launch { prefsStore.setTranscriptSyncOffsetMs(offsetMs) }
    }

    /** One simple daily reminder at the time chosen in Settings. */
    fun setNotificationTime(hour: Int, minute: Int) {
        viewModelScope.launch {
            prefsStore.setNotificationTime(hour, minute)
            val existing = notificationSchedules.value.firstOrNull { it.label == DAILY_REMINDER_LABEL }
            val id = if (existing != null) {
                repository.updateNotificationSchedule(
                    existing.copy(hour = hour, minute = minute, isEnabled = true)
                )
                existing.id
            } else {
                repository.addNotificationSchedule(DAILY_REMINDER_LABEL, hour, minute)
            }
            NotificationScheduler.scheduleReminder(app, id, hour, minute)
            emitMessage("Daily vocabulary reminder set for %02d:%02d.".format(hour, minute))
        }
    }

    override fun onCleared() {
        super.onCleared()
        ttsController.release()
        audioPlayer.release()
    }
}
