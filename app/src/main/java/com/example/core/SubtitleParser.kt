package com.example.core

import java.util.Locale
import java.util.regex.Pattern

data class ParsedCue(
    val orderIndex: Int,
    val startMs: Long,
    val endMs: Long,
    val text: String
)

object SubtitleParser {

    private val TIME_SRT_REGEX = Regex(
        """(\d{1,2}):(\d{2}):(\d{2})[,.](\d{1,3})\s*-->\s*(\d{1,2}):(\d{2}):(\d{2})[,.](\d{1,3})"""
    )
    private val TIME_VTT_SHORT_REGEX = Regex(
        """(\d{1,2}):(\d{2})[.](\d{1,3})\s*-->\s*(\d{1,2}):(\d{2})[.](\d{1,3})"""
    )
    private val TAG_REGEX = Regex("""<[^>]+>""")
    private val YOUTUBE_URL_PATTERNS = listOf(
        Pattern.compile("""(?:https?://)?(?:www\.|m\.)?youtube\.com/watch\?.*?v=([a-zA-Z0-9_-]{11})"""),
        Pattern.compile("""(?:https?://)?youtu\.be/([a-zA-Z0-9_-]{11})"""),
        Pattern.compile("""(?:https?://)?(?:www\.|m\.)?youtube\.com/shorts/([a-zA-Z0-9_-]{11})"""),
        Pattern.compile("""(?:https?://)?(?:www\.|m\.)?youtube\.com/embed/([a-zA-Z0-9_-]{11})"""),
        Pattern.compile("""(?:https?://)?(?:www\.|m\.)?youtube\.com/live/([a-zA-Z0-9_-]{11})""")
    )

    fun extractYouTubeVideoId(input: String): String? {
        val trimmed = input.trim()
        for (pattern in YOUTUBE_URL_PATTERNS) {
            val matcher = pattern.matcher(trimmed)
            if (matcher.find()) {
                return matcher.group(1)
            }
        }
        return null
    }

    fun isValidYouTubeUrl(input: String): Boolean = extractYouTubeVideoId(input) != null

    fun extractFirstUrl(text: String): String? {
        val regex = Regex("""https?://\S+""")
        return regex.find(text)?.value?.trimEnd('.', ',', ';', ')')
    }

    fun parseSubtitles(raw: String): List<ParsedCue> {
        val normalized = raw.replace("\r\n", "\n").replace('\r', '\n').trim()
        if (normalized.isBlank()) return emptyList()

        val cues = mutableListOf<ParsedCue>()
        val blocks = normalized.split(Regex("\n\\s*\n"))
        var index = 0

        for (block in blocks) {
            val lines = block.lines().map { it.trim() }.filter { it.isNotEmpty() }
            if (lines.isEmpty()) continue
            if (lines[0].startsWith("WEBVTT", ignoreCase = true) ||
                lines[0].startsWith("NOTE", ignoreCase = true) ||
                lines[0].startsWith("STYLE", ignoreCase = true)
            ) {
                continue
            }

            val timeLineIdx = lines.indexOfFirst {
                TIME_SRT_REGEX.containsMatchIn(it) || TIME_VTT_SHORT_REGEX.containsMatchIn(it)
            }
            if (timeLineIdx == -1) continue

            val timeRange = parseTimeRange(lines[timeLineIdx]) ?: continue
            val textLines = lines.drop(timeLineIdx + 1)
                .map { it.replace(TAG_REGEX, "").trim() }
                .filter { it.isNotEmpty() }
            val text = textLines.joinToString(" ").replace(Regex("\\s+"), " ").trim()
            if (text.isNotEmpty()) {
                cues.add(
                    ParsedCue(
                        orderIndex = index++,
                        startMs = timeRange.first,
                        endMs = timeRange.second,
                        text = text
                    )
                )
            }
        }

        // If no timestamped cues were detected, fall back to splitting plain text lines/sentences
        return if (cues.isNotEmpty()) cues else splitPlainTextToCues(normalized)
    }

    fun splitPlainTextToCues(raw: String): List<ParsedCue> {
        val sentences = splitIntoSentences(raw)
        var cursorMs = 0L
        return sentences.mapIndexed { idx, sentence ->
            val wordCount = sentence.split(Regex("\\s+")).size.coerceAtLeast(3)
            val durationMs = (wordCount * 420L).coerceIn(2200L, 12000L)
            val cue = ParsedCue(
                orderIndex = idx,
                startMs = cursorMs,
                endMs = cursorMs + durationMs,
                text = sentence
            )
            cursorMs += durationMs
            cue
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
        val totalSec = (ms / 1000L).coerceAtLeast(0L)
        val hours = totalSec / 3600L
        val minutes = (totalSec % 3600L) / 60L
        val seconds = totalSec % 60L
        return if (hours > 0) {
            String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.US, "%d:%02d", minutes, seconds)
        }
    }

    private fun parseTimeRange(line: String): Pair<Long, Long>? {
        TIME_SRT_REGEX.find(line)?.let { match ->
            val g = match.groupValues
            val start = toMs(g[1].toLong(), g[2].toLong(), g[3].toLong(), padMs(g[4]))
            val end = toMs(g[5].toLong(), g[6].toLong(), g[7].toLong(), padMs(g[8]))
            return start to end.coerceAtLeast(start + 500L)
        }
        TIME_VTT_SHORT_REGEX.find(line)?.let { match ->
            val g = match.groupValues
            val start = toMs(0L, g[1].toLong(), g[2].toLong(), padMs(g[3]))
            val end = toMs(0L, g[4].toLong(), g[5].toLong(), padMs(g[6]))
            return start to end.coerceAtLeast(start + 500L)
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
