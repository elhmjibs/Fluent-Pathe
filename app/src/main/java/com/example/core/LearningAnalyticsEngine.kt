package com.example.core

import com.example.data.local.ReviewEventEntity
import com.example.data.local.ReviewSessionEntity
import com.example.data.local.VocabEntity
import java.util.Calendar
import java.util.Locale
import kotlin.math.roundToInt

data class DailyActivityPoint(
    val label: String,
    val dayKey: String,
    val count: Int,
    val accuracyPercent: Int
)

data class MasteryDistribution(
    val newCount: Int,
    val learningCount: Int,
    val reviewCount: Int,
    val masteredCount: Int
)

data class LearningInsight(
    val title: String,
    val message: String,
    val vocabId: Long? = null,
    val actionLabel: String? = null
)

data class LearningAnalytics(
    val totalWords: Int = 0,
    val learningWords: Int = 0,
    val dueWords: Int = 0,
    val strongWords: Int = 0,
    val masteredWords: Int = 0,
    val newWords: Int = 0,
    val reviewWords: Int = 0,
    val streakDays: Int = 0,
    val todayReviewed: Int = 0,
    val totalSessions: Int = 0,
    val overallAccuracyPercent: Int = 0,
    val weeklyActivity: List<DailyActivityPoint> = emptyList(),
    val masteryDistribution: MasteryDistribution = MasteryDistribution(0, 0, 0, 0),
    val difficultVocabulary: List<VocabEntity> = emptyList(),
    val strongestVocabulary: List<VocabEntity> = emptyList(),
    val neglectedVocabulary: List<VocabEntity> = emptyList(),
    val frequentVocabulary: List<VocabEntity> = emptyList(),
    val recommendations: List<LearningInsight> = emptyList(),
    val growthPoints: List<Int> = emptyList()
)

object LearningAnalyticsEngine {
    private const val DAY_MS = 24L * 60L * 60L * 1000L

