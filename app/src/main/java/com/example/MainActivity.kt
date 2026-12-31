package com.example

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.core.SubtitleParser
import com.example.core.ThemeMode
import com.example.ui.components.WordPopupSheet
import com.example.ui.navigation.Routes
import com.example.ui.navigation.allRailDestinations
import com.example.ui.navigation.primaryBottomDestinations
import com.example.core.ReviewQueueLogic
import com.example.ui.screens.ReadScreen
import com.example.ui.screens.SpeakScreen
import com.example.ui.screens.TodayScreen
import com.example.ui.screens.WordsHeader
import com.example.ui.screens.LibraryScreen
import com.example.ui.screens.ProgressScreen
import com.example.ui.screens.ReaderScreen
import com.example.ui.screens.ReviewScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.VideoPlayerScreen
import com.example.ui.screens.CompanionMemoryScreen
import com.example.ui.screens.VocabDetailScreen
import com.example.ui.screens.VocabularyScreen
import com.example.ui.theme.FluentPathTheme
import com.example.ui.viewmodel.MainViewModel

class MainActivity : ComponentActivity() {
    private var incomingSharedText: String? = null
    private var incomingNavRoute: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        enableEdgeToEdge()
        parseIntent(intent)

        setContent {
            val vm: MainViewModel = viewModel()
            val settings by vm.settings.collectAsStateWithLifecycle()
            val darkTheme = when (settings.themeMode) {
                ThemeMode.SYSTEM -> isSystemInDarkTheme()
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
            }

            LaunchedEffect(incomingSharedText) {
                incomingSharedText?.let { text ->
                    incomingSharedText = null
                    vm.handleSharedText(text)
                }
            }
            LaunchedEffect(incomingNavRoute) {
                incomingNavRoute?.let { route ->
                    incomingNavRoute = null
                    vm.requestNavigate(route)
                }
            }

            FluentPathTheme(darkTheme = darkTheme) {
                FluentPathRoot(viewModel = vm)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        parseIntent(intent)
    }

    private fun parseIntent(intent: Intent?) {
        if (intent == null) return
        when (intent.action) {
            Intent.ACTION_SEND -> {
                if (intent.type == "text/plain") {
                    incomingSharedText = intent.getStringExtra(Intent.EXTRA_TEXT)
                }
            }
            Intent.ACTION_VIEW -> {
                val data = intent.data
                if (data != null) {
                    val linkedUrl = data.getQueryParameter("url") ?: data.toString()
                    if (SubtitleParser.isValidYouTubeUrl(linkedUrl)) {
                        incomingSharedText = linkedUrl
                    }
                }
            }
        }
        intent.getStringExtra("navigate_to")?.let { route ->
            incomingNavRoute = route
        }
    }
}

@Composable
private fun FluentPathRoot(viewModel: MainViewModel) {
    val navController = rememberNavController()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }

    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val collections by viewModel.collections.collectAsStateWithLifecycle()
    val materials by viewModel.materials.collectAsStateWithLifecycle()
    val vocabulary by viewModel.vocabulary.collectAsStateWithLifecycle()
    val reviewEvents by viewModel.reviewEvents.collectAsStateWithLifecycle()
    val analytics by viewModel.analytics.collectAsStateWithLifecycle()
    val ttsState by viewModel.ttsState.collectAsStateWithLifecycle()
    val audioState by viewModel.audioState.collectAsStateWithLifecycle()
    val wordPopup by viewModel.wordPopup.collectAsStateWithLifecycle()
    val reviewState by viewModel.reviewState.collectAsStateWithLifecycle()
    val aiHelperState by viewModel.aiHelperState.collectAsStateWithLifecycle()
    val schedules by viewModel.notificationSchedules.collectAsStateWithLifecycle()
    val pendingNavRoute by viewModel.pendingNavRoute.collectAsStateWithLifecycle()
    val transcriptStatus by viewModel.transcriptStatus.collectAsStateWithLifecycle()
    val dailyArticle by viewModel.dailyArticleState.collectAsStateWithLifecycle()
    val audiobook by viewModel.audiobookState.collectAsStateWithLifecycle()
    val speakChat by viewModel.speakChatState.collectAsStateWithLifecycle()
    val modelStatuses by viewModel.modelStatuses.collectAsStateWithLifecycle()
    val transcriptionProgressMap by viewModel.transcriptionProgressMap.collectAsStateWithLifecycle()
    val availableStorageBytes by viewModel.availableStorageBytes.collectAsStateWithLifecycle()
    val savedSentences by viewModel.savedSentences.collectAsStateWithLifecycle()
    val companionProfile by viewModel.companionProfile.collectAsStateWithLifecycle()
    val companionMemories by viewModel.companionMemories.collectAsStateWithLifecycle()
    val resumeMediaHolder = remember { object { var action: () -> Unit = {} } }

