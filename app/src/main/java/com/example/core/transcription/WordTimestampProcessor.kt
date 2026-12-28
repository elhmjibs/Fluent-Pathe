package com.example.core.transcription

/**
 * Reconstructs honest word-level timestamps from raw `whisper.cpp` BPE tokens.
 *
 * CRITICAL HONESTY RULES:
 * 1. Always tags output as [TimingProvenance.ENGINE_TOKEN_DERIVED] — NEVER `FORCED_ALIGNMENT`.
 * 2. Never divides sentence duration equally across words.
 * 3. Handles subword pieces, leading spaces, contractions (`don't`, `it's`), apostrophes,
 *    hyphenated words (`well-known`), numbers (`2026`, `3.14`), punctuation attachment,
 *    repeated words (preserving strict order), and Whisper special tokens (`[_BEG_]`, `[_TT_...]`).
 * 4. If token timestamps are missing, collapsed, reversed, or unreliable, returns an empty list
 *    so the caller honestly downgrades the cue to [TimingProvenance.SENTENCE_ONLY].
 */
object WordTimestampProcessor {

    private val SPECIAL_TOKEN_REGEX = Regex("""^\s*\[_?[A-Za-z0-9:._\-\s]+]\s*$""")
    private val ANGLE_SPECIAL_TOKEN_REGEX = Regex("""^\s*<\|[^>]+>\s*$""")
    private val PURE_PUNCT_REGEX = Regex("""^[.,!?;:"'”’“‘()\[\]{}…—–\-]+$""")
    private val HAS_ALNUM_REGEX = Regex("""[\p{L}\p{N}]""")

    data class WordGroupResult(
        val words: List<ProcessedWord>,
        val provenance: TimingProvenance,
        val warning: String? = null
    )

    fun processSegmentTokens(
        segmentText: String,
        segmentStartMs: Long,
        segmentEndMs: Long,
        tokens: List<RawWhisperToken>,
        tokenTimestampsEnabled: Boolean
    ): WordGroupResult {
        if (!tokenTimestampsEnabled || tokens.isEmpty() || segmentEndMs <= segmentStartMs) {
            return WordGroupResult(emptyList(), TimingProvenance.SENTENCE_ONLY)
        }

        // Filter Whisper control/special tokens (e.g., [_BEG_], [_TT_123], <|endoftext|>)
        val contentTokens = tokens.filterNot { isSpecialControlToken(it.text) }
        if (contentTokens.isEmpty()) {
            return WordGroupResult(emptyList(), TimingProvenance.SENTENCE_ONLY)
        }

        // Group subword tokens into readable words using leading-whitespace boundaries,
        // while keeping contractions ('t, 's, 're, 've, 'll, 'd, 'm), apostrophes,
        // hyphenated compounds, and decimal/comma numbers attached to the current word.
        val groups = mutableListOf<MutableTokenGroup>()
        var forceNewWordAfterHyphenOrSpace = false

        for (token in contentTokens) {
            val raw = token.text
            if (raw.isEmpty()) continue

            val startsWithWhitespace = raw.first().isWhitespace()
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) {
                forceNewWordAfterHyphenOrSpace = true
                continue
            }

            val isPurePunct = PURE_PUNCT_REGEX.matches(trimmed)
            val isContractionSuffix = isContractionPart(trimmed)
            val isNumericContinuation = groups.isNotEmpty() && isNumberContinuation(groups.last().text, trimmed)
            val isHyphenContinuation = groups.isNotEmpty() && (
                trimmed.startsWith("-") ||
                    groups.last().text.endsWith("-")
                )

            val shouldAttachToPrevious = groups.isNotEmpty() && !forceNewWordAfterHyphenOrSpace && (
                (!startsWithWhitespace) ||
                    isPurePunct ||
                    isContractionSuffix ||
                    isNumericContinuation ||
                    isHyphenContinuation
                )

            if (shouldAttachToPrevious) {
                val last = groups.last()
                last.append(trimmed, token)
            } else {
                // If this first token is pure punctuation without a preceding word, skip creating a bogus word.
                if (isPurePunct && groups.isEmpty()) {
                    continue
                }
                groups.add(MutableTokenGroup(trimmed, mutableListOf(token)))
            }
            forceNewWordAfterHyphenOrSpace = false
        }

        // Drop groups containing no letters or digits (e.g., lone punctuation)
        val wordGroups = groups.filter { HAS_ALNUM_REGEX.containsMatchIn(it.text) }
        if (wordGroups.isEmpty()) {
            return WordGroupResult(emptyList(), TimingProvenance.SENTENCE_ONLY)
        }

        // Validate timestamp quality across all word groups before trusting them.
        val candidateWords = mutableListOf<ProcessedWord>()
        var validTimingCount = 0
        var lastEndMs = segmentStartMs

