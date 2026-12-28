package com.example.core

import android.content.Context
import com.example.core.transcription.AudioPreprocessor
import com.example.core.transcription.LocalTranscriptionEngine
import com.example.core.transcription.ModelManager
import com.example.core.transcription.TranscriptionManager
import com.example.data.local.FluentPathDatabase
import com.example.data.repository.FluentPathRepository

class AppContainer(context: Context) {
    private val appContext = context.applicationContext
    val database: FluentPathDatabase = FluentPathDatabase.getInstance(appContext)
    val repository: FluentPathRepository = FluentPathRepository(database)
    val preferencesStore: PreferencesStore = PreferencesStore(appContext)
    val aiService: AiVocabularyService = AiVocabularyService(database.aiCacheDao())
    val youTubeCaptionFetcher: YouTubeCaptionFetcher = YouTubeCaptionFetcher()
    val ttsController: TtsController = TtsController(appContext)
    val audioPlayer: AudioPlayerController = AudioPlayerController(appContext)
    val modelManager: ModelManager = ModelManager(appContext)
    val audioPreprocessor: AudioPreprocessor = AudioPreprocessor(appContext)
    val transcriptionEngine: LocalTranscriptionEngine = LocalTranscriptionEngine(modelManager)
    val transcriptionManager: TranscriptionManager = TranscriptionManager(
        context = appContext,
        repository = repository,
        modelManager = modelManager,
        engine = transcriptionEngine
    )
}