    fun compute(
        vocab: List<VocabEntity>,
        events: List<ReviewEventEntity>,
        sessions: List<ReviewSessionEntity>,
        nowMs: Long = System.currentTimeMillis()
    ): LearningAnalytics {
        val total = vocab.size
        val newCount = vocab.count { it.learningStatus == LearningStatus.NEW.name }
        val learningCount = vocab.count { it.learningStatus == LearningStatus.LEARNING.name }
        val reviewCount = vocab.count { it.learningStatus == LearningStatus.REVIEW.name }
        val masteredCount = vocab.count { it.learningStatus == LearningStatus.MASTERED.name }
        val dueCount = vocab.count { it.nextReviewAt <= nowMs }
        val strongList = vocab.filter {
            FsrsScheduler.isStrong(
                FsrsCardState(
                    stability = it.stability,
                    difficulty = it.difficulty,
                    reps = it.reps,
                    lapses = it.lapses,
                    successfulRecalls = it.successfulRecalls,
                    failedRecalls = it.failedRecalls,
                    consecutiveSuccesses = it.consecutiveSuccesses,
                    intervalDays = it.intervalDays,
                    lastReviewAt = it.lastReviewAt,
                    nextReviewAt = it.nextReviewAt,
                    status = runCatching { LearningStatus.valueOf(it.learningStatus) }.getOrDefault(LearningStatus.NEW)
                )
            )
        }.sortedByDescending { it.stability }

        val startOfToday = startOfDayMs(nowMs)
        val todayReviewed = events.count { it.reviewedAt >= startOfToday }

        val overallAccuracy = if (events.isNotEmpty()) {
            ((events.count { it.wasCorrect }.toDouble() / events.size) * 100.0).roundToInt()
        } else 0

        val streakDays = computeStreak(events, nowMs)

        // Last 7 days activity (oldest -> newest)
        val dayLabels = mutableListOf<DailyActivityPoint>()
        for (daysAgo in 6 downTo 0) {
            val dayStart = startOfToday - daysAgo * DAY_MS
            val dayEnd = dayStart + DAY_MS
            val dayEvents = events.filter { it.reviewedAt in dayStart until dayEnd }
            val acc = if (dayEvents.isNotEmpty()) {
                ((dayEvents.count { it.wasCorrect }.toDouble() / dayEvents.size) * 100.0).roundToInt()
            } else 0
            val cal = Calendar.getInstance().apply { timeInMillis = dayStart }
            val shortLabel = cal.getDisplayName(Calendar.DAY_OF_WEEK, Calendar.SHORT, Locale.US) ?: ""
            val key = "${cal.get(Calendar.YEAR)}-${cal.get(Calendar.DAY_OF_YEAR)}"
            dayLabels.add(DailyActivityPoint(shortLabel.take(3), key, dayEvents.size, acc))
        }

        // Cumulative vocab growth across last 7 days
        val growth = (6 downTo 0).map { daysAgo ->
            val cutoff = startOfToday - daysAgo * DAY_MS + DAY_MS
            vocab.count { it.dateAdded < cutoff }
        }

        val difficult = vocab
            .filter { it.lapses > 0 || it.failedRecalls > 0 || (it.reps >= 2 && it.difficulty >= 6.5) }
            .sortedWith(compareByDescending<VocabEntity> { it.lapses }.thenByDescending { it.failedRecalls }.thenByDescending { it.difficulty })
            .take(6)

        val neglected = vocab
            .filter {
                val last = it.lastReviewAt ?: it.dateAdded
                nowMs - last > 5L * DAY_MS && it.learningStatus != LearningStatus.MASTERED.name
            }
            .sortedBy { it.lastReviewAt ?: it.dateAdded }
            .take(5)

        val frequent = vocab
            .filter { it.encounterCount > 1 }
            .sortedByDescending { it.encounterCount }
            .take(5)

        val recommendations = buildList {
            difficult.firstOrNull()?.let { word ->
                add(
                    LearningInsight(
                        title = "Needs extra practice",
                        message = "You often forget \"${word.term}\". Practice it inside a real sentence.",
                        vocabId = word.id,
                        actionLabel = "Inspect"
                    )
                )
            }
            if (dueCount > 0) {
                add(
                    LearningInsight(
                        title = "Reviews waiting",
                        message = "$dueCount saved ${if (dueCount == 1) "word is" else "words are"} ready for active recall today.",
                        actionLabel = "Review"
                    )
                )
            }
            neglected.firstOrNull()?.let { word ->
                add(
                    LearningInsight(
                        title = "Keep it fresh",
                        message = "You haven't reviewed \"${word.term}\" recently. A quick check prevents fading.",
                        vocabId = word.id,
                        actionLabel = "Open"
                    )
                )
            }
            frequent.firstOrNull()?.let { word ->
                add(
                    LearningInsight(
                        title = "Seen multiple times",
                        message = "\"${word.term}\" appeared ${word.encounterCount} times in your content library.",
                        vocabId = word.id,
                        actionLabel = "Study"
                    )
                )
            }
            if (isEmpty()) {
                add(
                    LearningInsight(
                        title = "Ready to begin",
                        message = "Open a story or share a YouTube link to discover and save your first words."
                    )
                )
            }
        }

        return LearningAnalytics(
            totalWords = total,
            learningWords = learningCount,
            dueWords = dueCount,
            strongWords = strongList.size,
            masteredWords = masteredCount,
            newWords = newCount,
            reviewWords = reviewCount,
            streakDays = streakDays,
            todayReviewed = todayReviewed,
            totalSessions = sessions.size,
            overallAccuracyPercent = overallAccuracy,
            weeklyActivity = dayLabels,
            masteryDistribution = MasteryDistribution(newCount, learningCount, reviewCount, masteredCount),
            difficultVocabulary = difficult,
            strongestVocabulary = strongList.take(6),
            neglectedVocabulary = neglected,
            frequentVocabulary = frequent,
            recommendations = recommendations.take(3),
            growthPoints = growth
        )
    }

    fun startOfDayMs(timeMs: Long): Long {
        val cal = Calendar.getInstance().apply {
            timeInMillis = timeMs
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        return cal.timeInMillis
    }

    private fun computeStreak(events: List<ReviewEventEntity>, nowMs: Long): Int {
        if (events.isEmpty()) return 0
        val daysWithEvents = events.map { startOfDayMs(it.reviewedAt) }.toSet()
        var cursor = startOfDayMs(nowMs)
        // If user hasn't reviewed today yet, allow streak starting from yesterday
        if (cursor !in daysWithEvents) {
            cursor -= DAY_MS
        }
        var streak = 0
        while (cursor in daysWithEvents) {
            streak++
            cursor -= DAY_MS
        }
        return streak
    }
}
