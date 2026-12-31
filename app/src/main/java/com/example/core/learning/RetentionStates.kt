package com.example.core.learning

import com.example.core.FsrsCardState
import com.example.core.FsrsScheduler
import com.example.core.LearningStatus
import kotlin.math.max

/**
 * Companion-spec retention states, derived from FSRS state — never stored as a
 * second tracker. This is what lets the app distinguish "seen once" from
 * "remembered reliably" and, importantly, spot knowledge that was mastered and
 * is now being forgotten.
 */
enum class RetentionState(val label: String) {
    NEVER_ENCOUNTERED("Not seen yet"),
    NEW("New"),
    LEARNING("Learning"),
    REVIEW("Reviewing"),
    MASTERED("Mastered"),
    FORGOTTEN_RISK("At risk of forgetting"),
    PREVIOUSLY_MASTERED_FORGOTTEN("Learned before — needs review")
}

object RetentionStates {

    private const val DAY_MS = 24L * 60L * 60L * 1000L

    /** Probability of recall right now, from FSRS stability and elapsed time. */
    fun retrievabilityNow(state: FsrsCardState, nowMs: Long): Double {
        val last = state.lastReviewAt ?: return 0.0
        val elapsedDays = max(0.0, (nowMs - last).toDouble() / DAY_MS)
        return FsrsScheduler.retrievability(elapsedDays, state.stability)
    }

    fun derive(
        state: FsrsCardState,
        encounterCount: Int = 1,
        nowMs: Long = System.currentTimeMillis()
    ): RetentionState {
        if (encounterCount <= 0 && state.reps == 0) return RetentionState.NEVER_ENCOUNTERED
        if (state.reps == 0) return RetentionState.NEW

        val r = retrievabilityNow(state, nowMs)
        val overdueDays = max(0.0, (nowMs - state.nextReviewAt).toDouble() / DAY_MS)
        val wasMastered = state.status == LearningStatus.MASTERED ||
            (state.successfulRecalls >= 4 && state.stability >= 14.0)
        val wasStrong = FsrsScheduler.isStrong(state)

        // Mastered before, but recall probability has collapsed or it is long overdue.
        if (wasMastered && (r < 0.55 || overdueDays > max(7.0, state.intervalDays))) {
            return RetentionState.PREVIOUSLY_MASTERED_FORGOTTEN
        }
        // Strong before, now fading: schedule a targeted review soon.
        if ((wasStrong || wasMastered) && r < 0.75) {
            return RetentionState.FORGOTTEN_RISK
        }
        return when (state.status) {
            LearningStatus.NEW -> RetentionState.NEW
            LearningStatus.LEARNING -> RetentionState.LEARNING
            LearningStatus.REVIEW -> RetentionState.REVIEW
            LearningStatus.MASTERED -> RetentionState.MASTERED
        }
    }

    fun needsForgottenReview(
        state: FsrsCardState,
        encounterCount: Int = 1,
        nowMs: Long = System.currentTimeMillis()
    ): Boolean = derive(state, encounterCount, nowMs) in setOf(
        RetentionState.FORGOTTEN_RISK,
        RetentionState.PREVIOUSLY_MASTERED_FORGOTTEN
    )
}

/**
 * Exposure ≠ practice ≠ recall ≠ usage. Counters derived from graded
 * review_events so completion is never confused with mastery.
 */
data class LearningCounters(
    val exposures: Int = 0,
    val practiceAttempts: Int = 0,
    val successfulRecalls: Int = 0,
    val failedRecalls: Int = 0,
    val usages: Int = 0
)

object LearningCounterLogic {

    private val usageTypes = setOf("SENTENCE_CREATION", "SENTENCE_RECONSTRUCTION")
    private val recallTypes = setOf(
        "AR_TO_EN", "FILL_BLANK", "SENTENCE_COMPLETION", "CONTEXT_QUIZ",
        "CONTEXT_RECOGNITION", "SYNONYM_COLLOCATION", "SENTENCE_COMPLETION_SAVED"
    )

    fun fromEvents(
        encounterCount: Int,
        events: List<Pair<String, Boolean>> // exerciseType to wasCorrect
    ): LearningCounters = LearningCounters(
        exposures = encounterCount,
        practiceAttempts = events.size,
        successfulRecalls = events.count { it.first in recallTypes && it.second },
        failedRecalls = events.count { it.first in recallTypes && !it.second },
        usages = events.count { it.first in usageTypes && it.second }
    )
}
