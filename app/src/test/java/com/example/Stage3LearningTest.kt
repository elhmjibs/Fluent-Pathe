package com.example

import com.example.core.FsrsCardState
import com.example.core.FsrsScheduler
import com.example.core.LearningStatus
import com.example.core.ReviewRating
import com.example.core.companion.CompanionMemoryLogic
import com.example.core.learning.ExerciseGrader
import com.example.core.learning.ExerciseSelector
import com.example.core.learning.ExerciseTypeStats
import com.example.core.learning.LearningCounterLogic
import com.example.core.learning.RetentionState
import com.example.core.learning.RetentionStates
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Stage 3 pure-Kotlin tests: grading, retention states, selection, FSRS fixes, memory seeding. */
class Stage3LearningTest {

    private val dayMs = 24L * 60L * 60L * 1000L
    private val now = 1_700_000_000_000L

    // --- Grading ---

    @Test
    fun gradeTyped_exactAndNormalizedAnswersAreCorrect() {
        assertTrue(ExerciseGrader.gradeTyped("resilience", listOf("resilience")).correct)
        assertTrue(ExerciseGrader.gradeTyped("  Resilience. ", listOf("resilience")).correct)
        assertTrue(ExerciseGrader.gradeTyped("break down", listOf("break down", "collapse")).correct)
        assertTrue(ExerciseGrader.gradeTyped("collapse", listOf("break down", "collapse")).correct)
    }

    @Test
    fun gradeTyped_wrongAndBlankAreIncorrect() {
        val wrong = ExerciseGrader.gradeTyped("banana", listOf("resilience"))
        assertFalse(wrong.correct)
        assertEquals(ReviewRating.AGAIN, wrong.suggestedRating)
        assertFalse(ExerciseGrader.gradeTyped("   ", listOf("resilience")).correct)
    }

    @Test
    fun gradeTyped_oneLetterSlipIsNearMissNotCorrect() {
        val near = ExerciseGrader.gradeTyped("resiliance", listOf("resilience"))
        assertFalse(near.correct)
        assertTrue(near.nearMiss)
        assertEquals(ReviewRating.HARD, near.suggestedRating)
    }

    @Test
    fun gradeChoice_usesActualSelection() {
        assertTrue(ExerciseGrader.gradeChoice(2, 2).correct)
        assertFalse(ExerciseGrader.gradeChoice(1, 2).correct)
        assertFalse(ExerciseGrader.gradeChoice(-1, 2).correct)
    }

    @Test
    fun gradeSentenceCreation_requiresTermAndFullSentence() {
        assertTrue(
            ExerciseGrader.gradeSentenceCreation(
                "I make progress every day when I practice English.",
                "make progress"
            ).correct
        )
        // Inflected form counts.
        assertTrue(
            ExerciseGrader.gradeSentenceCreation(
                "She breaks down the problem into small steps.",
                "break down"
            ).correct
        )
        assertFalse(ExerciseGrader.gradeSentenceCreation("make progress", "make progress").correct)
        assertFalse(
            ExerciseGrader.gradeSentenceCreation(
                "I practice English every single day.",
                "make progress"
            ).correct
        )
    }

    @Test
    fun ratingForCorrect_reflectsSpeed() {
        assertEquals(ReviewRating.EASY, ExerciseGrader.ratingForCorrect(3_000L))
        assertEquals(ReviewRating.GOOD, ExerciseGrader.ratingForCorrect(12_000L))
        assertEquals(ReviewRating.HARD, ExerciseGrader.ratingForCorrect(40_000L))
    }

    // --- Adaptive exercise selection ---

