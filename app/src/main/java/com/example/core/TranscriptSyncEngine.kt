package com.example.core

import com.example.data.local.SubtitleCueWithWords
import kotlin.math.abs

/**
 * Pure synchronization engine separating true word-level timing from sentence-level timing.
 *
 * CRITICAL HONESTY RULE:
 * - When a cue has genuine per-word timestamps (`words` is non-empty and timingSource == WORD),
 *   returns the real active word index for highlighting.
 * - When only cue/sentence timestamps exist (SRT, plain VTT, unaligned Whisper segments),
 *   returns -1 so the UI highlights the sentence ONLY and never pretends word alignment exists.
 * - When a cue is UNTIMED (plain text), neither sentence nor word sync triggers.
 */
object TranscriptSyncEngine {

    /** How long the previous cue stays highlighted into a silence gap. */
    const val GAP_HOLD_MS = 1_200L

    fun findActiveCueIndex(cues: List<SubtitleCueWithWords>, positionMs: Long): Int {
        if (cues.isEmpty() || positionMs < 0L) return -1
        val timed = cues.withIndex().filter {
            it.value.cue.timingSource != TimingSource.UNTIMED.name && it.value.cue.startMs >= 0L
        }
        if (timed.isEmpty()) return -1

        // Overlapping cues (rolling ASR captions): the cue that started most
        // recently is the one being spoken, not the first containing cue.
        timed.filter { positionMs in it.value.cue.startMs..it.value.cue.endMs }
            .maxByOrNull { it.value.cue.startMs }
            ?.let { return it.index }

        // In a gap between cues keep the previous cue only briefly; holding it
        // through long silence is what made sync feel "not at the same time".
        val previous = timed.lastOrNull { it.value.cue.startMs <= positionMs } ?: return -1
        return if (positionMs - previous.value.cue.endMs <= GAP_HOLD_MS) previous.index else -1
    }

    /**
     * Returns the index into `SubtitleParser.tokenizeWords(cue.text)` only when genuine
     * word-level timings exist in `cue.words`. Otherwise returns -1.
     */
    fun findActiveWordIndex(cueWithWords: SubtitleCueWithWords?, positionMs: Long): Int {
        if (cueWithWords == null || positionMs < 0L) return -1
        if (cueWithWords.cue.timingSource != TimingSource.WORD.name) return -1
        val words = cueWithWords.sortedWords
        if (words.isEmpty()) return -1

        val matched = words.firstOrNull { positionMs in it.startMs..it.endMs }
            ?: words.lastOrNull { it.startMs <= positionMs && (positionMs - it.endMs) <= 250L }
            ?: return -1

        val tokens = SubtitleParser.tokenizeWords(cueWithWords.cue.text)
        if (tokens.isEmpty()) return -1

        // Prefer exact orderIndex when token count aligns; otherwise match cleaned text near orderIndex.
        val directToken = tokens.getOrNull(matched.orderIndex)
        if (directToken != null &&
            SubtitleParser.normalizeTerm(SubtitleParser.cleanWord(directToken)) ==
            SubtitleParser.normalizeTerm(SubtitleParser.cleanWord(matched.word))
        ) {
            return matched.orderIndex
        }

        val targetNorm = SubtitleParser.normalizeTerm(SubtitleParser.cleanWord(matched.word))
        if (targetNorm.isEmpty()) return -1

        val candidates = tokens.withIndex().filter {
            SubtitleParser.normalizeTerm(SubtitleParser.cleanWord(it.value)) == targetNorm
        }
        return candidates.minByOrNull { abs(it.index - matched.orderIndex) }?.index ?: -1
    }

    /**
     * Estimated active word for sentence-only cues: timing distributed across
     * the cue proportionally to word length. This is an ESTIMATE for the moving
     * highlight only — callers must label it as estimated, never as genuine
     * word timing. Returns -1 for untimed cues / outside the cue.
     */
    fun findEstimatedWordIndex(cueWithWords: SubtitleCueWithWords?, positionMs: Long): Int {
        if (cueWithWords == null || positionMs < 0L) return -1
        val cue = cueWithWords.cue
        if (cue.timingSource == TimingSource.UNTIMED.name || cue.startMs < 0L) return -1
        val tokens = SubtitleParser.tokenizeWords(cue.text)
        return TranscriptTiming.estimatedActiveWordIndex(tokens, cue.startMs, cue.endMs, positionMs)
    }

    /** Genuine word index if available, otherwise the estimated one. */
    fun findActiveOrEstimatedWordIndex(cueWithWords: SubtitleCueWithWords?, positionMs: Long): Int {
        val genuine = findActiveWordIndex(cueWithWords, positionMs)
        return if (genuine >= 0) genuine else findEstimatedWordIndex(cueWithWords, positionMs)
    }

    fun summarizeTimingMode(cues: List<SubtitleCueWithWords>): TimingSource {
        if (cues.isEmpty()) return TimingSource.UNTIMED
        return when {
            cues.any { it.cue.timingSource == TimingSource.WORD.name && it.words.isNotEmpty() } -> TimingSource.WORD
            cues.any { it.cue.timingSource != TimingSource.UNTIMED.name && it.cue.startMs >= 0L } -> TimingSource.SENTENCE
            else -> TimingSource.UNTIMED
        }
    }

    fun summarizeProvenance(cues: List<SubtitleCueWithWords>): com.example.core.transcription.TimingProvenance {
        if (cues.isEmpty()) return com.example.core.transcription.TimingProvenance.UNTIMED
        val withWords = cues.filter { it.cue.timingSource == TimingSource.WORD.name && it.words.isNotEmpty() }
        if (withWords.isNotEmpty()) {
            return if (withWords.any {
                    it.cue.timingProvenance == com.example.core.transcription.TimingProvenance.ENGINE_TOKEN_DERIVED.name
                }
            ) {
                com.example.core.transcription.TimingProvenance.ENGINE_TOKEN_DERIVED
            } else if (withWords.any {
                    it.cue.timingProvenance == com.example.core.transcription.TimingProvenance.CAPTION_TRACK_WORDS.name
                }
            ) {
                com.example.core.transcription.TimingProvenance.CAPTION_TRACK_WORDS
            } else {
                com.example.core.transcription.TimingProvenance.FORCED_ALIGNMENT
            }
        }
        return if (cues.any { it.cue.timingSource != TimingSource.UNTIMED.name && it.cue.startMs >= 0L }) {
            com.example.core.transcription.TimingProvenance.SENTENCE_ONLY
        } else {
            com.example.core.transcription.TimingProvenance.UNTIMED
        }
    }
}