        for ((idx, group) in wordGroups.withIndex()) {
            val displayWord = stripOuterQuotesAndTrailPunct(group.text)
            if (displayWord.isEmpty()) continue

            // Collect usable token timestamps from this group.
            val timedTokens = group.tokens.filter { it.startMs >= 0L && it.endMs >= it.startMs }
            if (timedTokens.isEmpty()) {
                return WordGroupResult(
                    words = emptyList(),
                    provenance = TimingProvenance.SENTENCE_ONLY,
                    warning = "Some words lacked native token timestamps; using sentence-level sync."
                )
            }

            var startMs = timedTokens.minOf { it.startMs }
            var endMs = timedTokens.maxOf { it.endMs }

            // Reject timestamps wildly outside the segment window (corrupt token data)
            if (startMs > segmentEndMs + 1_000L || endMs < segmentStartMs - 1_000L) {
                return WordGroupResult(
                    words = emptyList(),
                    provenance = TimingProvenance.SENTENCE_ONLY,
                    warning = "Token timestamps fell outside segment bounds; using sentence-level sync."
                )
            }

            // Clamp slightly out-of-bounds edges into the segment window.
            startMs = startMs.coerceIn(segmentStartMs, segmentEndMs)
            endMs = endMs.coerceIn(startMs, segmentEndMs)

            // Resolve minor overlaps between consecutive tokens deterministically (never moving backwards).
            if (startMs < lastEndMs) {
                startMs = lastEndMs
            }
            if (endMs < startMs) {
                endMs = startMs
            }
            if (endMs > startMs) {
                validTimingCount++
            }
            lastEndMs = endMs

            val avgProb = group.tokens
                .map { it.probability }
                .filter { it.isFinite() && it >= 0f }
                .average()
                .takeIf { !it.isNaN() }
                ?.toFloat() ?: 0f

            candidateWords.add(
                ProcessedWord(
                    orderIndex = idx,
                    word = displayWord,
                    startMs = startMs,
                    endMs = endMs,
                    confidence = avgProb.coerceIn(0f, 1f)
                )
            )
        }

        if (candidateWords.isEmpty()) {
            return WordGroupResult(emptyList(), TimingProvenance.SENTENCE_ONLY)
        }

        // Reject collapsed/degenerate timestamps (e.g., all words stamped with identical 0 ms duration).
        val minRequiredTimed = ((candidateWords.size * 0.6f).toInt()).coerceAtLeast(1)
        val totalSpan = candidateWords.last().endMs - candidateWords.first().startMs
        val segSpan = (segmentEndMs - segmentStartMs).coerceAtLeast(1L)
        if (validTimingCount < minRequiredTimed || (candidateWords.size >= 3 && totalSpan == 0L) ||
            (candidateWords.size >= 4 && segSpan >= 1000L && totalSpan < 100L)
        ) {
            return WordGroupResult(
                words = emptyList(),
                provenance = TimingProvenance.SENTENCE_ONLY,
                warning = "Whisper token timestamps were too sparse for reliable word highlighting; using sentence-level sync."
            )
        }

        // Ensure strict orderIndex alignment with clean non-empty words
        val finalWords = candidateWords.mapIndexed { idx, w -> w.copy(orderIndex = idx) }
        return WordGroupResult(
            words = finalWords,
            provenance = TimingProvenance.ENGINE_TOKEN_DERIVED
        )
    }

    fun isSpecialControlToken(rawText: String): Boolean {
        val trimmed = rawText.trim()
        if (trimmed.isEmpty()) return false
        if (ANGLE_SPECIAL_TOKEN_REGEX.matches(trimmed)) return true
        // Whisper emits [_BEG_], [_EOT_], [_TT_123], [BLANK_AUDIO], [MUSIC], etc.
        if (trimmed.startsWith("[_") && trimmed.endsWith("]")) return true
        val upper = trimmed.uppercase()
        if (upper in setOf("[BLANK_AUDIO]", "[MUSIC]", "[APPLAUSE]", "[LAUGHTER]", "[SILENCE]", "[INAUDIBLE]", "[NOISE]")) {
            return true
        }
        return false
    }

    private fun isContractionPart(trimmed: String): Boolean {
        val lower = trimmed.lowercase().replace('’', '\'')
        return lower in setOf(
            "'s", "'t", "'re", "'ve", "'ll", "'d", "'m",
            "n't", "'em", "'"
        ) || (lower.startsWith("'") && lower.length <= 4 && lower.drop(1).all { it.isLetter() })
    }

    private fun isNumberContinuation(prev: String, next: String): Boolean {
        val prevLast = prev.lastOrNull() ?: return false
        val nextFirst = next.firstOrNull() ?: return false
        return (prevLast.isDigit() && (nextFirst == '.' || nextFirst == ',' || nextFirst == ':' || nextFirst == '%' || nextFirst.isDigit())) ||
            ((prevLast == '.' || prevLast == ',' || prevLast == ':' || prevLast == '$') && nextFirst.isDigit())
    }

    private fun stripOuterQuotesAndTrailPunct(raw: String): String {
        return raw.trim()
            .trim { !it.isLetterOrDigit() && it != '\'' && it != '’' && it != '-' }
            .replace('’', '\'')
            .trimStart('\'', '-')
            .trimEnd('\'', '-')
    }

    private class MutableTokenGroup(
        var text: String,
        val tokens: MutableList<RawWhisperToken>
    ) {
        fun append(piece: String, token: RawWhisperToken) {
            text += piece
            tokens.add(token)
        }
    }
}
