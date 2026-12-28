package com.example.core

import java.util.Locale
import java.util.regex.Pattern

enum class TimingSource {
    /** Real per-word start/end timestamps (e.g. WebVTT inline tags or WhisperX alignment). */
    WORD,
    /** Genuine cue/sentence-level start/end timestamps only (SRT, standard VTT, Whisper segments). */
    SENTENCE,
    /** Plain text with NO genuine media timestamps. */
    UNTIMED
}

enum class SubtitleFormat(val label: String) {
    SRT("SRT"),
    VTT("WebVTT"),
    UNTIMED_TEXT("Plain text (untimed)")
}

enum class SubtitleErrorReason {
    EMPTY_INPUT,
    BINARY_CONTENT,
    UNSUPPORTED_FORMAT,
    INVALID_TIMESTAMPS,
    NO_VALID_CUES
}

data class ParsedWordTiming(
    val orderIndex: Int,
    val word: String,
    val startMs: Long,
    val endMs: Long
)

data class ParsedCue(
    val orderIndex: Int,
    val startMs: Long,
    val endMs: Long,
    val text: String,
    val timingSource: TimingSource = TimingSource.SENTENCE,
    val words: List<ParsedWordTiming> = emptyList()
)

sealed interface SubtitleParseResult {
    data class Success(
        val cues: List<ParsedCue>,
        val format: SubtitleFormat,
        val hasWordTimings: Boolean,
        val warnings: List<String> = emptyList()
    ) : SubtitleParseResult

    data class Error(
        val reason: SubtitleErrorReason,
        val message: String
    ) : SubtitleParseResult
}

object SubtitleParser {

    private const val MIN_INVALID_DURATION_MS = 0L

    private val TIME_SRT_REGEX = Regex(
        """^\s*(-?\d{1,3}):(\d{1,2}):(\d{1,2})[,.](\d{1,3})\s*-->\s*(-?\d{1,3}):(\d{1,2}):(\d{1,2})[,.](\d{1,3})(?:\s.*)?$"""
    )
    private val TIME_VTT_SHORT_REGEX = Regex(
        """^\s*(-?\d{1,2}):(\d{1,2})[.](\d{1,3})\s*-->\s*(-?\d{1,2}):(\d{1,2})[.](\d{1,3})(?:\s.*)?$"""
    )
    private val INLINE_VTT_TAG_REGEX = Regex(
        """<(?:(\d{1,2}):)?(\d{2}):(\d{2})[.](\d{1,3})>"""
    )
    private val INLINE_VTT_SHORT_TAG_REGEX = Regex(
        """<(\d{2}):(\d{2})[.](\d{1,3})>"""
    )
    private val MICRODVD_REGEX = Regex("""^\{\d+\}\{\d+\}.*""")
    private val TAG_REGEX = Regex("""<[^>]+>""")

    private val YOUTUBE_URL_PATTERNS = listOf(
        Pattern.compile("""^(?:https?://)?(?:www\.|m\.|music\.)?youtube\.com/watch\?(?:.*&)?v=([a-zA-Z0-9_-]{11})(?:[&#?].*)?$"""),
        Pattern.compile("""^(?:https?://)?youtu\.be/([a-zA-Z0-9_-]{11})(?:[/?#].*)?$"""),
        Pattern.compile("""^(?:https?://)?(?:www\.|m\.)?youtube\.com/shorts/([a-zA-Z0-9_-]{11})(?:[/?#].*)?$"""),
        Pattern.compile("""^(?:https?://)?(?:www\.|m\.)?youtube\.com/embed/([a-zA-Z0-9_-]{11})(?:[/?#].*)?$"""),
        Pattern.compile("""^(?:https?://)?(?:www\.)?youtube-nocookie\.com/embed/([a-zA-Z0-9_-]{11})(?:[/?#].*)?$"""),
        Pattern.compile("""^(?:https?://)?(?:www\.|m\.)?youtube\.com/live/([a-zA-Z0-9_-]{11})(?:[/?#].*)?$""")
    )

