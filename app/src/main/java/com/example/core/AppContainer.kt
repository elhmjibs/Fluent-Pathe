package com.example.core

import android.content.Context
import com.example.data.local.FluentPathDatabase
import com.example.data.repository.FluentPathRepository

class AppContainer(context: Context) {
    private val appContext = context.applicationContext
    val database: FluentPathDatabase = FluentPathDatabase.getInstance(appContext)
    val repository: FluentPathRepository = FluentPathRepository(database)
    val preferencesStore: PreferencesStore = PreferencesStore(appContext)
    val aiService: AiVocabularyService = AiVocabularyService(database.aiCacheDao())
    val ttsController: TtsController = TtsController(appContext)
    val audioPlayer: AudioPlayerController = AudioPlayerController(appContext)
    val transcriptionRepository: TranscriptionRepository = TranscriptionRepository(appContext)
}
