package com.example.ui.screens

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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.example.data.local.CollectionEntity
import com.example.data.local.VocabEntity
import com.example.data.local.VocabWithDetails
import com.example.data.repository.SaveVocabResult
import com.example.data.repository.VocabDraft
import com.example.ui.components.EmptyStateCard
import com.example.ui.components.StatusChip
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.SerifFontFamily

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VocabularyScreen(
    vocabulary: List<VocabWithDetails>,
    collections: List<CollectionEntity>,
    onOpenDetail: (Long) -> Unit,
    onSpeak: (String) -> Unit,
    onAddManualVocab: (VocabDraft, (SaveVocabResult) -> Unit) -> Unit,
    onUpdateDuplicate: (VocabEntity, VocabDraft) -> Unit,
    modifier: Modifier = Modifier,
    header: (@Composable () -> Unit)? = null,
    savedSentences: List<com.example.data.local.SavedSentenceWithVocab> = emptyList(),
    onDeleteSavedSentence: (Long) -> Unit = {},
    onAddManualSentence: (String) -> Unit = {},
    onSavedSentencePractice: (com.example.data.local.SavedSentenceWithVocab, String, Boolean, Long) -> Unit = { _, _, _, _ -> }
) {
    var query by remember { mutableStateOf("") }
    var statusFilter by remember { mutableStateOf("ALL") }
    var sortMode by remember { mutableStateOf("Newest") }
    var typeFilter by remember { mutableStateOf("ALL") }
    var showAddSheet by remember { mutableStateOf(false) }
    var duplicatePair by remember { mutableStateOf<Pair<VocabEntity, VocabDraft>?>(null) }

    val filtered = remember(vocabulary, query, statusFilter, sortMode, typeFilter) {
        val base = vocabulary.filter { item ->
            val v = item.vocab
            val matchesQ = query.isBlank() ||
                v.term.contains(query, ignoreCase = true) ||
                v.englishDefinition.contains(query, ignoreCase = true) ||
                v.arabicTranslation.contains(query, ignoreCase = true) ||
                v.sourceLabel.contains(query, ignoreCase = true)
            val matchesStatus = statusFilter == "ALL" || v.learningStatus.equals(statusFilter, ignoreCase = true)
            val matchesType = typeFilter == "ALL" || v.entryType.equals(typeFilter, ignoreCase = true)
            matchesQ && matchesStatus && matchesType
        }
        when (sortMode) {
            "A-Z" -> base.sortedBy { it.vocab.normalizedTerm }
            "Due First" -> base.sortedBy { it.vocab.nextReviewAt }
            "Mastery" -> base.sortedByDescending { it.vocab.masteryScore }
            else -> base.sortedByDescending { it.vocab.dateAdded }
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        floatingActionButton = {
            FloatingActionButton(
                onClick = { showAddSheet = true },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.testTag("vocab_add_fab")
            ) {
                Icon(Icons.Rounded.Add, contentDescription = "Add vocabulary word")
            }
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 88.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (header != null) {
                item { header() }
            }
            item {
                Column {
                    Text("Vocabulary", style = MaterialTheme.typography.displayMedium)
                    Text(
                        "${vocabulary.size} saved words, phrasal verbs & idioms",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            item {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("Search word, meaning, Arabic, or source...") },
                    leadingIcon = { Icon(Icons.Rounded.Search, null) },
                    trailingIcon = {
                        if (query.isNotEmpty()) {
                            IconButton(onClick = { query = "" }) {
                                Icon(Icons.Rounded.Close, contentDescription = "Clear search")
                            }
                        }
                    },
                    singleLine = true,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("vocab_search_input")
                )
            }

            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(listOf("ALL", "NEW", "LEARNING", "REVIEW", "MASTERED")) { s ->
                        FilterChip(
                            selected = statusFilter == s,
                            onClick = { statusFilter = s },
                            label = { Text(if (s == "ALL") "All Status" else s.lowercase().replaceFirstChar { it.uppercase() }) }
                        )
                    }
                }
            }

            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(listOf("Newest", "Due First", "A-Z", "Mastery")) { mode ->
                        FilterChip(
                            selected = sortMode == mode,
                            onClick = { sortMode = mode },
                            label = { Text("Sort: $mode") }
                        )
                    }
                    items(listOf("Phrasal Verb", "Idiom")) { type ->
                        FilterChip(
                            selected = typeFilter == type,
                            onClick = { typeFilter = if (typeFilter == type) "ALL" else type },
                            label = { Text(type) }
                        )
                    }
                }
            }

            item {
                SavedSentencesSection(
                    sentences = savedSentences,
                    onSpeak = onSpeak,
                    onDelete = onDeleteSavedSentence,
                    onAddManual = onAddManualSentence,
                    onPracticeResult = onSavedSentencePractice
                )
            }

            if (filtered.isEmpty()) {
                item {
                    EmptyStateCard(
                        icon = Icons.Rounded.Translate,
                        title = "No vocabulary words found",
                        message = "Tap any word while reading or watching videos, or add a new word, idiom, or phrasal verb manually.",
                        actionLabel = "Add Word",
                        onAction = { showAddSheet = true }
                    )
                }
            } else {
                items(filtered, key = { it.vocab.id }) { details ->
                    VocabCard(
                        details = details,
                        onClick = { onOpenDetail(details.vocab.id) },
                        onSpeak = { onSpeak(details.vocab.term) }
                    )
                }
            }
        }
    }

    if (showAddSheet) {
        AddVocabSheet(
            collections = collections,
            onDismiss = { showAddSheet = false },
            onSave = { draft ->
                onAddManualVocab(draft) { result ->
                    when (result) {
                        is SaveVocabResult.Created -> showAddSheet = false
                        is SaveVocabResult.DuplicateFound -> {
                            duplicatePair = result.existing to draft
                        }
                    }
                }
            }
        )
    }

    duplicatePair?.let { (existing, draft) ->
        AlertDialog(
            onDismissRequest = { duplicatePair = null },
            title = { Text("\"${existing.term}\" Already Exists") },
            text = {
                Text("This word is already saved with ${existing.reps} review(s). Would you like to update its details while preserving your review history?")
            },
            confirmButton = {
                Button(onClick = {
                    onUpdateDuplicate(existing, draft)
                    duplicatePair = null
                    showAddSheet = false
                }) { Text("Update & Preserve History") }
            },
            dismissButton = {
                TextButton(onClick = { duplicatePair = null }) { Text("Keep Existing") }
            }
        )
    }
}

