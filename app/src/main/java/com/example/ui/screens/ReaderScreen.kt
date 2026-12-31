package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.AiExtractedWord
import com.example.core.SubtitleParser
import com.example.core.TtsState
import com.example.core.UserSettings
import com.example.data.local.LearningMaterialEntity
import com.example.data.local.ReadingProgressEntity
import com.example.ui.components.ClickableSentenceText
import com.example.ui.viewmodel.AiHelperState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReaderScreen(
    material: LearningMaterialEntity?,
    savedWords: Set<String>,
    settings: UserSettings,
    ttsState: TtsState,
    aiHelperState: AiHelperState,
    onLoadProgress: suspend () -> ReadingProgressEntity?,
    onSaveProgress: (sentenceIndex: Int, total: Int) -> Unit,
    onWordClick: (word: String, sentence: String) -> Unit,
    onStartPlayback: (sentences: List<String>, startIndex: Int, onStep: (Int) -> Unit) -> Unit,
    onStopPlayback: () -> Unit,
    onUpdateFontSize: (Float) -> Unit,
    onUpdateSpeechRate: (Float) -> Unit,
    onExtractVocabAi: (String) -> Unit,
    onSaveExtractedWord: (AiExtractedWord) -> Unit,
    onClearAiHelper: () -> Unit,
    onBack: () -> Unit,
    onSaveSentence: (sentence: String) -> Unit = {}
) {
    val sentences = remember(material?.extractedText) {
        SubtitleParser.splitIntoSentences(material?.extractedText.orEmpty())
    }
    var activeIndex by remember(material?.id) { mutableIntStateOf(0) }
    var showTypographySheet by remember { mutableStateOf(false) }
    var showAiExtractSheet by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()

    LaunchedEffect(material?.id) {
        val saved = onLoadProgress()
        if (saved != null && saved.lastSentenceIndex in sentences.indices) {
            activeIndex = saved.lastSentenceIndex
            listState.scrollToItem(saved.lastSentenceIndex)
        }
    }

    LaunchedEffect(ttsState.currentSentenceIndex) {
        if (ttsState.currentSentenceIndex in sentences.indices && ttsState.isSpeaking) {
            activeIndex = ttsState.currentSentenceIndex
            onSaveProgress(activeIndex, sentences.size)
        }
    }

    DisposableEffect(Unit) {
        onDispose { onStopPlayback() }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            material?.title ?: "Reader",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            if (sentences.isEmpty()) "No text" else "Sentence ${activeIndex + 1} of ${sentences.size}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = {
                        showAiExtractSheet = true
                        material?.extractedText?.takeIf { it.isNotBlank() }?.let(onExtractVocabAi)
                    }) {
                        Icon(Icons.Rounded.AutoAwesome, contentDescription = "Extract vocabulary with AI")
                    }
                    IconButton(onClick = { showTypographySheet = true }) {
                        Icon(Icons.Rounded.TextFields, contentDescription = "Text and voice settings")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface)
            )
        },
        bottomBar = {
            if (sentences.isNotEmpty()) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    tonalElevation = 3.dp,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = ttsState.statusMessage,
                                style = MaterialTheme.typography.labelMedium,
                                color = if (ttsState.isOfflineVoiceAvailable)
                                    MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = "%.2fx".format(settings.ttsSpeechRate),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(
                                onClick = {
                                    val prev = (activeIndex - 1).coerceAtLeast(0)
                                    activeIndex = prev
                                    onSaveProgress(prev, sentences.size)
                                    if (ttsState.isSpeaking) {
                                        onStartPlayback(sentences, prev) { done ->
                                            activeIndex = (done + 1).coerceAtMost(sentences.lastIndex)
                                        }
                                    }
                                }
                            ) {
                                Icon(Icons.Rounded.SkipPrevious, contentDescription = "Previous sentence")
                            }
                            Button(
                                onClick = {
                                    if (ttsState.isSpeaking) {
                                        onStopPlayback()
                                    } else {
                                        onStartPlayback(sentences, activeIndex) { done ->
                                            val next = (done + 1).coerceAtMost(sentences.lastIndex)
                                            activeIndex = next
                                            onSaveProgress(next, sentences.size)
                                        }
                                    }
                                },
                                shape = RoundedCornerShape(999.dp)
                            ) {
                                Icon(
                                    if (ttsState.isSpeaking) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                    contentDescription = if (ttsState.isSpeaking) "Pause" else "Play"
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(if (ttsState.isSpeaking) "Pause" else "Listen")
                            }
                            IconButton(
                                onClick = {
                                    val next = (activeIndex + 1).coerceAtMost(sentences.lastIndex)
                                    activeIndex = next
                                    onSaveProgress(next, sentences.size)
                                    if (ttsState.isSpeaking) {
                                        onStartPlayback(sentences, next) { done ->
                                            activeIndex = (done + 1).coerceAtMost(sentences.lastIndex)
                                        }
                                    }
                                }
                            ) {
                                Icon(Icons.Rounded.SkipNext, contentDescription = "Next sentence")
                            }
                        }
                    }
                }
            }
        }
    ) { padding ->
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .padding(padding),
            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Text(
                    text = "Tap any word to see its English definition, Arabic translation, and save it. Tap a sentence margin to jump TTS.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (sentences.isEmpty()) {
                item {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = material?.statusNote?.ifBlank { "No readable text found in this document." }
                                ?: "Loading document...",
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.padding(20.dp)
                        )
                    }
                }
            } else {
                itemsIndexed(sentences) { idx, sentence ->
                    val isActive = idx == activeIndex
                    Surface(
                        color = if (isActive) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.28f)
                        else MaterialTheme.colorScheme.surfaceContainerLowest,
                        shape = MaterialTheme.shapes.medium,
                        border = BorderStroke(
                            width = if (isActive) 1.5.dp else 1.dp,
                            color = if (isActive) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.outlineVariant
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(MaterialTheme.shapes.medium)
                            .clickable {
                                activeIndex = idx
                                onSaveProgress(idx, sentences.size)
                            }
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Sentence ${idx + 1}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                IconButton(onClick = { onSaveSentence(sentence) }) {
                                    Icon(
                                        Icons.Rounded.BookmarkAdd,
                                        contentDescription = "Save this sentence for practice"
                                    )
                                }
                                if (isActive && ttsState.isSpeaking) {
                                    Text(
                                        text = "Speaking",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.primary,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                            Spacer(Modifier.height(6.dp))
                            ClickableSentenceText(
                                sentence = sentence,
                                fontSizeSp = settings.readingFontSizeSp,
                                savedWords = savedWords,
                                highlightActive = isActive,
                                onWordClick = { raw ->
                                    onStopPlayback()
                                    activeIndex = idx
                                    onSaveProgress(idx, sentences.size)
                                    onWordClick(raw, sentence)
                                }
                            )
                        }
                    }
                }
            }
        }
    }

    if (showTypographySheet) {
        ModalBottomSheet(onDismissRequest = { showTypographySheet = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("Reading & Voice Controls", style = MaterialTheme.typography.headlineLarge)
                Text("Font size: ${settings.readingFontSizeSp.toInt()} sp", style = MaterialTheme.typography.titleSmall)
                Slider(
                    value = settings.readingFontSizeSp,
                    onValueChange = onUpdateFontSize,
                    valueRange = 14f..28f
                )
                Text("Speech speed: %.2fx".format(settings.ttsSpeechRate), style = MaterialTheme.typography.titleSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(0.75f, 0.9f, 1.0f, 1.25f, 1.5f).forEach { speed ->
                        FilterChip(
                            selected = kotlin.math.abs(settings.ttsSpeechRate - speed) < 0.05f,
                            onClick = { onUpdateSpeechRate(speed) },
                            label = { Text("${speed}x") }
                        )
                    }
                }
                Text(
                    "Active voice: ${ttsState.activeVoiceName}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }

    if (showAiExtractSheet) {
        ModalBottomSheet(onDismissRequest = {
            showAiExtractSheet = false
            onClearAiHelper()
        }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("AI Vocabulary Discovery", style = MaterialTheme.typography.headlineLarge)
                when (aiHelperState) {
                    is AiHelperState.Loading -> {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.padding(vertical = 16.dp)
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(22.dp))
                            Text("Finding useful words, idioms & phrasal verbs...")
                        }
                    }
                    is AiHelperState.Error -> {
                        Text(aiHelperState.message, color = MaterialTheme.colorScheme.error)
                        OutlinedButton(onClick = {
                            material?.extractedText?.let(onExtractVocabAi)
                        }) { Text("Retry") }
                    }
                    is AiHelperState.ExtractedSuccess -> {
                        aiHelperState.words.forEach { w ->
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                shape = MaterialTheme.shapes.small,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text("${w.term} · ${w.arabicTranslation}", fontWeight = FontWeight.SemiBold)
                                        Text(
                                            "${w.partOfSpeech} — ${w.shortDefinition}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    IconButton(onClick = { onSaveExtractedWord(w) }) {
                                        Icon(Icons.Rounded.BookmarkAdd, contentDescription = "Save ${w.term}")
                                    }
                                }
                            }
                        }
                    }
                    else -> Text("Requires online connection for new AI extraction. Saved items remain cached offline.")
                }
            }
        }
    }
}