    private val UNSUPPORTED_EXTENSIONS = setOf("ass", "ssa", "sub", "idx", "smi", "sbv", "lrc", "ttml", "dfxp")

    fun extractYouTubeVideoId(input: String): String? {
        val trimmed = input.trim()
        if (trimmed.isEmpty() || trimmed.any { it.isWhitespace() }) return null
        for (pattern in YOUTUBE_URL_PATTERNS) {
            val matcher = pattern.matcher(trimmed)
            if (matcher.matches()) {
                return matcher.group(1)
            }
        }
        return null
    }

    fun isValidYouTubeUrl(input: String): Boolean = extractYouTubeVideoId(input) != null

    fun normalizeYouTubeWatchUrl(videoId: String): String =
        "https://www.youtube.com/watch?v=${videoId.trim()}"

    fun extractFirstUrl(text: String): String? {
        val regex = Regex("""https?://\S+""")
        return regex.find(text)?.value?.trimEnd('.', ',', ';', ')', '"', '\'')
    }

    /**
     * Strict parser that distinguishes SRT, WebVTT (including genuine inline word timestamps),
     * untimed plain text, invalid timestamps, and unsupported subtitle formats.
     * Never fabricates timestamps for untimed text or broken subtitle files.
     */
    fun parseStrict(raw: String, filenameHint: String? = null): SubtitleParseResult {
        val ext = filenameHint?.substringAfterLast('.', "")?.lowercase(Locale.US).orEmpty()
        if (ext in UNSUPPORTED_EXTENSIONS) {
            return SubtitleParseResult.Error(
                reason = SubtitleErrorReason.UNSUPPORTED_FORMAT,
                message = "The .$ext subtitle format is not supported. Please convert it to SRT (.srt) or WebVTT (.vtt)."
            )
        }

        if (raw.isBlank()) {
            return SubtitleParseResult.Error(
                reason = SubtitleErrorReason.EMPTY_INPUT,
                message = "The transcript or subtitle input is empty."
            )
        }

        if (looksBinary(raw)) {
            return SubtitleParseResult.Error(
                reason = SubtitleErrorReason.BINARY_CONTENT,
                message = "This file does not appear to be readable UTF-8 text or subtitles."
            )
        }

        // Remove UTF-8 BOM if present and normalize newlines
        val normalized = raw
            .removePrefix("\uFEFF")
            .replace("\r\n", "\n")
            .replace('\r', '\n')
            .trim()

        val firstLine = normalized.lineSequence().firstOrNull { it.isNotBlank() }?.trim().orEmpty()
        if (firstLine.equals("[Script Info]", ignoreCase = true) ||
            normalized.contains("\n[Events]", ignoreCase = true) ||
            normalized.contains("\nDialogue:", ignoreCase = true)
        ) {
            return SubtitleParseResult.Error(
                reason = SubtitleErrorReason.UNSUPPORTED_FORMAT,
                message = "ASS/SSA subtitle files are not supported yet. Please export as SRT or WebVTT."
            )
        }

        if (MICRODVD_REGEX.matches(firstLine)) {
            return SubtitleParseResult.Error(
                reason = SubtitleErrorReason.UNSUPPORTED_FORMAT,
                message = "MicroDVD (.sub) frame-based subtitles are not supported. Please use SRT or WebVTT."
            )
        }

        val isWebVtt = firstLine.startsWith("WEBVTT", ignoreCase = true) || ext == "vtt"
        val hasArrowLines = normalized.lineSequence().any { it.contains("-->") }
        val expectsTimedSubtitles = isWebVtt || ext == "srt" || hasArrowLines

        if (!expectsTimedSubtitles) {
            val untimed = splitPlainTextToCues(normalized)
            return if (untimed.isEmpty()) {
                SubtitleParseResult.Error(
                    reason = SubtitleErrorReason.NO_VALID_CUES,
                    message = "No readable sentences were found in that text."
                )
            } else {
                SubtitleParseResult.Success(
                    cues = untimed,
                    format = SubtitleFormat.UNTIMED_TEXT,
                    hasWordTimings = false,
                    warnings = listOf(
                        "Plain text has no timestamps. Playback auto-sync is disabled until an SRT/VTT file or aligned transcript is attached."
                    )
                )
            }
        }

        val cues = mutableListOf<ParsedCue>()
        val warnings = mutableListOf<String>()
        var invalidTimestampCount = 0
        var outOfOrderCount = 0
        var prevStartMs = -1L
        val blocks = normalized.split(Regex("\n\\s*\n"))
        var index = 0

        for (block in blocks) {
            val lines = block.lines().map { it.trim() }.filter { it.isNotEmpty() }
            if (lines.isEmpty()) continue
            val header = lines[0]
            if (header.startsWith("WEBVTT", ignoreCase = true) ||
                header.startsWith("NOTE", ignoreCase = true) ||
                header.startsWith("STYLE", ignoreCase = true) ||
                header.startsWith("REGION", ignoreCase = true)
            ) {
                continue
            }

            val timeLineIdx = lines.indexOfFirst { it.contains("-->") }
            if (timeLineIdx == -1) continue

            val timeResult = parseTimeRangeStrict(lines[timeLineIdx])
            if (timeResult == null) {
                invalidTimestampCount++
                continue
            }

            val (startMs, endMs) = timeResult
            if (startMs < 0L || endMs <= startMs || (endMs - startMs) <= MIN_INVALID_DURATION_MS) {
                invalidTimestampCount++
                continue
            }

            if (prevStartMs > startMs) {
                outOfOrderCount++
            }
            prevStartMs = startMs

            val rawCueLines = lines.drop(timeLineIdx + 1)
            val rawCueText = rawCueLines.joinToString(" ").replace(Regex("\\s+"), " ").trim()
            val cleanText = rawCueLines
                .map { it.replace(TAG_REGEX, "").trim() }
                .filter { it.isNotEmpty() }
                .joinToString(" ")
                .replace(Regex("\\s+"), " ")
                .trim()

            if (cleanText.isEmpty()) continue

            val inlineWords = if (isWebVtt) {
                parseInlineVttWordTimings(rawCueText, startMs, endMs)
            } else {
                emptyList()
            }

            val timingSource = if (inlineWords.isNotEmpty()) TimingSource.WORD else TimingSource.SENTENCE

            cues.add(
                ParsedCue(
                    orderIndex = index++,
                    startMs = startMs,
                    endMs = endMs,
                    text = cleanText,
                    timingSource = timingSource,
                    words = inlineWords
                )
            )
        }

        if (cues.isEmpty()) {
            return if (invalidTimestampCount > 0) {
                SubtitleParseResult.Error(
                    reason = SubtitleErrorReason.INVALID_TIMESTAMPS,
                    message = "Found $invalidTimestampCount subtitle cue(s) with invalid or reversed timestamps. Expected HH:MM:SS,mmm --> HH:MM:SS,mmm."
                )
            } else {
                SubtitleParseResult.Error(
                    reason = SubtitleErrorReason.NO_VALID_CUES,
                    message = "No valid subtitle cues were found in this ${if (isWebVtt) "WebVTT" else "SRT"} file."
                )
            }
        }

        if (invalidTimestampCount > 0) {
            warnings.add("Skipped $invalidTimestampCount cue(s) with invalid timestamps.")
        }
        if (outOfOrderCount > 0) {
            warnings.add("$outOfOrderCount cue(s) appeared out of chronological order and were sorted by start time.")
            cues.sortBy { it.startMs }
            cues.forEachIndexed { i, c -> cues[i] = c.copy(orderIndex = i) }
        }

        val hasWordTimings = cues.any { it.words.isNotEmpty() }
        return SubtitleParseResult.Success(
            cues = cues,
            format = if (isWebVtt) SubtitleFormat.VTT else SubtitleFormat.SRT,
            hasWordTimings = hasWordTimings,
            warnings = warnings
        )
    }

