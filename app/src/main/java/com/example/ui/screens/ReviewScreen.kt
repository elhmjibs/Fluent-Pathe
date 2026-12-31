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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.example.core.FsrsCardState
import com.example.core.FsrsScheduler
import com.example.core.LearningStatus
import com.example.core.ReviewRating
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.RatingAgain
import com.example.ui.theme.RatingEasy
import com.example.ui.theme.RatingGood
import com.example.ui.theme.RatingHard
import com.example.ui.theme.SerifFontFamily
import com.example.ui.theme.StatusMastered
import com.example.ui.viewmodel.ReviewExerciseType
import com.example.ui.viewmodel.ReviewSessionUiState

@Composable
fun ReviewScreen(
    dueCount: Int,
    totalVocabCount: Int,
    sessionState: ReviewSessionUiState,
    onStartSession: (practiceAll: Boolean) -> Unit,
    onSelectChoice: (Int) -> Unit,
    onUpdateGuess: (String) -> Unit,
    onReveal: () -> Unit,
    onRate: (ReviewRating) -> Unit,
    onSpeak: (String) -> Unit,
    onExitSession: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        when {
            sessionState.isFinished -> {
                val accuracy = if (sessionState.totalAnswered > 0) {
                    (sessionState.correctCount * 100) / sessionState.totalAnswered
                } else 0
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerLowest,
                    shape = MaterialTheme.shapes.large,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(28.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(Icons.Rounded.CheckCircle, null, tint = StatusMastered, modifier = Modifier.size(56.dp))
                        Text("Session Complete!", style = MaterialTheme.typography.displayMedium)
                        Text(
                            "Every answer was saved locally and scheduled with FSRS.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                        Spacer(Modifier.height(6.dp))
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text("${sessionState.totalAnswered}", style = MaterialTheme.typography.headlineMedium, fontFamily = SerifFontFamily)
                                Text("Reviewed", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text("$accuracy%", style = MaterialTheme.typography.headlineMedium, fontFamily = SerifFontFamily)
                                Text("Accuracy", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        Button(onClick = onExitSession, modifier = Modifier.fillMaxWidth()) {
                            Text("Back to Review Hub")
                        }
                    }
                }
            }

            sessionState.isActive && sessionState.cards.isNotEmpty() -> {
                val card = sessionState.cards[sessionState.currentIndex]
                val v = card.vocabDetails.vocab
                val progress = (sessionState.currentIndex + 1).toFloat() / sessionState.cards.size
                val intervalPreviews = remember(v.id, v.reps, v.stability) {
                    FsrsScheduler.previewIntervals(
                        FsrsCardState(
                            stability = v.stability,
                            difficulty = v.difficulty,
                            reps = v.reps,
                            lapses = v.lapses,
                            successfulRecalls = v.successfulRecalls,
                            failedRecalls = v.failedRecalls,
                            consecutiveSuccesses = v.consecutiveSuccesses,
                            intervalDays = v.intervalDays,
                            lastReviewAt = v.lastReviewAt,
                            nextReviewAt = v.nextReviewAt,
                            status = runCatching { LearningStatus.valueOf(v.learningStatus) }.getOrDefault(LearningStatus.NEW)
                        )
                    )
                }

                // Top progress header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "${sessionState.currentIndex + 1} / ${sessionState.cards.size} · ${card.exerciseType.title}",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary
                    )
                    IconButton(onClick = onExitSession) {
                        Icon(Icons.Rounded.Close, contentDescription = "End review session")
                    }
                }
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(999.dp))
                )

                // Prompt card
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerLowest,
                    shape = MaterialTheme.shapes.large,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(22.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = card.exerciseType.instruction,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )

                        when (card.exerciseType) {
                            ReviewExerciseType.LISTENING -> {
                                Button(
                                    onClick = { onSpeak(v.term) },
                                    shape = RoundedCornerShape(999.dp),
                                    contentPadding = PaddingValues(horizontal = 24.dp, vertical = 14.dp)
                                ) {
                                    Icon(Icons.Rounded.VolumeUp, contentDescription = "Listen to word")
                                    Spacer(Modifier.width(8.dp))
                                    Text("Play Audio")
                                }
                            }
                            ReviewExerciseType.AR_TO_EN -> {
                                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                                    Text(
                                        text = card.promptText,
                                        style = MaterialTheme.typography.displayMedium,
                                        color = MaterialTheme.colorScheme.primary,
                                        textAlign = TextAlign.Center
                                    )
                                }
                            }
                            else -> {
                                Text(
                                    text = card.promptText,
                                    fontFamily = if (card.exerciseType == ReviewExerciseType.EN_TO_MEANING) SerifFontFamily else MaterialTheme.typography.titleLarge.fontFamily,
                                    style = if (card.exerciseType == ReviewExerciseType.EN_TO_MEANING)
                                        MaterialTheme.typography.displayLarge else MaterialTheme.typography.titleLarge,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }

                        // Typed input for graded cards (Stage 3): the answer is
                        // checked, not just self-assessed.
                        if (!sessionState.isAnswerRevealed &&
                            card.exerciseType in setOf(
                                ReviewExerciseType.FILL_BLANK,
                                ReviewExerciseType.AR_TO_EN,
                                ReviewExerciseType.LISTENING,
                                ReviewExerciseType.SENTENCE_CREATION
                            )
                        ) {
                            OutlinedTextField(
                                value = sessionState.typedGuess,
                                onValueChange = onUpdateGuess,
                                label = {
                                    Text(
                                        if (card.exerciseType == ReviewExerciseType.SENTENCE_CREATION)
                                            "Write your sentence"
                                        else "Type your answer — it will be checked"
                                    )
                                },
                                singleLine = card.exerciseType != ReviewExerciseType.SENTENCE_CREATION,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }

                        // Multiple choice options
                        if (card.choices.isNotEmpty()) {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                card.choices.forEachIndexed { idx, opt ->
                                    val isSelected = sessionState.selectedChoiceIndex == idx
                                    val isCorrect = idx == card.correctChoiceIndex
                                    val bg = when {
                                        !sessionState.isAnswerRevealed -> MaterialTheme.colorScheme.surfaceContainerLow
                                        isCorrect -> StatusMastered.copy(alpha = 0.16f)
                                        isSelected && !isCorrect -> MaterialTheme.colorScheme.errorContainer
                                        else -> MaterialTheme.colorScheme.surfaceContainerLow
                                    }
                                    Surface(
                                        color = bg,
                                        shape = MaterialTheme.shapes.small,
                                        border = BorderStroke(
                                            1.dp,
                                            if (sessionState.isAnswerRevealed && isCorrect) StatusMastered
                                            else MaterialTheme.colorScheme.outlineVariant
                                        ),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(MaterialTheme.shapes.small)
                                            .clickable(enabled = !sessionState.isAnswerRevealed) {
                                                onSelectChoice(idx)
                                            }
                                    ) {
                                        Text(
                                            text = opt,
                                            style = MaterialTheme.typography.bodyLarge,
                                            fontWeight = if (isSelected || (sessionState.isAnswerRevealed && isCorrect)) FontWeight.SemiBold else FontWeight.Normal,
                                            modifier = Modifier.padding(14.dp)
                                        )
                                    }
                                }
                            }
                        }

                        // Stage 3 graded feedback
                        val lastGrade = sessionState.lastGrade
                        if (sessionState.isAnswerRevealed && lastGrade != null) {
                            val grade = lastGrade
                            Surface(
                                color = if (grade.correct) StatusMastered.copy(alpha = 0.16f)
                                else MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f),
                                shape = MaterialTheme.shapes.medium,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = grade.feedback +
                                        " Suggested: ${grade.suggestedRating.label} (you can choose another).",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(14.dp)
                                )
                            }
                        }

                        // Answer Reveal Panel
                        if (sessionState.isAnswerRevealed) {
                            Surface(
                                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.42f),
                                shape = MaterialTheme.shapes.medium,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(v.term, fontFamily = SerifFontFamily, style = MaterialTheme.typography.headlineLarge)
                                        IconButton(onClick = { onSpeak(v.term) }) {
                                            Icon(Icons.Rounded.VolumeUp, contentDescription = "Pronounce")
                                        }
                                    }
                                    if (v.ipaPronunciation.isNotBlank()) {
                                        Text(v.ipaPronunciation, fontFamily = MonoFontFamily, style = MaterialTheme.typography.labelSmall)
                                    }
                                    if (v.arabicTranslation.isNotBlank()) {
                                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                                            Text(
                                                text = v.arabicTranslation,
                                                style = MaterialTheme.typography.titleLarge,
                                                color = MaterialTheme.colorScheme.primary
                                            )
                                        }
                                    }
                                    Text(v.englishDefinition, style = MaterialTheme.typography.bodyLarge)
                                    card.vocabDetails.examples.firstOrNull()?.let { ex ->
                                        Text(
                                            "\"${ex.sentence}\"",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    if (card.vocabDetails.collocations.isNotEmpty()) {
                                        Text(
                                            "Natural partners: " +
                                                card.vocabDetails.collocations.joinToString(", ") { it.collocation },
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Action buttons: Show Answer OR FSRS 4-button rating bar
                if (!sessionState.isAnswerRevealed) {
                    Button(
                        onClick = onReveal,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                            .testTag("review_show_answer_button")
                    ) {
                        Text("Show Answer", style = MaterialTheme.typography.titleMedium)
                    }
                } else {
                    Text(
                        "How well did you recall it?",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(
                            Triple(ReviewRating.AGAIN, RatingAgain, "review_rate_again"),
                            Triple(ReviewRating.HARD, RatingHard, "review_rate_hard"),
                            Triple(ReviewRating.GOOD, RatingGood, "review_rate_good"),
                            Triple(ReviewRating.EASY, RatingEasy, "review_rate_easy")
                        ).forEach { (rating, color, tag) ->
                            Button(
                                onClick = { onRate(rating) },
                                colors = ButtonDefaults.buttonColors(containerColor = color, contentColor = Color.White),
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 12.dp),
                                shape = MaterialTheme.shapes.small,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag(tag)
                            ) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text(rating.label, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                                    Text(
                                        intervalPreviews[rating] ?: "",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Color.White.copy(alpha = 0.88f)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            else -> {
                // Review Hub
                Text("Spaced Repetition Review", style = MaterialTheme.typography.displayMedium)
                Text(
                    "Works 100% offline. Every recall adjusts stability, difficulty, and your next review date using FSRS.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerLowest,
                    shape = MaterialTheme.shapes.large,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(22.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            Icons.Rounded.Psychology,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(44.dp)
                        )
                        Text(
                            text = "$dueCount",
                            fontFamily = SerifFontFamily,
                            style = MaterialTheme.typography.displayLarge,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = if (dueCount == 1) "Word due now" else "Words due now",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Button(
                            onClick = { onStartSession(false) },
                            enabled = dueCount > 0,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("review_start_due_button")
                        ) {
                            Icon(Icons.Rounded.PlayArrow, null, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Start Due Review")
                        }
                        if (dueCount == 0 && totalVocabCount > 0) {
                            OutlinedButton(
                                onClick = { onStartSession(true) },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("Practice Saved Words ($totalVocabCount)")
                            }
                        }
                    }
                }

                // Exercise Types Overview
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Exercise Formats Included", style = MaterialTheme.typography.titleMedium)
                        ReviewExerciseType.entries.forEach { type ->
                            Text(
                                "• ${type.title}: ${type.instruction}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }
}