@Composable
private fun VocabCard(
    details: VocabWithDetails,
    onClick: () -> Unit,
    onSpeak: () -> Unit
) {
    val v = details.vocab
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .clickable(onClick = onClick)
            .testTag("vocab_item_${v.id}"),
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = v.term,
                            fontFamily = SerifFontFamily,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        StatusChip(status = v.learningStatus)
                    }
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (v.ipaPronunciation.isNotBlank()) {
                            Text(
                                v.ipaPronunciation,
                                fontFamily = MonoFontFamily,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        Text(
                            "${v.partOfSpeech} · ${v.difficultyLevel}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                IconButton(onClick = onSpeak) {
                    Icon(
                        Icons.Rounded.VolumeUp,
                        contentDescription = "Pronounce ${v.term}",
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
            }
            if (v.arabicTranslation.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    Text(
                        text = v.arabicTranslation,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
            if (v.englishDefinition.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = v.englishDefinition,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.height(8.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                LinearProgressIndicator(
                    progress = { (v.masteryScore / 100f).coerceIn(0f, 1f) },
                    modifier = Modifier
                        .weight(1f)
                        .height(5.dp)
                )
                Text(
                    text = "${v.masteryScore}% mastery",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AddVocabSheet(
    collections: List<CollectionEntity>,
    onDismiss: () -> Unit,
    onSave: (VocabDraft) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var term by remember { mutableStateOf("") }
    var arabic by remember { mutableStateOf("") }
    var definition by remember { mutableStateOf("") }
    var pos by remember { mutableStateOf("noun") }
    var ipa by remember { mutableStateOf("") }
    var entryType by remember { mutableStateOf("Single Word") }
    var difficulty by remember { mutableStateOf("Intermediate") }
    var synonyms by remember { mutableStateOf("") }
    var examples by remember { mutableStateOf("") }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text("Add Vocabulary", style = MaterialTheme.typography.headlineLarge)
            OutlinedTextField(
                value = term,
                onValueChange = { term = it },
                label = { Text("Word, phrasal verb, or idiom *") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("add_vocab_term_input")
            )
            OutlinedTextField(
                value = definition,
                onValueChange = { definition = it },
                label = { Text("English definition *") },
                minLines = 2,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("add_vocab_definition_input")
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedTextField(
                    value = arabic,
                    onValueChange = { arabic = it },
                    label = { Text("Arabic word") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = pos,
                    onValueChange = { pos = it },
                    label = { Text("Part of speech") },
                    singleLine = true,
                    modifier = Modifier.weight(0.75f)
                )
            }
            OutlinedTextField(
                value = ipa,
                onValueChange = { ipa = it },
                label = { Text("IPA pronunciation") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(listOf("Single Word", "Phrasal Verb", "Idiom", "Expression", "Multiword")) { t ->
                    FilterChip(selected = entryType == t, onClick = { entryType = t }, label = { Text(t) })
                }
            }
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(listOf("Beginner", "Intermediate", "Upper-Intermediate", "Advanced")) { d ->
                    FilterChip(selected = difficulty == d, onClick = { difficulty = d }, label = { Text(d) })
                }
            }
            OutlinedTextField(
                value = synonyms,
                onValueChange = { synonyms = it },
                label = { Text("Synonyms (comma-separated, up to 3)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = examples,
                onValueChange = { examples = it },
                label = { Text("Example sentences (one per line, up to 3)") },
                minLines = 2,
                maxLines = 4,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(6.dp))
            Button(
                onClick = {
                    if (term.isNotBlank()) {
                        onSave(
                            VocabDraft(
                                term = term,
                                arabicTranslation = arabic,
                                englishDefinition = definition,
                                partOfSpeech = pos,
                                ipaPronunciation = ipa,
                                difficultyLevel = difficulty,
                                entryType = entryType,
                                collectionId = collections.firstOrNull()?.id,
                                synonyms = synonyms.split(",").map { it.trim() }.filter { it.isNotEmpty() },
                                examples = examples.lines().map { it.trim() }.filter { it.isNotEmpty() }
                            )
                        )
                    }
                },
                enabled = term.isNotBlank(),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("add_vocab_save_button")
            ) {
                Text("Save Word")
            }
        }
    }
}