    @Test
    fun selector_prefersUntriedThenWeakestTypes() {
        val types = listOf("A", "B", "C")
        // Nothing tried: rotates by card index for variety.
        assertEquals("A", ExerciseSelector.chooseType(types, emptyMap(), 0))
        assertEquals("B", ExerciseSelector.chooseType(types, emptyMap(), 1))
        // A and B well known, C untried -> C.
        val stats = mapOf(
            "A" to ExerciseTypeStats(attempts = 10, correct = 9),
            "B" to ExerciseTypeStats(attempts = 10, correct = 8)
        )
        assertEquals("C", ExerciseSelector.chooseType(types, stats, 0))
        // All tried: weakest accuracy first.
        val allTried = stats + ("C" to ExerciseTypeStats(attempts = 10, correct = 3))
        assertEquals("C", ExerciseSelector.chooseType(types, allTried, 0))
    }

    @Test
    fun statsFromEvents_countsAttemptsAndCorrect() {
        val stats = ExerciseSelector.statsFromEvents(
            listOf(
                Triple("FILL_BLANK", true, now),
                Triple("FILL_BLANK", false, now),
                Triple("AR_TO_EN", true, now)
            )
        )
        assertEquals(2, stats["FILL_BLANK"]?.attempts)
        assertEquals(1, stats["FILL_BLANK"]?.correct)
        assertEquals(1.0, stats["AR_TO_EN"]?.accuracy ?: 0.0, 0.001)
    }

    // --- Retention states ---

    @Test
    fun retention_newAndNeverEncountered() {
        assertEquals(
            RetentionState.NEVER_ENCOUNTERED,
            RetentionStates.derive(FsrsCardState(), encounterCount = 0, nowMs = now)
        )
        assertEquals(
            RetentionState.NEW,
            RetentionStates.derive(FsrsCardState(), encounterCount = 2, nowMs = now)
        )
    }

    @Test
    fun retention_masteredRecentlyStaysMastered() {
        val state = FsrsCardState(
            stability = 30.0, reps = 8, successfulRecalls = 7, failedRecalls = 1,
            consecutiveSuccesses = 5, intervalDays = 30.0,
            lastReviewAt = now - 2 * dayMs, nextReviewAt = now + 28 * dayMs,
            status = LearningStatus.MASTERED
        )
        assertEquals(RetentionState.MASTERED, RetentionStates.derive(state, 3, now))
        assertFalse(RetentionStates.needsForgottenReview(state, 3, now))
    }

    @Test
    fun retention_previouslyMasteredButForgottenIsDetected() {
        val state = FsrsCardState(
            stability = 21.0, reps = 8, successfulRecalls = 7, failedRecalls = 1,
            consecutiveSuccesses = 5, intervalDays = 21.0,
            lastReviewAt = now - 120 * dayMs, nextReviewAt = now - 99 * dayMs,
            status = LearningStatus.MASTERED
        )
        assertEquals(
            RetentionState.PREVIOUSLY_MASTERED_FORGOTTEN,
            RetentionStates.derive(state, 3, now)
        )
        assertTrue(RetentionStates.needsForgottenReview(state, 3, now))
    }

    @Test
    fun retention_strongButFadingIsForgottenRisk() {
        val state = FsrsCardState(
            stability = 8.0, reps = 5, successfulRecalls = 4, failedRecalls = 1,
            consecutiveSuccesses = 3, intervalDays = 8.0,
            lastReviewAt = now - 30 * dayMs, nextReviewAt = now - 22 * dayMs,
            status = LearningStatus.REVIEW
        )
        assertEquals(RetentionState.FORGOTTEN_RISK, RetentionStates.derive(state, 2, now))
    }

    @Test
    fun counters_separateExposurePracticeRecallUsage() {
        val counters = LearningCounterLogic.fromEvents(
            encounterCount = 5,
            events = listOf(
                "EN_TO_MEANING" to true,
                "FILL_BLANK" to true,
                "FILL_BLANK" to false,
                "SENTENCE_CREATION" to true
            )
        )
        assertEquals(5, counters.exposures)
        assertEquals(4, counters.practiceAttempts)
        assertEquals(1, counters.successfulRecalls)
        assertEquals(1, counters.failedRecalls)
        assertEquals(1, counters.usages)
    }

