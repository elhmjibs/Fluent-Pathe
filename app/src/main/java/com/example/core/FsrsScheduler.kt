package com.example.core

import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

enum class ReviewRating(val value: Int, val label: String) {
    AGAIN(1, "Again"),
    HARD(2, "Hard"),
    GOOD(3, "Good"),
    EASY(4, "Easy")
}

enum class LearningStatus(val label: String) {
    NEW("New"),
    LEARNING("Learning"),
    REVIEW("Review"),
    MASTERED("Mastered")
}

data class FsrsCardState(
    val stability: Double = 0.0,
    val difficulty: Double = 5.0,
    val reps: Int = 0,
    val lapses: Int = 0,
    val successfulRecalls: Int = 0,
    val failedRecalls: Int = 0,
    val consecutiveSuccesses: Int = 0,
    val intervalDays: Double = 0.0,
    val lastReviewAt: Long? = null,
    val nextReviewAt: Long = 0L,
    val status: LearningStatus = LearningStatus.NEW
)

data class FsrsScheduleResult(
    val updatedState: FsrsCardState,
    val scheduledIntervalDays: Double,
    val intervalLabel: String
)

/**
 * Pure Kotlin FSRS-4.5 inspired spaced-repetition scheduler.
 * Mastery strictly requires repeated successful recalls across substantial time intervals,
 * never mere views.
 */
object FsrsScheduler {
    private const val DAY_MS = 24L * 60L * 60L * 1000L
    private const val MINUTE_MS = 60L * 1000L

    // Tuned default FSRS-4.5 parameters
    private val w = doubleArrayOf(
        0.40, 1.18, 3.12, 15.47,   // Initial stability for Again, Hard, Good, Easy
        7.19, 0.53, 1.46, 0.0046,  // Difficulty init & update
        1.54, 0.12, 1.01,          // Recall stability growth
        1.94, 0.11, 0.29, 2.27,    // Lapse stability decay
        0.23, 2.98                 // Hard penalty, Easy bonus
    )

    private const val REQUEST_RETENTION = 0.9
    private const val DECAY = -0.5
    private const val FACTOR = 19.0 / 81.0

    fun retrievability(elapsedDays: Double, stability: Double): Double {
        if (stability <= 0.0) return 0.0
        val safeElapsed = max(0.0, elapsedDays)
        return (1.0 + FACTOR * safeElapsed / stability).pow(DECAY)
    }

    fun calculateMasteryScore(state: FsrsCardState, nowMs: Long): Int {
        if (state.reps == 0) return 0
        val elapsedDays = state.lastReviewAt?.let { max(0.0, (nowMs - it).toDouble() / DAY_MS) } ?: 0.0
        val r = retrievability(elapsedDays, state.stability)
        val total = state.successfulRecalls + state.failedRecalls
        val accuracy = if (total > 0) state.successfulRecalls.toDouble() / total else 0.0
        val stabilityFactor = min(1.0, state.stability / 21.0)
        val raw = (stabilityFactor * 0.5 + r * 0.25 + accuracy * 0.25) * 100.0
        return raw.roundToInt().coerceIn(0, 100)
    }