    /** Convenience wrapper returning cues when valid, or empty list on error. */
    fun parseSubtitles(raw: String): List<ParsedCue> {
        return when (val result = parseStrict(raw)) {
            is SubtitleParseResult.Success -> result.cues
            is SubtitleParseResult.Error -> emptyList()
        }
    }

    /**
     * Extracts genuine inline WebVTT word-level timestamps such as:
     * `Hello <00:00:01.200><c>world</c> <00:00:01.600><c>today</c>`
     * Returns emptyList() unless real inline timestamps exist and map cleanly to words.
     */
    private fun parseInlineVttWordTimings(
        rawCueText: String,
        cueStartMs: Long,
        cueEndMs: Long
    ): List<ParsedWordTiming> {
        if (!INLINE_VTT_TAG_REGEX.containsMatchIn(rawCueText) &&
            !INLINE_VTT_SHORT_TAG_REGEX.containsMatchIn(rawCueText)
        ) {
            return emptyList()
        }

        val markerRegex = Regex(
            """<(?:(\d{1,2}):)?(\d{2}):(\d{2})[.](\d{1,3})>|<(?:(\d{2}):(\d{2})[.](\d{1,3}))>"""
        )
        val matches = markerRegex.findAll(rawCueText).toList()
        if (matches.isEmpty()) return emptyList()

        val rawSegments = mutableListOf<Pair<Long, String>>()
        var cursor = 0
        var segmentStart = cueStartMs

        for (match in matches) {
            val chunk = rawCueText.substring(cursor, match.range.first)
                .replace(TAG_REGEX, "")
                .trim()
            if (chunk.isNotEmpty()) {
                rawSegments.add(segmentStart to chunk)
            }
            val parsedMs = parseInlineMatchMs(match) ?: return emptyList()
            segmentStart = parsedMs.coerceIn(cueStartMs, cueEndMs)
            cursor = match.range.last + 1
        }

        val tail = rawCueText.substring(cursor)
            .replace(TAG_REGEX, "")
            .trim()
        if (tail.isNotEmpty()) {
            rawSegments.add(segmentStart to tail)
        }

        if (rawSegments.isEmpty()) return emptyList()

        val result = mutableListOf<ParsedWordTiming>()
        var wordOrder = 0
        for (i in rawSegments.indices) {
            val (segStart, text) = rawSegments[i]
            val segEnd = rawSegments.getOrNull(i + 1)?.first?.coerceAtLeast(segStart) ?: cueEndMs
            val tokens = tokenizeWords(text)
            if (tokens.isEmpty()) continue
            // Only emit genuine timestamps when a single token maps to a single timestamp marker.
            // If multiple words share one marker, avoid fabricating per-word splits.
            if (tokens.size > 1) {
                return emptyList()
            }
            result.add(
                ParsedWordTiming(
                    orderIndex = wordOrder++,
                    word = tokens.first(),
                    startMs = segStart,
                    endMs = segEnd.coerceAtLeast(segStart + 50L).coerceAtMost(cueEndMs.coerceAtLeast(segStart + 50L))
                )
            )
        }
        return if (result.size >= 2) result else emptyList()
    }