    // --- FSRS Stage 3 fixes ---

    @Test
    fun fsrs_sameDayRapidReviewsDoNotInflateStability() {
        var state = FsrsScheduler.schedule(FsrsCardState(), ReviewRating.GOOD, now).updatedState
        val afterFirst = state.stability
        // Five more GOOD reviews within the same hour.
        repeat(5) { i ->
            state = FsrsScheduler.schedule(state, ReviewRating.GOOD, now + (i + 1) * 10 * 60_000L).updatedState
        }
        // Same-day cap: at most 1.25x per review, and in practice far less than
        // the old guaranteed 1.2x floor compounding with formula growth.
        assertTrue(state.stability <= afterFirst * 3.1)
        assertTrue(state.stability > afterFirst)
    }

    @Test
    fun fsrs_desiredRetentionDrivesInterval() {
        val base = FsrsCardState(
            stability = 10.0, difficulty = 5.0, reps = 3, successfulRecalls = 3,
            lastReviewAt = now - 10 * dayMs, nextReviewAt = now,
            status = LearningStatus.REVIEW
        )
        val highRetention = FsrsScheduler.schedule(base, ReviewRating.GOOD, now, desiredRetention = 0.95)
        val lowRetention = FsrsScheduler.schedule(base, ReviewRating.GOOD, now, desiredRetention = 0.8)
        assertTrue(highRetention.scheduledIntervalDays < lowRetention.scheduledIntervalDays)
        // Hard is shorter than Good at the same retention target.
        val hard = FsrsScheduler.schedule(base, ReviewRating.HARD, now, desiredRetention = 0.9)
        val good = FsrsScheduler.schedule(base, ReviewRating.GOOD, now, desiredRetention = 0.9)
        assertTrue(hard.scheduledIntervalDays < good.scheduledIntervalDays)
    }

    @Test
    fun fsrs_repeatedGoodOverTimeStillReachesMastered() {
        var state = FsrsCardState()
        var clock = now
        repeat(5) {
            state = FsrsScheduler.schedule(state, ReviewRating.GOOD, clock).updatedState
            clock = state.nextReviewAt + dayMs
        }
        assertEquals(LearningStatus.MASTERED, state.status)
        assertTrue(state.stability >= 14.0)
    }

    // --- Companion memory seeding (no fabrication) ---

    @Test
    fun companionSeed_onlyFromRealSettings() {
        val memories = CompanionMemoryLogic.seedMemoriesFromSettings(
            englishLevel = "Intermediate",
            articleTopics = "Technology, Movies",
            dailyReviewGoal = 15,
            nowMs = now
        )
        assertEquals(4, memories.size)
        assertTrue(memories.all { it.sourceRef == "settings" && !it.userConfirmed })
        assertTrue(memories.any { it.content.contains("Technology") })

        val empty = CompanionMemoryLogic.seedMemoriesFromSettings("", "", 0, now)
        assertTrue(empty.isEmpty())
    }

    @Test
    fun companionWeaknessMemory_requiresEvidence() {
        assertNull(CompanionMemoryLogic.weaknessMemory(emptyList(), now))
        val memory = CompanionMemoryLogic.weaknessMemory(listOf("eventually", "reluctant"), now)
        assertNotNull(memory)
        assertEquals("review_events", memory!!.sourceRef)
        assertFalse(memory.userConfirmed)
    }

    @Test
    fun companionUserMemoryAndCorrectionAreConfirmed() {
        val memory = CompanionMemoryLogic.userMemory("GOAL", "Speak confidently at work", now)
        assertTrue(memory.userConfirmed)
        assertEquals("user", memory.sourceRef)
        val corrected = CompanionMemoryLogic.corrected(
            memory.copy(userConfirmed = false, sourceRef = "settings"),
            "Speak confidently with friends",
            now
        )
        assertTrue(corrected.userConfirmed)
        assertEquals("Speak confidently with friends", corrected.content)
    }
}