    val savedWordSet = remember(vocabulary) {
        vocabulary.map { SubtitleParser.normalizeTerm(it.vocab.term) }.toSet()
    }

    LaunchedEffect(Unit) {
        viewModel.events.collect { event ->
            snackbarHostState.showSnackbar(event.message)
        }
    }

    LaunchedEffect(pendingNavRoute) {
        pendingNavRoute?.let { route ->
            viewModel.consumePendingNav()
            navController.navigate(route)
        }
    }

    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStackEntry?.destination?.route
    val isTopLevel = currentRoute in setOf(
        Routes.HOME, Routes.READ, Routes.LIBRARY, Routes.VOCABULARY, Routes.SPEAK,
        Routes.REVIEW, Routes.PROGRESS, Routes.SETTINGS
    )

    fun navigateTopLevel(route: String) {
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 600.dp

        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            bottomBar = {
                if (isTopLevel && !useRail) {
                    NavigationBar(
                        windowInsets = WindowInsets.navigationBars,
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        tonalElevation = 0.dp
                    ) {
                        primaryBottomDestinations.forEach { dest ->
                            val selected = currentRoute == dest.route
                            NavigationBarItem(
                                selected = selected,
                                onClick = { navigateTopLevel(dest.route) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                        contentDescription = dest.label
                                    )
                                },
                                label = { Text(dest.label) },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                    selectedTextColor = MaterialTheme.colorScheme.primary,
                                    indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                                ),
                                modifier = Modifier.testTag(dest.testTag)
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (isTopLevel && useRail) {
                    NavigationRail(
                        modifier = Modifier.windowInsetsPadding(WindowInsets.navigationBars)
                    ) {
                        Spacer(Modifier.weight(0.2f))
                        allRailDestinations.forEach { dest ->
                            val selected = currentRoute == dest.route
                            NavigationRailItem(
                                selected = selected,
                                onClick = { navigateTopLevel(dest.route) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                        contentDescription = dest.label
                                    )
                                },
                                label = { Text(dest.label) },
                                colors = NavigationRailItemDefaults.colors(
                                    selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                    selectedTextColor = MaterialTheme.colorScheme.primary,
                                    indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                                ),
                                modifier = Modifier.testTag(dest.testTag)
                            )
                        }
                        Spacer(Modifier.weight(1f))
                    }
                }

                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.TopCenter
                ) {
                    NavHost(
                        navController = navController,
                        startDestination = Routes.HOME,
                        modifier = if (useRail) Modifier.widthIn(max = 840.dp) else Modifier.fillMaxSize()
                    ) {
                        composable(Routes.HOME) {
                            TodayScreen(
                                analytics = analytics,
                                settings = settings,
                                vocabulary = vocabulary,
                                dailyArticle = dailyArticle,
                                onEnsureDailyArticle = { viewModel.ensureDailyArticle() },
                                onOpenDailyArticle = { id -> navController.navigate(Routes.reader(id)) },
                                onStartReview = {
                                    navController.navigate(Routes.REVIEW)
                                    viewModel.startReviewSession(practiceAllIfNoneDue = true)
                                },
                                onOpenWords = { navigateTopLevel(Routes.VOCABULARY) },
                                onOpenSpeak = { navigateTopLevel(Routes.SPEAK) },
                                onOpenLibrary = { navigateTopLevel(Routes.LIBRARY) },
                                onOpenProgress = { navController.navigate(Routes.PROGRESS) },
                                onOpenSettings = { navigateTopLevel(Routes.SETTINGS) },
                                onOpenVocabDetail = { id -> navController.navigate(Routes.vocabDetail(id)) }
                            )
                        }

                        composable(Routes.READ) {
                            ReadScreen(
                                settings = settings,
                                materials = materials,
                                dailyArticle = dailyArticle,
                                onEnsureDailyArticle = { topic -> viewModel.ensureDailyArticle(topic) },
                                onOpenMaterial = { mat -> navController.navigate(Routes.reader(mat.id)) },
                                onOpenSettings = { navigateTopLevel(Routes.SETTINGS) }
                            )
                        }

                        composable(Routes.SPEAK) {
                            SpeakScreen(
                                state = speakChat,
                                hasGeminiKey = settings.geminiApiKey.isNotBlank(),
                                onSend = viewModel::sendSpeakMessage,
                                onSpeak = viewModel::speakText,
                                onOpenSettings = { navigateTopLevel(Routes.SETTINGS) }
                            )
                        }

                        composable(Routes.LIBRARY) {
                            LibraryScreen(
                                materials = materials,
                                collections = collections,
                                onOpenMaterial = { mat ->
                                    if (mat.contentType in setOf("YOUTUBE", "SRT", "VTT", "AUDIO", "VIDEO")) {
                                        navController.navigate(Routes.videoPlayer(mat.id))
                                    } else {
                                        navController.navigate(Routes.reader(mat.id))
                                    }
                                },
                                onAddYouTube = { url, title, subs, colId ->
                                    viewModel.addYouTubeMaterial(url, title, subs, colId)
                                },
                                onAddText = { title, type, text, cat, colId ->
                                    viewModel.addTextMaterial(title, type, text, cat, colId)
                                },
                                onImportUri = { uri, colId -> viewModel.importFileMaterial(context, uri, colId) },
                                onUpdateMaterial = viewModel::updateMaterial,
                                onDeleteMaterial = viewModel::deleteMaterial,
                                onCreateCollection = viewModel::createCollection
                            )
                        }

                        composable(Routes.VOCABULARY) {
                            VocabularyScreen(
                                vocabulary = vocabulary,
                                collections = collections,
                                onOpenDetail = { id -> navController.navigate(Routes.vocabDetail(id)) },
                                onSpeak = viewModel.ttsController::speakWord,
                                onAddManualVocab = viewModel::saveManualVocab,
                                onUpdateDuplicate = { existing, draft ->
                                    viewModel.updateVocab(existing, draft, preserveHistory = true)
                                },
                                savedSentences = savedSentences,
                                onDeleteSavedSentence = viewModel::deleteSavedSentence,
                                onAddManualSentence = { text -> viewModel.saveSentence(text) },
                                onSavedSentencePractice = viewModel::submitSavedSentencePractice,
                                header = {
                                    WordsHeader(
                                        dueCount = analytics.dueWords,
                                        totalCount = vocabulary.size,
                                        weakTerms = ReviewQueueLogic.weakWords(
                                            vocabulary.map { it.vocab }, limit = 5
                                        ).map { it.term },
                                        audiobook = audiobook,
                                        onStartReview = {
                                            navController.navigate(Routes.REVIEW)
                                            viewModel.startReviewSession(practiceAllIfNoneDue = true)
                                        },
                                        onStartAudiobook = viewModel::startAudiobook,
                                        onPauseAudiobook = viewModel::pauseAudiobook,
                                        onResumeAudiobook = viewModel::resumeAudiobook,
                                        onNextAudiobook = viewModel::nextAudiobook,
                                        onPreviousAudiobook = viewModel::previousAudiobook
                                    )
                                }
                            )
                        }

                        composable(Routes.REVIEW) {
                            ReviewScreen(
                                dueCount = analytics.dueWords,
                                totalVocabCount = vocabulary.size,
                                sessionState = reviewState,
                                onStartSession = viewModel::startReviewSession,
                                onSelectChoice = viewModel::selectReviewChoice,
                                onUpdateGuess = viewModel::updateReviewGuess,
                                onReveal = viewModel::revealReviewAnswer,
                                onRate = viewModel::submitReviewRating,
                                onSpeak = viewModel.ttsController::speakWord,
                                onExitSession = viewModel::exitReviewSession
                            )
                        }

                        composable(Routes.PROGRESS) {
                            ProgressScreen(
                                analytics = analytics,
                                onOpenVocabDetail = { id -> navController.navigate(Routes.vocabDetail(id)) }
                            )
                        }

                        composable(Routes.SETTINGS) {
                            SettingsScreen(
                                settings = settings,
                                ttsState = ttsState,
                                schedules = schedules,
                                modelStatuses = modelStatuses,
                                availableStorageBytes = availableStorageBytes,
                                onThemeChange = viewModel::setThemeMode,
                                onDailyGoalChange = viewModel::setDailyGoal,
                                onTtsRateChange = viewModel::setTtsRate,
                                onPreferUsChange = viewModel::setPreferUsVoice,
                                onNotificationsEnabledChange = viewModel::setNotificationsEnabled,
                                onQuietHoursChange = viewModel::setQuietHours,
                                onAddSchedule = viewModel::addReminderSchedule,
                                onToggleSchedule = viewModel::toggleReminderSchedule,
                                onDeleteSchedule = viewModel::deleteReminderSchedule,
                                onTestNotification = viewModel::sendTestNotificationNow,
                                onTestVoice = { viewModel.ttsController.speakWord("Welcome to FluentPath. Steady daily practice leads to lasting fluency.") },
                                onSelectModel = viewModel::setSelectedModel,
                                onDownloadModel = viewModel::downloadModel,
                                onCancelModelDownload = viewModel::cancelModelDownload,
                                onDeleteModel = viewModel::deleteModel,
                                onVerifyModel = viewModel::verifyModel,
                                onLanguageChange = viewModel::setTranscriptionLanguage,
                                onThreadsChange = viewModel::setTranscriptionThreads,
                                onBalancedModeChange = viewModel::setBalancedMode,
                                onAllowMobileDataChange = viewModel::setAllowMobileDataModelDownloads,
                                onGeminiKeyChange = viewModel::setGeminiApiKey,
                                onNewWordsPerDayChange = viewModel::setNewWordsPerDay,
                                onNotificationTimeChange = viewModel::setNotificationTime,
                                onArticleTopicsChange = viewModel::setArticleTopics,
                                onEnglishLevelChange = viewModel::setEnglishLevel,
                                onTtsPitchChange = viewModel::setTtsPitch,
                                onTtsVoiceChange = viewModel::setTtsVoiceName,
                                onAiVoiceEnabledChange = viewModel::setAiVoiceEnabled,
                                onAiVoiceNameChange = viewModel::setAiVoiceName,
                                onTranscriptSyncOffsetChange = viewModel::setTranscriptSyncOffsetMs,
                                onOpenMemory = { navController.navigate(Routes.COMPANION_MEMORY) }
                            )
                        }

                        composable(Routes.COMPANION_MEMORY) {
                            CompanionMemoryScreen(
                                profile = companionProfile,
                                memories = companionMemories,
                                onAddMemory = viewModel::addCompanionMemory,
                                onCorrectMemory = viewModel::correctCompanionMemory,
                                onDeleteMemory = viewModel::deleteCompanionMemory,
                                onDeleteAllMemories = viewModel::deleteAllCompanionMemories,
                                onUpdateProfile = viewModel::updateCompanionProfile,
                                onBack = { navController.popBackStack() }
                            )
                        }

                        composable(
                            route = Routes.READER,
                            arguments = listOf(navArgument("materialId") { type = NavType.LongType })
                        ) { entry ->
                            val matId = entry.arguments?.getLong("materialId") ?: 0L
                            val mat by viewModel.observeMaterial(matId).collectAsStateWithLifecycle(initialValue = null)
                            ReaderScreen(
                                material = mat,
                                savedWords = savedWordSet,
                                settings = settings,
                                ttsState = ttsState,
                                aiHelperState = aiHelperState,
                                onLoadProgress = { viewModel.loadReadingProgress(matId) },
                                onSaveProgress = { idx, total -> viewModel.saveReadingProgress(matId, idx, total) },
                                onWordClick = { word, sentence ->
                                    viewModel.openWordPopup(word, sentence, mat?.title ?: "Reader", matId)
                                },
                                onStartPlayback = { sentences, start, onStep ->
                                    viewModel.ttsController.startSentencePlayback(sentences, start, onStep)
                                },
                                onStopPlayback = viewModel.ttsController::stop,
                                onUpdateFontSize = viewModel::setReadingFontSize,
                                onUpdateSpeechRate = viewModel::setTtsRate,
                                onExtractVocabAi = viewModel::extractVocabWithAi,
                                onSaveExtractedWord = { w ->
                                    viewModel.saveExtractedWord(w, mat?.title ?: "Reader", matId)
                                },
                                onClearAiHelper = viewModel::clearAiHelper,
                                onBack = { navController.popBackStack() },
                                onSaveSentence = { sentence ->
                                    viewModel.saveSentence(
                                        text = sentence,
                                        sourceLabel = mat?.title ?: "Reader",
                                        sourceMaterialId = matId,
                                        timingProvenance = "MANUAL"
                                    )
                                }
                            )
                        }

                        composable(
                            route = Routes.VIDEO_PLAYER,
                            arguments = listOf(navArgument("materialId") { type = NavType.LongType })
                        ) { entry ->
                            val matId = entry.arguments?.getLong("materialId") ?: 0L
                            val mat by viewModel.observeMaterial(matId).collectAsStateWithLifecycle(initialValue = null)
                            val cues by viewModel.observeSubtitlesWithWords(matId).collectAsStateWithLifecycle(initialValue = emptyList())
                            VideoPlayerScreen(
                                material = mat,
                                cues = cues,
                                savedWords = savedWordSet,
                                audioPlayer = viewModel.audioPlayer,
                                audioState = audioState,
                                transcriptStatus = transcriptStatus,
                                selectedModelId = settings.selectedModelId,
                                modelStatus = modelStatuses[settings.selectedModelId],
                                transcriptionProgress = transcriptionProgressMap[matId],
                                onWordClick = { word, sentence ->
                                    viewModel.openWordPopup(word, sentence, mat?.title ?: "Video", matId)
                                },
                                onRegisterResumeCallback = { callback ->
                                    resumeMediaHolder.action = callback
                                },
                                onImportSubtitleUri = { uri -> viewModel.importSubtitlesForMaterial(context, matId, uri) },
                                onAttachManualTranscript = { text -> viewModel.attachManualTranscript(matId, text) },
                                onFetchYouTubeTranscript = { viewModel.fetchYouTubeTranscript(matId) },
                                onStartLocalTranscription = viewModel::startLocalTranscription,
                                onCancelLocalTranscription = viewModel::cancelLocalTranscription,
                                onDismissTranscriptionProgress = viewModel::dismissTranscriptionProgress,
                                onDownloadSelectedModel = viewModel::downloadModel,
                                onClearTranscriptStatus = viewModel::clearTranscriptStatus,
                                onOpenSettings = { navigateTopLevel(Routes.SETTINGS) },
                                syncOffsetMs = settings.transcriptSyncOffsetMs,
                                onSyncOffsetChange = viewModel::setTranscriptSyncOffsetMs,
                                onSaveProgress = { idx, total, posMs ->
                                    viewModel.saveReadingProgress(matId, idx, total, posMs)
                                },
                                onBack = { navController.popBackStack() },
                                onSaveSentence = { cue ->
                                    // Keep the cue's real timing/provenance exactly;
                                    // untimed cues save with no timestamps.
                                    val timed = cue.timingSource != "UNTIMED" && cue.startMs >= 0
                                    viewModel.saveSentence(
                                        text = cue.text,
                                        sourceLabel = mat?.title ?: "Video",
                                        sourceMaterialId = matId,
                                        sourceCueId = cue.id.takeIf { it != 0L },
                                        startMs = if (timed) cue.startMs else null,
                                        endMs = if (timed) cue.endMs else null,
                                        timingProvenance = cue.timingProvenance
                                    )
                                }
                            )
                        }

                        composable(
                            route = Routes.VOCAB_DETAIL,
                            arguments = listOf(navArgument("vocabId") { type = NavType.LongType })
                        ) { entry ->
                            val vocabId = entry.arguments?.getLong("vocabId") ?: 0L
                            val details by viewModel.observeVocabDetail(vocabId).collectAsStateWithLifecycle(initialValue = null)
                            val history by viewModel.observeVocabHistory(vocabId).collectAsStateWithLifecycle(initialValue = emptyList())
                            val wordSentences by viewModel.observeSavedSentencesForVocab(vocabId).collectAsStateWithLifecycle(initialValue = emptyList())
                            VocabDetailScreen(
                                details = details,
                                history = history,
                                aiHelperState = aiHelperState,
                                onSpeak = viewModel.ttsController::speakWord,
                                onEnrichAi = viewModel::enrichVocabDetailWithAi,
                                onCompareSimilar = viewModel::explainSimilarWords,
                                onExplainIdiom = viewModel::explainIdiomOrUsage,
                                onClearAiHelper = viewModel::clearAiHelper,
                                onUpdate = { existing, draft -> viewModel.updateVocab(existing, draft, preserveHistory = true) },
                                onDelete = viewModel::deleteVocab,
                                onBack = { navController.popBackStack() },
                                savedSentences = wordSentences
                            )
                        }
                    }
                }
            }
        }
    }

    wordPopup?.let { popupState ->
        WordPopupSheet(
            state = popupState,
            onSpeak = viewModel.ttsController::speakWord,
            onEnrichAi = { viewModel.enrichPopupWithAi(forceRefresh = false) },
            onSave = { ar, def, pos, ipa, syn, ex, updateDup ->
                viewModel.saveWordFromPopup(ar, def, pos, ipa, syn, ex, updateDup)
                resumeMediaHolder.action()
            },
            onDismiss = {
                viewModel.dismissWordPopup()
                resumeMediaHolder.action()
            }
        )
    }
}
