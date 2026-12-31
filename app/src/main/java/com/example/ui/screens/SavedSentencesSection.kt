package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.core.learning.ExerciseGrader
import com.example.data.local.SavedSentenceWithVocab

/**
 * Stage 3 sentence mining UI: sentences saved from Reader/Video (or manually),
 * with graded practice — completion (type the missing word) and reconstruction
 * (rebuild the sentence from shuffled words). Results are recorded through
 * [onPracticeResult]; grading is deterministic and offline.
 */
@Composable
fun SavedSentencesSection(
    sentences: List<SavedSentenceWithVocab>,
    onSpeak: (String) -> Unit,
    onDelete: (Long) -> Unit,
    onAddManual: (String) -> Unit,
    onPracticeResult: (SavedSentenceWithVocab, exerciseType: String, correct: Boolean, responseMs: Long) -> Unit,
    modifier: Modifier = Modifier
) {
    var manualText by remember { mutableStateOf("") }
    var practiceTarget by remember { mutableStateOf<SavedSentenceWithVocab?>(null) }

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            "Saved sentences (${sentences.size})",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold
        )
        Text(
            "Save useful sentences from reading and videos with the bookmark button, " +
                "then practise them here.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = manualText,
                onValueChange = { manualText = it },
                label = { Text("Add a sentence yourself") },
                modifier = Modifier.weight(1f)
            )
            Button(
                onClick = {
                    if (manualText.isNotBlank()) {
                        onAddManual(manualText)
                        manualText = ""
                    }
                },
                enabled = manualText.isNotBlank()
            ) { Text("Save") }
        }

        sentences.forEach { item ->
            val sentence = item.sentence
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                shape = MaterialTheme.shapes.medium,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(sentence.text, style = MaterialTheme.typography.bodyLarge)
                    val meta = buildString {
                        append(sentence.sourceLabel)
                        if (sentence.reviewCount > 0) {
                            append(" · practised ${sentence.reviewCount}×, correct ${sentence.correctCount}×")
                        }
                        if (item.vocab.isNotEmpty()) {
                            append(" · words: ")
                            append(item.vocab.joinToString(", ") { it.term })
                        }
                    }
                    Text(
                        meta,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { practiceTarget = item }) { Text("Practise") }
                        IconButton(onClick = { onSpeak(sentence.text) }) {
                            Icon(Icons.Rounded.VolumeUp, contentDescription = "Listen to sentence")
                        }
                        IconButton(onClick = { onDelete(sentence.id) }) {
                            Icon(Icons.Rounded.Delete, contentDescription = "Delete saved sentence")
                        }
                    }
                }
            }
        }
    }

    practiceTarget?.let { target ->
        SavedSentencePracticeDialog(
            item = target,
            onDismiss = { practiceTarget = null },
            onResult = { type, correct, responseMs ->
                onPracticeResult(target, type, correct, responseMs)
            }
        )
    }
}

@Composable
private fun SavedSentencePracticeDialog(
    item: SavedSentenceWithVocab,
    onDismiss: () -> Unit,
    onResult: (exerciseType: String, correct: Boolean, responseMs: Long) -> Unit
) {
    val sentence = item.sentence
    val linkedTerm = item.vocab.firstOrNull()?.term
    // Completion needs a target word; without a linked word, reconstruction
    // (rebuild the whole sentence) is always available.
    val canComplete = linkedTerm != null && ExerciseGrader.sentenceUsesTerm(sentence.text, linkedTerm)
    var mode by remember(sentence.id) {
        mutableStateOf(if (canComplete) "SENTENCE_COMPLETION_SAVED" else "SENTENCE_RECONSTRUCTION")
    }
    var answer by remember(sentence.id, mode) { mutableStateOf("") }
    var feedback by remember(sentence.id, mode) { mutableStateOf<String?>(null) }
    var startedAt by remember(sentence.id, mode) { mutableLongStateOf(System.currentTimeMillis()) }

    val prompt = if (mode == "SENTENCE_COMPLETION_SAVED" && linkedTerm != null) {
        sentence.text.replace(
            Regex("\\b${Regex.escape(linkedTerm)}\\w*\\b", RegexOption.IGNORE_CASE),
            "________"
        )
    } else {
        // Deterministic shuffle so the prompt is stable while typing.
        sentence.text.trim().trimEnd('.', '!', '?')
            .split(Regex("\\s+"))
            .shuffled(kotlin.random.Random(sentence.id))
            .joinToString("  ·  ")
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                if (mode == "SENTENCE_COMPLETION_SAVED") "Complete the sentence"
                else "Rebuild the sentence"
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (canComplete) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = {
                            mode = "SENTENCE_COMPLETION_SAVED"; answer = ""; feedback = null
                            startedAt = System.currentTimeMillis()
                        }) { Text("Completion") }
                        TextButton(onClick = {
                            mode = "SENTENCE_RECONSTRUCTION"; answer = ""; feedback = null
                            startedAt = System.currentTimeMillis()
                        }) { Text("Rebuild") }
                    }
                }
                Text(prompt, style = MaterialTheme.typography.bodyLarge)
                OutlinedTextField(
                    value = answer,
                    onValueChange = { answer = it },
                    label = {
                        Text(
                            if (mode == "SENTENCE_COMPLETION_SAVED") "Missing word"
                            else "Type the full sentence"
                        )
                    },
                    modifier = Modifier.fillMaxWidth()
                )
                feedback?.let {
                    Text(it, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                }
            }
        },
        confirmButton = {
            if (feedback == null) {
                TextButton(
                    onClick = {
                        val responseMs = (System.currentTimeMillis() - startedAt).coerceAtLeast(300L)
                        val grade = if (mode == "SENTENCE_COMPLETION_SAVED" && linkedTerm != null) {
                            ExerciseGrader.gradeTyped(answer, listOf(linkedTerm), responseMs)
                        } else {
                            ExerciseGrader.gradeTyped(answer, listOf(sentence.text), responseMs)
                        }
                        feedback = grade.feedback +
                            if (!grade.correct) "\nSentence: ${sentence.text}" else ""
                        onResult(mode, grade.correct, responseMs)
                    },
                    enabled = answer.isNotBlank()
                ) { Text("Check") }
            } else {
                TextButton(onClick = onDismiss) { Text("Done") }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        }
    )
}