    private fun parseInlineMatchMs(match: MatchResult): Long? {
        val g = match.groupValues
        return if (g[2].isNotEmpty() && g[3].isNotEmpty() && g[4].isNotEmpty()) {
            val h = g[1].toLongOrNull() ?: 0L
            val m = g[2].toLongOrNull() ?: return null
            val s = g[3].toLongOrNull() ?: return null
            val ms = padMs(g[4])
            if (m >= 60 || s >= 60) null else toMs(h, m, s, ms)
        } else if (g[5].isNotEmpty() && g[6].isNotEmpty() && g[7].isNotEmpty()) {
            val m = g[5].toLongOrNull() ?: return null
            val s = g[6].toLongOrNull() ?: return null
            val ms = padMs(g[7])
            if (m >= 60 || s >= 60) null else toMs(0L, m, s, ms)
        } else {
            null
        }
    }

    /**
     * Splits untimed plain text into readable sentence units without fabricating timestamps.
     */
    fun splitPlainTextToCues(raw: String): List<ParsedCue> {
        val sentences = splitIntoSentences(raw)
        return sentences.mapIndexed { idx, sentence ->
            ParsedCue(
                orderIndex = idx,
                startMs = -1L,
                endMs = -1L,
                text = sentence,
                timingSource = TimingSource.UNTIMED,
                words = emptyList()
            )
        }
    }

