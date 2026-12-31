package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CompareArrows
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.example.core.FsrsScheduler
import com.example.core.ReviewRating
import com.example.data.local.ReviewEventEntity
import com.example.data.local.VocabEntity
import com.example.data.local.VocabWithDetails
import com.example.data.repository.VocabDraft
import com.example.ui.components.StatusChip
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.SerifFontFamily
import com.example.ui.theme.StatusMastered
import com.example.ui.viewmodel.AiHelperState
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun VocabDetailScreen(
    details: VocabWithDetails?,
    history: List<ReviewEventEntity>,
    aiHelperState: AiHelperState,
    onSpeak: (String) -> Unit,
    onEnrichAi: (VocabWithDetails) -> Unit,
    onCompareSimilar: (String, List<String>) -> Unit,
    onExplainIdiom: (String, String) -> Unit,
    onClearAiHelper: () -> Unit,
    onUpdate: (VocabEntity, VocabDraft) -> Unit,
    onDelete: (Long) -> Unit,
    onBack: () -> Unit,
    savedSentences: List<com.example.data.local.SavedSentenceEntity> = emptyList()
) {
    var showEditDialog by remember { mutableStateOf(false) }
    var showDeleteDialog by remember { mutableStateOf(false) }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text(details?.vocab?.term ?: "Word Details", style = MaterialTheme.typography.titleMedium) },
                navigationIcon = {
                    IconButton(onClick = {
                        onClearAiHelper()
                        onBack()
                    }) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    if (details != null) {
                        IconButton(onClick = { showEditDialog = true }) {
                            Icon(Icons.Rounded.Edit, contentDescription = "Edit vocabulary")
                        }
                        IconButton(onClick = { showDeleteDialog = true }) {
                            Icon(Icons.Rounded.Delete, contentDescription = "Delete vocabulary")
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface)
            )
        }
    ) { padding ->
        if (details == null) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .padding(24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text("Vocabulary item not found.", style = MaterialTheme.typography.titleMedium)
            }
            return@Scaffold
        }

        val v = details.vocab
        val synStrings = details.synonyms.sortedBy { it.orderIndex }.map { it.synonym }
        val exStrings = details.examples.sortedBy { it.orderIndex }.map { it.sentence }
        val dateFmt = remember { SimpleDateFormat("MMM d, yyyy", Locale.US) }

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Main Word Card
            item {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerLowest,
                    shape = MaterialTheme.shapes.large,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(20.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.Top
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                StatusChip(status = v.learningStatus)
                                Spacer(Modifier.height(8.dp))
                                Text(
                                    text = v.term,
                                    fontFamily = SerifFontFamily,
                                    style = MaterialTheme.typography.displayLarge
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    if (v.ipaPronunciation.isNotBlank()) {
                                        Text(
                                            text = v.ipaPronunciation,
                                            fontFamily = MonoFontFamily,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                    Text(
                                        text = "${v.partOfSpeech} · ${v.entryType}",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            Button(
                                onClick = { onSpeak(v.term) },
                                shape = RoundedCornerShape(999.dp)
                            ) {
                                Icon(Icons.Rounded.VolumeUp, contentDescription = "Pronounce word", modifier = Modifier.size(18.dp))
                            }
                        }

                        if (v.arabicTranslation.isNotBlank()) {
                            Spacer(Modifier.height(14.dp))
                            Surface(
                                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                                shape = MaterialTheme.shapes.small,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                                    Text(
                                        text = v.arabicTranslation,
                                        style = MaterialTheme.typography.headlineMedium,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                                    )
                                }
                            }
                        }

                        Spacer(Modifier.height(14.dp))
                        Text(
                            text = v.englishDefinition.ifBlank { "No definition added yet." },
                            style = MaterialTheme.typography.bodyLarge
                        )

                        Spacer(Modifier.height(12.dp))
                        Text(
                            text = "Source: ${v.sourceLabel} · Level: ${v.difficultyLevel} · Seen ${v.encounterCount}x",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // Synonyms
            if (synStrings.isNotEmpty()) {
                item {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerLowest,
                        shape = MaterialTheme.shapes.medium,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Text("Useful Synonyms", style = MaterialTheme.typography.titleMedium)
                            Spacer(Modifier.height(8.dp))
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                synStrings.forEach { syn ->
                                    Surface(
                                        color = MaterialTheme.colorScheme.secondaryContainer,
                                        shape = RoundedCornerShape(999.dp)
                                    ) {
                                        Text(
                                            syn,
                                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                                            style = MaterialTheme.typography.labelLarge,
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Collocations (Stage 3): natural word partners
            val collocationStrings = details.collocations.sortedBy { it.orderIndex }.map { it.collocation }
            if (collocationStrings.isNotEmpty()) {
                item {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerLowest,
                        shape = MaterialTheme.shapes.medium,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Text("Natural Partners (Collocations)", style = MaterialTheme.typography.titleMedium)
                            Spacer(Modifier.height(8.dp))
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                collocationStrings.forEach { collocation ->
                                    Surface(
                                        color = MaterialTheme.colorScheme.tertiaryContainer,
                                        shape = RoundedCornerShape(999.dp)
                                    ) {
                                        Text(
                                            collocation,
                                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                                            style = MaterialTheme.typography.labelLarge,
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Examples
            if (exStrings.isNotEmpty()) {
                item {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerLowest,
                        shape = MaterialTheme.shapes.medium,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text("Natural Examples", style = MaterialTheme.typography.titleMedium)
                            exStrings.forEach { ex ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.Top,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(ex, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                                    IconButton(onClick = { onSpeak(ex) }) {
                                        Icon(Icons.Rounded.VolumeUp, contentDescription = "Listen to example", modifier = Modifier.size(18.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Saved sentences containing this word (Stage 3 sentence mining)
            if (savedSentences.isNotEmpty()) {
                item {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerLowest,
                        shape = MaterialTheme.shapes.medium,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text("Your Saved Sentences", style = MaterialTheme.typography.titleMedium)
                            savedSentences.forEach { sentence ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.Top,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Text(sentence.text, style = MaterialTheme.typography.bodyLarge)
                                        Text(
                                            sentence.sourceLabel,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    IconButton(onClick = { onSpeak(sentence.text) }) {
                                        Icon(Icons.Rounded.VolumeUp, contentDescription = "Listen to saved sentence", modifier = Modifier.size(18.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // AI Assistant Actions
            item {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    shape = MaterialTheme.shapes.medium,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Optional AI Assistance", style = MaterialTheme.typography.titleMedium)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { onEnrichAi(details) }) {
                                Icon(Icons.Rounded.AutoAwesome, null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Enrich & Cache")
                            }
                            OutlinedButton(onClick = { onCompareSimilar(v.term, synStrings) }) {
                                Icon(Icons.Rounded.CompareArrows, null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Compare Similar")
                            }
                            OutlinedButton(onClick = { onExplainIdiom(v.term, v.contextSentence) }) {
                                Icon(Icons.Rounded.Psychology, null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Usage Guide")
                            }
                        }

                        when (aiHelperState) {
                            is AiHelperState.Loading -> {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                    Text("Asking Gemini...", style = MaterialTheme.typography.bodySmall)
                                }
                            }
                            is AiHelperState.Error -> {
                                Text(aiHelperState.message, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                            }
                            is AiHelperState.TextSuccess -> {
                                Surface(
                                    color = MaterialTheme.colorScheme.surfaceContainerLowest,
                                    shape = MaterialTheme.shapes.small,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(modifier = Modifier.padding(12.dp)) {
                                        Text(aiHelperState.title, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                                        Spacer(Modifier.height(4.dp))
                                        Text(aiHelperState.body, style = MaterialTheme.typography.bodyMedium)
                                    }
                                }
                            }
                            else -> Unit
                        }
                    }
                }
            }

            // FSRS Memory State
            item {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerLowest,
                    shape = MaterialTheme.shapes.medium,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Spaced Repetition State (FSRS)", style = MaterialTheme.typography.titleMedium)
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Mastery score", color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text("${v.masteryScore}%", fontWeight = FontWeight.SemiBold)
                        }
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Stability", color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text("%.1f days".format(v.stability), fontFamily = MonoFontFamily)
                        }
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Difficulty", color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text("%.1f / 10".format(v.difficulty), fontFamily = MonoFontFamily)
                        }
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Recalls / Lapses", color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text("${v.successfulRecalls} / ${v.lapses}", fontFamily = MonoFontFamily)
                        }
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Next review", color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(
                                if (v.nextReviewAt <= System.currentTimeMillis()) "Due now"
                                else dateFmt.format(Date(v.nextReviewAt)),
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }

            // Review History
            item {
                Text("Review History (${history.size})", style = MaterialTheme.typography.titleLarge)
            }
            if (history.isEmpty()) {
                item {
                    Text(
                        "No review attempts recorded yet. Start a review session to track long-term retention.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                items(history.take(12)) { evt ->
                    val ratingLabel = ReviewRating.entries.firstOrNull { it.value == evt.rating }?.label ?: "Good"
                    val timeStr = SimpleDateFormat("MMM d · h:mm a", Locale.US).format(Date(evt.reviewedAt))
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text("$ratingLabel · ${evt.exerciseType.replace('_', ' ')}", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                                Text(timeStr, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Text(
                                text = "→ ${FsrsScheduler.formatInterval(evt.intervalAfterDays, evt.rating == 1)}",
                                fontFamily = MonoFontFamily,
                                color = if (evt.wasCorrect) StatusMastered else MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.labelMedium
                            )
                        }
                    }
                }
            }
        }
    }

    if (showEditDialog && details != null) {
        val v = details.vocab
        var term by remember(v.id) { mutableStateOf(v.term) }
        var arabic by remember(v.id) { mutableStateOf(v.arabicTranslation) }
        var definition by remember(v.id) { mutableStateOf(v.englishDefinition) }
        var ipa by remember(v.id) { mutableStateOf(v.ipaPronunciation) }
        var pos by remember(v.id) { mutableStateOf(v.partOfSpeech) }
        var synText by remember(v.id) { mutableStateOf(details.synonyms.joinToString(", ") { it.synonym }) }
        var exText by remember(v.id) { mutableStateOf(details.examples.joinToString("\n") { it.sentence }) }

        AlertDialog(
            onDismissRequest = { showEditDialog = false },
            title = { Text("Edit Vocabulary") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(term, { term = it }, label = { Text("Word") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(arabic, { arabic = it }, label = { Text("Arabic word") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(definition, { definition = it }, label = { Text("English definition") }, minLines = 2, modifier = Modifier.fillMaxWidth())
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedTextField(pos, { pos = it }, label = { Text("POS") }, singleLine = true, modifier = Modifier.weight(1f))
                        OutlinedTextField(ipa, { ipa = it }, label = { Text("IPA") }, singleLine = true, modifier = Modifier.weight(1f))
                    }
                    OutlinedTextField(synText, { synText = it }, label = { Text("Synonyms") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(exText, { exText = it }, label = { Text("Examples (1 per line)") }, minLines = 2, modifier = Modifier.fillMaxWidth())
                }
            },
            confirmButton = {
                Button(onClick = {
                    onUpdate(
                        v,
                        VocabDraft(
                            id = v.id,
                            term = term,
                            arabicTranslation = arabic,
                            englishDefinition = definition,
                            partOfSpeech = pos,
                            ipaPronunciation = ipa,
                            difficultyLevel = v.difficultyLevel,
                            entryType = v.entryType,
                            synonyms = synText.split(",").map { it.trim() }.filter { it.isNotEmpty() },
                            examples = exText.lines().map { it.trim() }.filter { it.isNotEmpty() }
                        )
                    )
                    showEditDialog = false
                }) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { showEditDialog = false }) { Text("Cancel") }
            }
        )
    }

    if (showDeleteDialog && details != null) {
        AlertDialog(
            onDismissRequest = { showDeleteDialog = false },
            title = { Text("Delete \"${details.vocab.term}\"?") },
            text = { Text("This will remove the word and its review history permanently.") },
            confirmButton = {
                Button(onClick = {
                    onDelete(details.vocab.id)
                    showDeleteDialog = false
                    onBack()
                }) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteDialog = false }) { Text("Cancel") }
            }
        )
    }
}
