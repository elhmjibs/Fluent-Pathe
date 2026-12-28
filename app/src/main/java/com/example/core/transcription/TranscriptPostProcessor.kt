package com.example.core.transcription

import org.json.JSONObject

/**
 * Parses raw JSON emitted by `native_transcription.cpp` and produces validated,
 * chronologically ordered [ProcessedCue] lists with honest [TimingProvenance].
 *
 * Does NOT call any cloud API, does NOT invent speech, and does NOT fabricate timestamps.
 */
object TranscriptPostProcessor {

    private val NON_SPEECH_LINE_REGEX = Regex(
        """^\s*(\[(blank_audio|music|applause|laughter|silence|noise|inaudible|sound).*?]|\(.*?\))\s*$""",
        RegexOption.IGNORE_CASE
    )
    private val HAS_SPOKEN_CONTENT_REGEX = Regex("""[\p{L}\p{N}]""")

    fun parseRawJson(jsonString: String): Result<RawWhisperOutput> = runCatching {
        val root = JSONObject(jsonString)
        val segmentsArr = root.optJSONArray("segments")
        val segments = mutableListOf<RawWhisperSegment>()
        if (segmentsArr != null) {
            for (i in 0 until segmentsArr.length()) {
                val segObj = segmentsArr.optJSONObject(i) ?: continue
                val tokensArr = segObj.optJSONArray("tokens")
                val tokens = mutableListOf<RawWhisperToken>()
                if (tokensArr != null) {
                    for (j in 0 until tokensArr.length()) {
                        val tObj = tokensArr.optJSONObject(j) ?: continue
                        tokens.add(
                            RawWhisperToken(
                                text = tObj.optString("text", ""),
                                id = tObj.optInt("id", -1),
                                probability = tObj.optDouble("p", 0.0).toFloat(),
                                timestampProbability = tObj.optDouble("pt", 0.0).toFloat(),
                                timestampProbabilitySum = tObj.optDouble("ptsum", 0.0).toFloat(),
                                startMs = tObj.optLong("t0_ms", -1L),
                                endMs = tObj.optLong("t1_ms", -1L)
                            )
                        )
                    }
                }
                segments.add(
                    RawWhisperSegment(
                        startMs = segObj.optLong("t0_ms", 0L),
                        endMs = segObj.optLong("t1_ms", 0L),
                        text = segObj.optString("text", ""),
                        noSpeechProb = segObj.optDouble("no_speech_prob", 0.0).toFloat(),
                        tokens = tokens
                    )
                )
            }
        }
        RawWhisperOutput(
            language = root.optString("language", "en"),
            autoDetected = root.optBoolean("auto_detected", false),
            durationMs = root.optLong("duration_ms", 0L),
            elapsedMs = root.optLong("elapsed_ms", 0L),
            threadsUsed = root.optInt("threads_used", 2),
            tokenTimestampsEnabled = root.optBoolean("token_timestamps", true),
            modelType = root.optString("model_type", ""),
            whisperVersion = root.optString("whisper_version", "1.9.6"),
            multilingual = root.optBoolean("multilingual", false),
            segments = segments
        )
    }

    fun buildResult(
        raw: RawWhisperOutput,
        modelSpec: ModelSpec
    ): LocalTranscriptionResult {
        val warnings = mutableSetOf<String>()
        val cues = mutableListOf<ProcessedCue>()
        var lastCueEndMs = 0L

        val sortedSegments = raw.segments.sortedBy { it.startMs }
        for (seg in sortedSegments) {
            val cleanedText = cleanSegmentText(seg.text)
            if (cleanedText.isEmpty() || !HAS_SPOKEN_CONTENT_REGEX.containsMatchIn(cleanedText)) {
                continue
            }
            if (NON_SPEECH_LINE_REGEX.matches(cleanedText)) {
                continue
            }
            // Skip near-certain silence hallucination cues if no real speech probability exists
            if (seg.noSpeechProb > 0.95f && cleanedText.split(Regex("\\s+")).size <= 2) {
                continue
            }

            var startMs = seg.startMs.coerceAtLeast(0L)
            var endMs = seg.endMs.coerceAtLeast(startMs)
            if (raw.durationMs > 0L) {
                startMs = startMs.coerceAtMost(raw.durationMs)
                endMs = endMs.coerceAtMost(raw.durationMs)
            }
            if (endMs <= startMs) {
                // Skip invalid zero-length or reversed segment rather than inventing duration
                continue
            }
            if (startMs < lastCueEndMs) {
                startMs = lastCueEndMs.coerceAtMost(endMs)
            }
            lastCueEndMs = maxOf(lastCueEndMs, endMs)

            val wordResult = WordTimestampProcessor.processSegmentTokens(
                segmentText = cleanedText,
                segmentStartMs = startMs,
                segmentEndMs = endMs,
                tokens = seg.tokens,
                tokenTimestampsEnabled = raw.tokenTimestampsEnabled
            )
            wordResult.warning?.let { warnings.add(it) }

            cues.add(
                ProcessedCue(
                    orderIndex = cues.size,
                    startMs = startMs,
                    endMs = endMs,
                    text = cleanedText,
                    provenance = wordResult.provenance,
                    words = wordResult.words
                )
            )
        }

        val overallProvenance = when {
            cues.isEmpty() -> TimingProvenance.UNTIMED
            cues.any { it.provenance == TimingProvenance.ENGINE_TOKEN_DERIVED && it.words.isNotEmpty() } ->
                TimingProvenance.ENGINE_TOKEN_DERIVED
            else -> TimingProvenance.SENTENCE_ONLY
        }

        return LocalTranscriptionResult(
            cues = cues,
            overallProvenance = overallProvenance,
            detectedLanguage = raw.language.ifBlank { "en" },
            autoDetected = raw.autoDetected,
            audioDurationMs = raw.durationMs,
            elapsedMs = raw.elapsedMs,
            modelId = modelSpec.id,
            modelDisplayName = modelSpec.displayName,
            engineVersion = raw.whisperVersion.ifBlank { "1.9.6" },
            warnings = warnings.toList()
        )
    }

    private fun cleanSegmentText(raw: String): String {
        return raw
            .replace(Regex("""<\|[^>]+>"""), "")
            .replace(Regex("""\[_[A-Za-z0-9_]+]"""), "")
            .replace(Regex("""\s+"""), " ")
            .trim()
    }
}
