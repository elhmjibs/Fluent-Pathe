package com.example.ui.screens

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Article
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.core.DailyArticleLogic
import com.example.core.LearningAnalytics
import com.example.core.ReviewQueueLogic
import com.example.core.UserSettings
import com.example.data.local.LearningMaterialEntity
import com.example.data.local.VocabWithDetails
import com.example.ui.viewmodel.AudiobookUiState
import com.example.ui.viewmodel.DailyArticleUiState
import com.example.ui.viewmodel.SpeakChatUiState

@Composable
private fun SectionCard(content: @Composable () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        shape = MaterialTheme.shapes.large,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) { content() }
    }
}

@Composable
fun TodayScreen(
    analytics: LearningAnalytics,
    settings: UserSettings,
    vocabulary: List<VocabWithDetails>,
    dailyArticle: DailyArticleUiState,
    onEnsureDailyArticle: () -> Unit,
    onOpenDailyArticle: (Long) -> Unit,
    onStartReview: () -> Unit,
    onOpenWords: () -> Unit,
    onOpenSpeak: () -> Unit,
    onOpenLibrary: () -> Unit,
    onOpenProgress: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenVocabDetail: (Long) -> Unit
) {
    LaunchedEffect(Unit) { onEnsureDailyArticle() }
    val weak = remember(vocabulary) {
        ReviewQueueLogic.weakWords(vocabulary.map { it.vocab }, limit = 5)
    }
    val goalProgress = if (settings.dailyReviewGoal > 0) {
        (analytics.todayReviewed.toFloat() / settings.dailyReviewGoal).coerceIn(0f, 1f)
    } else 0f

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Today", style = MaterialTheme.typography.displayMedium)
                    Text(
                        "Words first: read a little, review what is due, speak a little.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(onClick = onOpenSettings) {
                    Icon(Icons.Rounded.Settings, contentDescription = "Settings")
                }
            }
        }
        item {
            SectionCard {
                Text("Your words", style = MaterialTheme.typography.titleMedium)
                Text(
                    "${analytics.dueWords} due today · ${analytics.totalWords} saved · " +
                        "${analytics.masteredWords} mastered · ${analytics.streakDays}-day streak",
                    style = MaterialTheme.typography.bodyMedium
                )
                LinearProgressIndicator(progress = { goalProgress }, modifier = Modifier.fillMaxWidth())
                Text(
                    "Reviewed ${analytics.todayReviewed} of ${settings.dailyReviewGoal} today",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Button(onClick = onStartReview, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Rounded.Psychology, contentDescription = null)
                    Spacer(Modifier.padding(horizontal = 4.dp))
                    Text(if (analytics.dueWords > 0) "Review ${analytics.dueWords} due words" else "Practice words")
                }
                OutlinedButton(onClick = onOpenWords, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Rounded.Headphones, contentDescription = null)
                    Spacer(Modifier.padding(horizontal = 4.dp))
                    Text("Listen to my vocabulary (audiobook)")
                }
            }
        }
        item {
            SectionCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.AutoMirrored.Rounded.Article, contentDescription = null)
                    Spacer(Modifier.padding(horizontal = 4.dp))
                    Text("Daily article", style = MaterialTheme.typography.titleMedium)
                }
                when {
                    dailyArticle.isLoading -> Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        CircularProgressIndicator()
                        Text("Preparing today's article…")
                    }
                    dailyArticle.materialId != null -> {
                        Text(dailyArticle.title, style = MaterialTheme.typography.titleSmall)
                        if (dailyArticle.message.isNotBlank()) {
                            Text(
                                dailyArticle.message,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Button(
                            onClick = { dailyArticle.materialId?.let(onOpenDailyArticle) },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Read and tap new words") }
                    }
                    else -> Button(onClick = onEnsureDailyArticle, modifier = Modifier.fillMaxWidth()) {
                        Text("Get today's article")
                    }
                }
            }
        }
        if (weak.isNotEmpty()) {
            item {
                SectionCard {
                    Text("Needs more practice", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "These words are the easiest for you to forget right now.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    weak.forEach { word ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onOpenVocabDetail(word.id) }
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(word.term, fontWeight = FontWeight.SemiBold)
                                Text(
                                    word.englishDefinition.ifBlank { word.arabicTranslation },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Text("${word.masteryScore}%", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(onClick = onOpenSpeak, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Rounded.RecordVoiceOver, contentDescription = null)
                    Spacer(Modifier.padding(horizontal = 4.dp))
                    Text("Speak with AI")
                }
                OutlinedButton(onClick = onOpenLibrary, modifier = Modifier.weight(1f)) {
                    Text("YouTube & library")
                }
            }
            OutlinedButton(onClick = onOpenProgress, modifier = Modifier.fillMaxWidth()) {
                Text("See my progress")
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReadScreen(
    settings: UserSettings,
    materials: List<LearningMaterialEntity>,
    dailyArticle: DailyArticleUiState,
    onEnsureDailyArticle: (String?) -> Unit,
    onOpenMaterial: (LearningMaterialEntity) -> Unit,
    onOpenSettings: () -> Unit
) {
    LaunchedEffect(Unit) { onEnsureDailyArticle(null) }
    val pastArticles = remember(materials) {
        materials.filter { DailyArticleLogic.isDailyArticleSource(it.sourceRef) }
    }
    val topics = remember(settings.articleTopics) {
        settings.articleTopics.split(",").map { it.trim() }.filter { it.isNotEmpty() }
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Column {
                Text("Read", style = MaterialTheme.typography.displayMedium)
                Text(
                    "One new article every day (${settings.englishLevel}). " +
                        "Tap any word you don't know to see its meaning and save it.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        item {
            SectionCard {
                Text("Today's article", style = MaterialTheme.typography.titleMedium)
                when {
                    dailyArticle.isLoading -> Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        CircularProgressIndicator()
                        Text("Writing today's article…")
                    }
                    dailyArticle.materialId != null -> {
                        Text(dailyArticle.title, style = MaterialTheme.typography.titleSmall)
                        if (dailyArticle.message.isNotBlank()) {
                            Text(
                                dailyArticle.message,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        val material = materials.firstOrNull { it.id == dailyArticle.materialId }
                        Button(
                            onClick = { material?.let(onOpenMaterial) },
                            enabled = material != null,
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Read now") }
                    }
                    else -> Button(
                        onClick = { onEnsureDailyArticle(null) },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Get today's article") }
                }
                if (settings.geminiApiKey.isBlank()) {
                    Text(
                        "You are reading the offline article pack. Add a free Gemini key in " +
                            "Settings and FluentPath will write a fresh article for you every day.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedButton(onClick = onOpenSettings) { Text("Add free Gemini key") }
                }
            }
        }
        if (topics.isNotEmpty()) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Write me an article about…", style = MaterialTheme.typography.titleMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        topics.take(3).forEach { topic ->
                            FilterChip(
                                selected = false,
                                onClick = { onEnsureDailyArticle(topic) },
                                label = { Text(topic) }
                            )
                        }
                    }
                    if (topics.size > 3) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            topics.drop(3).take(3).forEach { topic ->
                                FilterChip(
                                    selected = false,
                                    onClick = { onEnsureDailyArticle(topic) },
                                    label = { Text(topic) }
                                )
                            }
                        }
                    }
                }
            }
        }
        if (pastArticles.isNotEmpty()) {
            item { Text("Previous daily articles", style = MaterialTheme.typography.titleMedium) }
            items(pastArticles, key = { it.id }) { material ->
                SectionCard {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onOpenMaterial(material) }
                    ) {
                        Text(material.title, fontWeight = FontWeight.SemiBold)
                        Text(
                            material.category,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun WordsHeader(
    dueCount: Int,
    totalCount: Int,
    weakTerms: List<String>,
    audiobook: AudiobookUiState,
    onStartReview: () -> Unit,
    onStartAudiobook: () -> Unit,
    onPauseAudiobook: () -> Unit,
    onResumeAudiobook: () -> Unit,
    onNextAudiobook: () -> Unit,
    onPreviousAudiobook: () -> Unit
) {
    SectionCard {
        Text("Review & listen", style = MaterialTheme.typography.titleMedium)
        Text(
            "$dueCount due today · $totalCount saved words" +
                if (weakTerms.isNotEmpty()) "\nWeakest now: ${weakTerms.joinToString(", ")}" else "",
            style = MaterialTheme.typography.bodyMedium
        )
        Button(onClick = onStartReview, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Rounded.Psychology, contentDescription = null)
            Spacer(Modifier.padding(horizontal = 4.dp))
            Text("Start today's review")
        }
        val current = audiobook.entries.getOrNull(audiobook.currentIndex)
        if (current != null) {
            Text(
                "Audiobook ${audiobook.currentIndex + 1}/${audiobook.entries.size}: ${current.term}",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold
            )
            LinearProgressIndicator(
                progress = {
                    if (audiobook.entries.isEmpty()) 0f
                    else (audiobook.currentIndex + 1).toFloat() / audiobook.entries.size
                },
                modifier = Modifier.fillMaxWidth()
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onPreviousAudiobook, enabled = audiobook.entries.isNotEmpty()) {
                Icon(Icons.Rounded.SkipPrevious, contentDescription = "Previous word")
            }
            Button(onClick = {
                when {
                    audiobook.entries.isEmpty() -> onStartAudiobook()
                    audiobook.isPlaying -> onPauseAudiobook()
                    else -> onResumeAudiobook()
                }
            }) {
                Icon(
                    if (audiobook.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    contentDescription = null
                )
                Spacer(Modifier.padding(horizontal = 4.dp))
                Text(
                    when {
                        audiobook.entries.isEmpty() -> "Play vocabulary audiobook"
                        audiobook.isPlaying -> "Pause"
                        else -> "Resume"
                    }
                )
            }
            IconButton(onClick = onNextAudiobook, enabled = audiobook.entries.isNotEmpty()) {
                Icon(Icons.Rounded.SkipNext, contentDescription = "Next word")
            }
        }
        if (audiobook.entries.isNotEmpty()) {
            OutlinedButton(onClick = onStartAudiobook, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Rounded.Refresh, contentDescription = null)
                Spacer(Modifier.padding(horizontal = 4.dp))
                Text("Restart from weakest words")
            }
        }
    }
}

@Composable
fun SpeakScreen(
    state: SpeakChatUiState,
    hasGeminiKey: Boolean,
    onSend: (String) -> Unit,
    onSpeak: (String) -> Unit,
    onOpenSettings: () -> Unit
) {
    var draft by remember { mutableStateOf("") }
    val context = LocalContext.current
    val speechLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val spoken = result.data
                ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                ?.firstOrNull().orEmpty()
            if (spoken.isNotBlank()) onSend(spoken)
        }
    }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { /* recognition itself is handled by the system activity */ }

    fun startListening() {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED
        ) {
            permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-US")
            putExtra(RecognizerIntent.EXTRA_PROMPT, "Speak in English…")
        }
        runCatching { speechLauncher.launch(intent) }
    }

    Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
        Text("Speak", style = MaterialTheme.typography.displayMedium)
        Text(
            if (hasGeminiKey) {
                "Talk with your AI teacher. It replies out loud, corrects you gently, and asks questions."
            } else {
                "Practice speaking now. Add a free Gemini key in Settings for real AI replies and corrections."
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (!hasGeminiKey) {
            Spacer(Modifier.height(8.dp))
            OutlinedButton(onClick = onOpenSettings) { Text("Add free Gemini key") }
        }
        Spacer(Modifier.height(12.dp))
        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(state.messages) { message ->
                Surface(
                    color = if (message.fromUser) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerLowest
                    },
                    shape = MaterialTheme.shapes.large,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                if (message.fromUser) "You" else "Teacher",
                                style = MaterialTheme.typography.labelMedium,
                                modifier = Modifier.weight(1f)
                            )
                            if (!message.fromUser) {
                                IconButton(onClick = { onSpeak(message.text) }) {
                                    Icon(Icons.Rounded.VolumeUp, contentDescription = "Listen again")
                                }
                            }
                        }
                        Text(message.text, style = MaterialTheme.typography.bodyLarge)
                        if (message.correction.isNotBlank()) {
                            Spacer(Modifier.height(6.dp))
                            Text(
                                "Better: ${message.correction}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }
            if (state.isThinking) {
                item {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        CircularProgressIndicator()
                        Text("Teacher is thinking…")
                    }
                }
            }
            if (state.lastTip.isNotBlank()) {
                item {
                    Text(
                        "Tip: ${state.lastTip}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = draft,
                onValueChange = { draft = it },
                placeholder = { Text("Type, or tap the microphone and speak…") },
                modifier = Modifier.weight(1f)
            )
            IconButton(onClick = { startListening() }) {
                Icon(Icons.Rounded.Mic, contentDescription = "Speak")
            }
            Button(
                onClick = {
                    onSend(draft)
                    draft = ""
                },
                enabled = draft.isNotBlank() && !state.isThinking
            ) { Text("Send") }
        }
    }
}
