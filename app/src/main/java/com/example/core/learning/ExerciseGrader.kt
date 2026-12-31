package com.example.core.learning

import com.example.core.ReviewRating

/**
 * Stage 3: deterministic grading for review exercises.
 *
 * Before Stage 3, typed/multiple-choice answers were never graded — accuracy was
 * purely self-assessed (any rating except Again counted as correct). Now every
 * checkable answer is graded locally (offline, no AI needed), the grade is what
 * feeds accuracy and the suggested FSRS rating, and the learner may still
 * override the suggestion with Again/Hard/Good/Easy.
 */
data class GradeResult(
    val correct: Boolean,
    /** Close but not right (e.g. one-letter spelling slip). Counts as not correct. */
    val nearMiss: Boolean = false,
    val feedback: String = "",
    val suggestedRating: ReviewRating = ReviewRating.AGAIN
)

object ExerciseGrader {

    /** Lowercase, trim, collapse spaces, drop punctuation, unify apostrophes. */
    fun normalizeAnswer(raw: String): String =
        raw.lowercase()
            .replace('’', '\'')
            .replace(Regex("[^\\p{L}\\p{N}' ]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
            .removePrefix("to ")
            .trim()

    /**
     * Grade a typed answer against the accepted forms (term, synonyms, …).
     * A one-edit spelling slip on a word of 5+ letters is a near miss: not
     * correct, but suggested rating is Hard instead of Again.
     */
    fun gradeTyped(
        guess: String,
        accepted: List<String>,
        responseTimeMs: Long = 0L
    ): GradeResult {
        val normalizedGuess = normalizeAnswer(guess)
        if (normalizedGuess.isBlank()) {
            return GradeResult(
                correct = false,
                feedback = "No answer typed — try to recall it before revealing.",
                suggestedRating = ReviewRating.AGAIN
            )
        }
        val normalizedAccepted = accepted.map { normalizeAnswer(it) }.filter { it.isNotBlank() }
        if (normalizedGuess in normalizedAccepted) {
            return GradeResult(
                correct = true,
                feedback = "Correct!",
                suggestedRating = ratingForCorrect(responseTimeMs)
            )
        }
        val near = normalizedAccepted.any { candidate ->
            candidate.length >= 5 && levenshtein(normalizedGuess, candidate) == 1
        }
        return if (near) {
            GradeResult(
                correct = false,
                nearMiss = true,
                feedback = "Very close — check the spelling.",
                suggestedRating = ReviewRating.HARD
            )
        } else {
            GradeResult(
                correct = false,
                feedback = "Not quite. The answer is: ${accepted.firstOrNull().orEmpty()}",
                suggestedRating = ReviewRating.AGAIN
            )
        }
    }

    fun gradeChoice(
        selectedIndex: Int,
        correctIndex: Int,
        responseTimeMs: Long = 0L
    ): GradeResult =
        if (selectedIndex >= 0 && selectedIndex == correctIndex) {
            GradeResult(correct = true, feedback = "Correct!", suggestedRating = ratingForCorrect(responseTimeMs))
        } else {
            GradeResult(correct = false, feedback = "Not quite — the correct choice is highlighted.", suggestedRating = ReviewRating.AGAIN)
        }

    /**
     * Deterministic sentence-creation check: the sentence must actually use the
     * target term (allowing simple inflections on the last word: -s/-es/-ed/-ing/-d)
     * and be a real sentence of at least 4 words. Optional Gemini feedback can be
     * layered on top in the UI, but correctness never depends on the network.
     */
    fun gradeSentenceCreation(sentence: String, term: String): GradeResult {
        val words = normalizeAnswer(sentence).split(" ").filter { it.isNotBlank() }
        if (words.size < 4) {
            return GradeResult(
                correct = false,
                feedback = "Write a full sentence (at least 4 words) using \"$term\".",
                suggestedRating = ReviewRating.AGAIN
            )
        }
        if (!sentenceUsesTerm(sentence, term)) {
            return GradeResult(
                correct = false,
                feedback = "Your sentence does not use \"$term\" yet.",
                suggestedRating = ReviewRating.AGAIN
            )
        }
        return GradeResult(
            correct = true,
            feedback = "Good — you used \"$term\" in your own sentence.",
            suggestedRating = ReviewRating.GOOD
        )
    }

    fun sentenceUsesTerm(sentence: String, term: String): Boolean {
        val sentenceWords = normalizeAnswer(sentence).split(" ").filter { it.isNotBlank() }
        val termWords = normalizeAnswer(term).split(" ").filter { it.isNotBlank() }
        if (termWords.isEmpty() || sentenceWords.size < termWords.size) return false
        for (start in 0..sentenceWords.size - termWords.size) {
            var matches = true
            for (offset in termWords.indices) {
                // Inflection can land on the verb: first word of a phrasal verb
                // ("breaks down") or the last word of a phrase ("makes progress"
                // is handled by first-word inflection too).
                val inflectable = offset == 0 || offset == termWords.lastIndex
                val ok = if (inflectable) {
                    wordMatchesWithInflection(sentenceWords[start + offset], termWords[offset])
                } else {
                    sentenceWords[start + offset] == termWords[offset]
                }
                if (!ok) { matches = false; break }
            }
            if (matches) return true
        }
        return false
    }

    private fun wordMatchesWithInflection(word: String, base: String): Boolean {
        if (word == base) return true
        val variants = setOf(
            base + "s", base + "es", base + "ed", base + "d", base + "ing",
            base.removeSuffix("e") + "ing",
            base.removeSuffix("y") + "ies",
            base.removeSuffix("y") + "ied"
        )
        return word in variants
    }

    /** Fast confident recall → Easy, normal → Good, slow effortful → Hard. */
    fun ratingForCorrect(responseTimeMs: Long): ReviewRating = when {
        responseTimeMs in 1..6_000L -> ReviewRating.EASY
        responseTimeMs > 25_000L -> ReviewRating.HARD
        else -> ReviewRating.GOOD
    }

    internal fun levenshtein(a: String, b: String): Int {
        if (a == b) return 0
        if (a.isEmpty()) return b.length
        if (b.isEmpty()) return a.length
        var previous = IntArray(b.length + 1) { it }
        var current = IntArray(b.length + 1)
        for (i in 1..a.length) {
            current[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                current[j] = minOf(
                    previous[j] + 1,
                    current[j - 1] + 1,
                    previous[j - 1] + cost
                )
            }
            val swap = previous; previous = current; current = swap
        }
        return previous[b.length]
    }
}

/** Per-exercise-type performance, from graded review_events. */
data class ExerciseTypeStats(
    val attempts: Int = 0,
    val correct: Int = 0
) {
    val accuracy: Double get() = if (attempts == 0) 0.0 else correct.toDouble() / attempts
}

/**
 * Adaptive exercise selection (replaces the old `idx % 6` rotation):
 * types the learner has barely tried come first, then the weakest-accuracy
 * types, with the card index rotating ties so a session still feels varied.
 * Fully deterministic for a given history — no randomness to test around.
 */
object ExerciseSelector {

    fun <T> chooseType(
        available: List<T>,
        stats: Map<T, ExerciseTypeStats>,
        cardIndex: Int
    ): T {
        require(available.isNotEmpty()) { "available exercise types must not be empty" }
        if (available.size == 1) return available.first()
        val rotated = available.drop(cardIndex % available.size) + available.take(cardIndex % available.size)
        return rotated.minWithOrNull(
            compareBy<T> { type ->
                val s = stats[type] ?: ExerciseTypeStats()
                // Untried/rare types first (bucket 0), then weakest accuracy
                // first: among tried types, lower accuracy scores lower.
                if (s.attempts < 2) 0.0 else 1.0 + s.accuracy
            }.thenBy { type -> (stats[type]?.attempts ?: 0) }
        ) ?: available.first()
    }

    fun statsFromEvents(
        events: List<Triple<String, Boolean, Long>>
    ): Map<String, ExerciseTypeStats> {
        val result = mutableMapOf<String, ExerciseTypeStats>()
        for ((type, wasCorrect, _) in events) {
            val current = result[type] ?: ExerciseTypeStats()
            result[type] = current.copy(
                attempts = current.attempts + 1,
                correct = current.correct + if (wasCorrect) 1 else 0
            )
        }
        return result
    }
}