    fun schedule(
        current: FsrsCardState,
        rating: ReviewRating,
        nowMs: Long = System.currentTimeMillis(),
        desiredRetention: Double = REQUEST_RETENTION
    ): FsrsScheduleResult {
        val retention = desiredRetention.coerceIn(0.7, 0.97)
        val elapsedDays = current.lastReviewAt?.let {
            max(0.0, (nowMs - it).toDouble() / DAY_MS)
        } ?: 0.0

        val isFirstReview = current.reps == 0 || current.stability <= 0.0

        val nextDifficulty: Double
        val nextStability: Double
        val scheduledDays: Double
        val nextReps = current.reps + 1
        val nextLapses: Int
        val nextSuccesses: Int
        val nextFailures: Int
        val nextConsecutive: Int

        if (isFirstReview) {
            nextStability = w[rating.value - 1]
            nextDifficulty = clampDifficulty(w[4] - exp(w[5] * (rating.value - 1)) + 1.0)
            scheduledDays = when (rating) {
                ReviewRating.AGAIN -> 10.0 / 1440.0 // 10 minutes
                ReviewRating.HARD -> 0.5            // 12 hours
                ReviewRating.GOOD -> max(1.0, nextStability)
                ReviewRating.EASY -> max(4.0, nextStability)
            }
        } else {
            val r = retrievability(elapsedDays, current.stability)
            val dDelta = -w[6] * (rating.value - 3)
            val dMeanRev = w[7] * (initDifficulty(ReviewRating.EASY) - current.difficulty) + current.difficulty + dDelta
            nextDifficulty = clampDifficulty(dMeanRev)

            nextStability = if (rating == ReviewRating.AGAIN) {
                val forgetStability = w[11] *
                    nextDifficulty.pow(-w[12]) *
                    ((current.stability + 1.0).pow(w[13]) - 1.0) *
                    exp(w[14] * (1.0 - r))
                max(0.2, min(current.stability, forgetStability))
            } else {
                val hardPenalty = if (rating == ReviewRating.HARD) w[15] else 1.0
                val easyBonus = if (rating == ReviewRating.EASY) w[16] else 1.0
                val rawGrowth = exp(w[8]) *
                    (11.0 - nextDifficulty) *
                    current.stability.pow(-w[9]) *
                    (exp(w[10] * (1.0 - r)) - 1.0) *
                    hardPenalty *
                    easyBonus + 1.0
                // Stage 3: the old non-standard floors (guaranteed 1.05x/1.2x growth)
                // let rapid same-day reviews inflate intervals. Growth is now the
                // FSRS formula itself, with a same-day cap so cramming one afternoon
                // cannot fake long-term stability.
                val growth = if (elapsedDays < 1.0) {
                    min(rawGrowth, if (rating == ReviewRating.HARD) 1.1 else 1.25)
                } else {
                    rawGrowth
                }
                current.stability * growth
            }

            scheduledDays = when (rating) {
                ReviewRating.AGAIN -> 10.0 / 1440.0
                // Hard now also follows the retention target (shorter than Good).
                ReviewRating.HARD -> max(1.0, nextInterval(nextStability, retention) * 0.85)
                ReviewRating.GOOD -> max(1.0, nextInterval(nextStability, retention))
                ReviewRating.EASY -> max(2.0, nextInterval(nextStability, retention) * 1.3)
            }
        }

        if (rating == ReviewRating.AGAIN) {
            nextLapses = current.lapses + 1
            nextFailures = current.failedRecalls + 1
            nextSuccesses = current.successfulRecalls
            nextConsecutive = 0
        } else {
            nextLapses = current.lapses
            nextFailures = current.failedRecalls
            nextSuccesses = current.successfulRecalls + 1
            nextConsecutive = current.consecutiveSuccesses + 1
        }

        val cappedDays = min(365.0, scheduledDays)
        val nextReviewAt = if (rating == ReviewRating.AGAIN) {
            nowMs + (10L * MINUTE_MS)
        } else {
            nowMs + (cappedDays * DAY_MS).toLong()
        }

        // Strict mastery: requires >= 4 successful recalls, >= 3 consecutive successes,
        // and stability >= 14 days (long-term retention demonstrated over time).
        val nextStatus = when {
            rating == ReviewRating.AGAIN -> LearningStatus.LEARNING
            nextSuccesses >= 4 && nextConsecutive >= 3 && nextStability >= 14.0 -> LearningStatus.MASTERED
            nextSuccesses >= 2 && nextStability >= 2.0 -> LearningStatus.REVIEW
            else -> LearningStatus.LEARNING
        }

        val updated = FsrsCardState(
            stability = nextStability,
            difficulty = nextDifficulty,
            reps = nextReps,
            lapses = nextLapses,
            successfulRecalls = nextSuccesses,
            failedRecalls = nextFailures,
            consecutiveSuccesses = nextConsecutive,
            intervalDays = cappedDays,
            lastReviewAt = nowMs,
            nextReviewAt = nextReviewAt,
            status = nextStatus
        )

        return FsrsScheduleResult(
            updatedState = updated,
            scheduledIntervalDays = cappedDays,
            intervalLabel = formatInterval(cappedDays, rating == ReviewRating.AGAIN)
        )
    }

    fun previewIntervals(
        current: FsrsCardState,
        nowMs: Long = System.currentTimeMillis(),
        desiredRetention: Double = REQUEST_RETENTION
    ): Map<ReviewRating, String> =
        ReviewRating.entries.associateWith { rating ->
            schedule(current, rating, nowMs, desiredRetention).intervalLabel
        }

    fun isStrong(state: FsrsCardState): Boolean =
        state.successfulRecalls >= 3 && state.stability >= 7.0 && state.failedRecalls <= state.successfulRecalls / 2

    private fun initDifficulty(rating: ReviewRating): Double =
        clampDifficulty(w[4] - exp(w[5] * (rating.value - 1)) + 1.0)

    private fun clampDifficulty(d: Double): Double = d.coerceIn(1.0, 10.0)

    private fun nextInterval(stability: Double, desiredRetention: Double = REQUEST_RETENTION): Double {
        return stability / FACTOR * (desiredRetention.coerceIn(0.7, 0.97).pow(1.0 / DECAY) - 1.0)
    }

    fun formatInterval(days: Double, isAgain: Boolean = false): String {
        if (isAgain || days < 1.0 / 24.0) return "10 min"
        if (days < 1.0) return "${max(1, (days * 24).roundToInt())} hr"
        val rounded = days.roundToInt()
        return when {
            rounded < 2 -> "1 day"
            rounded < 30 -> "$rounded days"
            rounded < 60 -> "1 mo"
            rounded < 365 -> "${(rounded / 30.0).roundToInt()} mo"
            else -> "1 yr"
        }
    }
}