    fun splitIntoSentences(text: String): List<String> {
        val cleaned = text.replace("\r\n", "\n").replace('\r', '\n').trim()
        if (cleaned.isBlank()) return emptyList()

        val result = mutableListOf<String>()
        val paragraphs = cleaned.split(Regex("\n+")).map { it.trim() }.filter { it.isNotEmpty() }
        val sentenceRegex = Regex("""(?<=[.!?])\s+(?=[A-Z0-9"“‘'])""")

        for (para in paragraphs) {
            val parts = para.split(sentenceRegex).map { it.trim() }.filter { it.isNotEmpty() }
            result.addAll(parts)
        }
        return result
    }

    fun tokenizeWords(sentence: String): List<String> {
        return sentence.split(Regex("\\s+")).filter { it.isNotBlank() }
    }

    fun cleanWord(rawToken: String): String {
        return rawToken
            .trim()
            .trim { !it.isLetterOrDigit() && it != '\'' && it != '-' }
            .trimEnd('\'', '-')
            .trimStart('\'', '-')
    }

    fun normalizeTerm(term: String): String {
        return term.trim().lowercase(Locale.US).replace(Regex("\\s+"), " ")
    }

    fun formatTimestamp(ms: Long): String {
        if (ms < 0L) return "--:--"
        val totalSec = ms / 1000L
        val hours = totalSec / 3600L
        val minutes = (totalSec % 3600L) / 60L
        val seconds = totalSec % 60L
        return if (hours > 0) {
            String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.US, "%d:%02d", minutes, seconds)
        }
    }

    private fun looksBinary(raw: String): Boolean {
        val sample = raw.take(512)
        if (sample.isEmpty()) return false
        var controlCount = 0
        for (ch in sample) {
            if (ch == '\u0000') return true
            if (ch.code < 0x20 && ch != '\n' && ch != '\r' && ch != '\t') {
                controlCount++
            }
        }
        return controlCount > sample.length * 0.1
    }

    private fun parseTimeRangeStrict(line: String): Pair<Long, Long>? {
        TIME_SRT_REGEX.find(line)?.let { match ->
            val g = match.groupValues
            val sh = g[1].toLongOrNull() ?: return null
            val sm = g[2].toLongOrNull() ?: return null
            val ss = g[3].toLongOrNull() ?: return null
            val sms = padMs(g[4])
            val eh = g[5].toLongOrNull() ?: return null
            val em = g[6].toLongOrNull() ?: return null
            val es = g[7].toLongOrNull() ?: return null
            val ems = padMs(g[8])
            if (sh < 0 || eh < 0 || sm !in 0..59 || ss !in 0..59 || em !in 0..59 || es !in 0..59) {
                return null
            }
            return toMs(sh, sm, ss, sms) to toMs(eh, em, es, ems)
        }
        TIME_VTT_SHORT_REGEX.find(line)?.let { match ->
            val g = match.groupValues
            val sm = g[1].toLongOrNull() ?: return null
            val ss = g[2].toLongOrNull() ?: return null
            val sms = padMs(g[3])
            val em = g[4].toLongOrNull() ?: return null
            val es = g[5].toLongOrNull() ?: return null
            val ems = padMs(g[6])
            if (sm !in 0..59 || ss !in 0..59 || em !in 0..59 || es !in 0..59) {
                return null
            }
            return toMs(0L, sm, ss, sms) to toMs(0L, em, es, ems)
        }
        return null
    }

    private fun padMs(raw: String): Long {
        val normalized = raw.padEnd(3, '0').take(3)
        return normalized.toLongOrNull() ?: 0L
    }

    private fun toMs(hours: Long, minutes: Long, seconds: Long, millis: Long): Long {
        return hours * 3_600_000L + minutes * 60_000L + seconds * 1_000L + millis
    }
}
