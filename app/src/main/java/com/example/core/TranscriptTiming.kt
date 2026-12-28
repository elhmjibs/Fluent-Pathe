package com.example.core

/**
 * Pure timing helpers for transcript synchronization.
 *
 * Two kinds of word timing exist in FluentPath and they are never confused:
 *  - genuine per-word timestamps from the caption track / Whisper / alignment
 *  - ESTIMATED word timing for sentence-only captions, distributed across the
 *    cue duration proportionally to word length. Estimated timing only drives
 *    the moving highlight; the UI labels it "estimated" (see VideoPlayerScreen).
 */
object TranscriptTiming {

    /** Highlight a cue/word slightly before its timestamp: caption timestamps
     *  usually mark when text appears, a touch after speech onset, and the
     *  player position itself lags a little. 200 ms feels in-sync without
     *  looking early. Users can fine-tune with the sync offset setting. */
    const val LEAD_IN_MS = 200L

    const val MIN_OFFSET_MS = -2_000
    const val MAX_OFFSET_MS = 2_000

    data class EstimatedWord(val index: Int, val startMs: Long, val endMs: Long)

    /** Position used for highlighting: player position + user offset + lead-in. */
    fun effectivePositionMs(positionMs: Long, offsetMs: Int): Long =
        (positionMs + offsetMs.coerceIn(MIN_OFFSET_MS, MAX_OFFSET_MS) + LEAD_IN_MS)
            .coerceAtLeast(0L)

    /**
     * Distributes [cueStartMs, cueEndMs] over [tokens] proportionally to a
     * speaking-time weight (letters + a fixed per-word cost, plus a pause
     * after sentence punctuation). Boundaries are contiguous and cover the cue.
     */
    fun estimateWordTimings(tokens: List<String>, cueStartMs: Long, cueEndMs: Long): List<EstimatedWord> {
        if (tokens.isEmpty()) return emptyList()
        val end = maxOf(cueEndMs, cueStartMs + tokens.size) // at least 1ms per word
        val weights = tokens.map { token ->
            val letters = token.count { it.isLetterOrDigit() }.coerceAtLeast(1)
            var w = letters + 2.0
            if (token.endsWith(',') || token.endsWith(';') || token.endsWith(':')) w += 2.0
            if (token.endsWith('.') || token.endsWith('!') || token.endsWith('?')) w += 4.0
            w
        }
        val total = weights.sum()
        val duration = (end - cueStartMs).toDouble()
        val result = ArrayList<EstimatedWord>(tokens.size)
        var acc = 0.0
        for (i in tokens.indices) {
            val start = cueStartMs + (duration * acc / total).toLong()
            acc += weights[i]
            val wordEnd = if (i == tokens.lastIndex) end
                else cueStartMs + (duration * acc / total).toLong()
            result.add(EstimatedWord(i, start, maxOf(wordEnd, start + 1)))
        }
        return result
    }

    /** Index of the estimated word active at [positionMs], or -1 outside the cue. */
    fun estimatedActiveWordIndex(tokens: List<String>, cueStartMs: Long, cueEndMs: Long, positionMs: Long): Int {
        if (positionMs < cueStartMs || positionMs > cueEndMs) return -1
        val timings = estimateWordTimings(tokens, cueStartMs, cueEndMs)
        return timings.lastOrNull { positionMs >= it.startMs }?.index ?: -1
    }

    /**
     * Splits a long cue into phrase chunks (max [maxWords] words, breaking
     * earlier at punctuation) for readable display. Returns token ranges.
     */
    fun splitIntoChunks(tokens: List<String>, maxWords: Int = 8): List<IntRange> {
        if (tokens.isEmpty()) return emptyList()
        val chunks = mutableListOf<IntRange>()
        var start = 0
        for (i in tokens.indices) {
            val size = i - start + 1
            val punct = tokens[i].lastOrNull() in listOf(',', ';', ':', '.', '!', '?')
            if ((size >= maxWords || (punct && size >= 4)) && i < tokens.lastIndex) {
                chunks.add(start..i)
                start = i + 1
            }
        }
        chunks.add(start..tokens.lastIndex)
        return chunks
    }
}

/**
 * Estimates the current playback position between (relatively slow) player
 * position polls. Anchor on every reported position; while playing, advance
 * by elapsed wall time × playback rate. Extrapolation is capped so a stalled
 * player (buffering without a state change) cannot run away.
 */
class PositionInterpolator(private val maxExtrapolationMs: Long = 1_500L) {
    private var anchorPositionMs: Long = 0L
    private var anchorWallMs: Long = 0L
    private var playing: Boolean = false
    private var rate: Float = 1.0f
    private var hasAnchor: Boolean = false

    fun anchor(positionMs: Long, wallMs: Long, isPlaying: Boolean, playbackRate: Float = rate) {
        anchorPositionMs = positionMs.coerceAtLeast(0L)
        anchorWallMs = wallMs
        playing = isPlaying
        rate = playbackRate.coerceIn(0.25f, 3.0f)
        hasAnchor = true
    }

    fun setPlaying(isPlaying: Boolean, wallMs: Long) {
        if (!hasAnchor) return
        // Freeze/continue from the estimated position so pause/resume is seamless.
        anchorPositionMs = positionAt(wallMs)
        anchorWallMs = wallMs
        playing = isPlaying
    }

    fun setRate(newRate: Float, wallMs: Long) {
        if (!hasAnchor) { rate = newRate.coerceIn(0.25f, 3.0f); return }
        anchorPositionMs = positionAt(wallMs)
        anchorWallMs = wallMs
        rate = newRate.coerceIn(0.25f, 3.0f)
    }

    fun positionAt(wallMs: Long): Long {
        if (!hasAnchor) return 0L
        if (!playing) return anchorPositionMs
        val elapsed = (wallMs - anchorWallMs).coerceIn(0L, maxExtrapolationMs)
        return anchorPositionMs + (elapsed * rate).toLong()
    }
}
