package com.example.core.companion

import com.example.data.local.CompanionMemoryEntity
import com.example.data.local.CompanionProfileEntity

/**
 * Companion A: structured learning memory.
 *
 * Rules (from the companion spec, enforced here):
 * - Memories are seeded ONLY from real records (settings the learner chose,
 *   actual vocabulary/review data) or explicit user statements.
 * - Every memory carries a [CompanionMemoryEntity.sourceRef] tracing where it
 *   came from; app-derived observations are marked userConfirmed = false.
 * - The learner can inspect, correct, and delete every memory (UI in Settings →
 *   "What FluentPath remembers"). Nothing here invents past conversations.
 */
object CompanionMemoryLogic {

    const val KIND_GOAL = "GOAL"
    const val KIND_INTEREST = "INTEREST"
    const val KIND_PREFERENCE = "PREFERENCE"
    const val KIND_STRENGTH = "STRENGTH"
    const val KIND_WEAKNESS = "WEAKNESS"
    const val KIND_NOTE = "NOTE"

    val KINDS = listOf(KIND_GOAL, KIND_INTEREST, KIND_PREFERENCE, KIND_STRENGTH, KIND_WEAKNESS, KIND_NOTE)

    /**
     * Initial profile from the learner's real settings. No goals/interests are
     * invented: interests come from the article topics they already chose.
     */
    fun seedProfile(
        englishLevel: String,
        articleTopics: String,
        nowMs: Long = System.currentTimeMillis()
    ): CompanionProfileEntity = CompanionProfileEntity(
        id = 1,
        englishLevel = englishLevel.ifBlank { "Intermediate" },
        goals = "",
        interests = articleTopics.trim(),
        preferredMode = "FRIENDLY",
        reminderPrefsJson = "",
        updatedAt = nowMs
    )

    /**
     * Seed memories from real settings only. Returns an empty list when there is
     * nothing real to remember yet — the companion starts honest, not chatty.
     */
    fun seedMemoriesFromSettings(
        englishLevel: String,
        articleTopics: String,
        dailyReviewGoal: Int,
        nowMs: Long = System.currentTimeMillis()
    ): List<CompanionMemoryEntity> {
        val memories = mutableListOf<CompanionMemoryEntity>()
        if (englishLevel.isNotBlank()) {
            memories += CompanionMemoryEntity(
                kind = KIND_PREFERENCE,
                content = "English level: $englishLevel",
                sourceRef = "settings",
                confidence = 1.0,
                userConfirmed = false,
                createdAt = nowMs,
                updatedAt = nowMs
            )
        }
        articleTopics.split(",").map { it.trim() }.filter { it.isNotEmpty() }.take(6).forEach { topic ->
            memories += CompanionMemoryEntity(
                kind = KIND_INTEREST,
                content = "Interested in $topic",
                sourceRef = "settings",
                confidence = 0.9,
                userConfirmed = false,
                createdAt = nowMs,
                updatedAt = nowMs
            )
        }
        if (dailyReviewGoal > 0) {
            memories += CompanionMemoryEntity(
                kind = KIND_GOAL,
                content = "Daily review goal: $dailyReviewGoal words",
                sourceRef = "settings",
                confidence = 1.0,
                userConfirmed = false,
                createdAt = nowMs,
                updatedAt = nowMs
            )
        }
        return memories
    }

    /**
     * A weakness memory derived from actual review data (words repeatedly failed).
     * Only produced when there is real evidence; wording never shames the learner.
     */
    fun weaknessMemory(
        difficultTerms: List<String>,
        nowMs: Long = System.currentTimeMillis()
    ): CompanionMemoryEntity? {
        val terms = difficultTerms.map { it.trim() }.filter { it.isNotEmpty() }.distinct().take(5)
        if (terms.isEmpty()) return null
        return CompanionMemoryEntity(
            kind = KIND_WEAKNESS,
            content = "Words that need more practice: ${terms.joinToString(", ")}",
            sourceRef = "review_events",
            confidence = 0.8,
            userConfirmed = false,
            createdAt = nowMs,
            updatedAt = nowMs
        )
    }

    /** A memory the learner typed themselves — always user-confirmed. */
    fun userMemory(
        kind: String,
        content: String,
        nowMs: Long = System.currentTimeMillis()
    ): CompanionMemoryEntity = CompanionMemoryEntity(
        kind = if (kind in KINDS) kind else KIND_NOTE,
        content = content.trim(),
        sourceRef = "user",
        confidence = 1.0,
        userConfirmed = true,
        createdAt = nowMs,
        updatedAt = nowMs
    )

    /** Correcting a memory marks it user-confirmed: the learner's word wins. */
    fun corrected(
        memory: CompanionMemoryEntity,
        newContent: String,
        nowMs: Long = System.currentTimeMillis()
    ): CompanionMemoryEntity = memory.copy(
        content = newContent.trim(),
        userConfirmed = true,
        confidence = 1.0,
        updatedAt = nowMs
    )
}
