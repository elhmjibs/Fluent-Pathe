package com.example

import com.example.core.FreeDictionaryClient
import com.example.core.PositionInterpolator
import com.example.core.TranscriptTiming
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

// Robolectric runner: FreeDictionaryClient parsing uses org.json, which is
// stubbed ("not mocked") in plain JVM unit tests. Same pattern as
// GeminiAiVoiceFixTest.
@RunWith(RobolectricTestRunner::class)
class TranscriptSyncFixTest {

    @Test
    fun estimatedTimings_coverCueContiguously_longerWordsGetMoreTime() {
        val tokens = listOf("I", "really", "love", "extraordinary", "things.")
        val timings = TranscriptTiming.estimateWordTimings(tokens, 1_000L, 5_000L)
        assertEquals(tokens.size, timings.size)
        assertEquals(1_000L, timings.first().startMs)
        assertEquals(5_000L, timings.last().endMs)
        for (i in 0 until timings.lastIndex) {
            assertEquals(timings[i].endMs, timings[i + 1].startMs)
        }
        val short = timings[0].endMs - timings[0].startMs
        val long = timings[3].endMs - timings[3].startMs
        assertTrue("long word should get more time", long > short * 2)
    }

    @Test
    fun estimatedActiveWord_boundaries() {
        val tokens = listOf("hello", "beautiful", "world")
        assertEquals(-1, TranscriptTiming.estimatedActiveWordIndex(tokens, 2_000L, 5_000L, 1_999L))
        assertEquals(0, TranscriptTiming.estimatedActiveWordIndex(tokens, 2_000L, 5_000L, 2_000L))
        assertEquals(2, TranscriptTiming.estimatedActiveWordIndex(tokens, 2_000L, 5_000L, 4_999L))
        assertEquals(-1, TranscriptTiming.estimatedActiveWordIndex(tokens, 2_000L, 5_000L, 5_001L))
        assertEquals(-1, TranscriptTiming.estimatedActiveWordIndex(emptyList(), 0L, 1_000L, 500L))
    }

    @Test
    fun chunkSplitting_breaksAtPunctuationAndMaxWords() {
        val tokens = "one two three four, five six seven eight nine ten eleven twelve".split(" ")
        val chunks = TranscriptTiming.splitIntoChunks(tokens, maxWords = 8)
        assertEquals(listOf(0..3, 4..11), chunks)
        assertTrue(TranscriptTiming.splitIntoChunks(emptyList()).isEmpty())
        assertEquals(listOf(0..1), TranscriptTiming.splitIntoChunks(listOf("hi", "there")))
    }

    @Test
    fun effectivePosition_appliesOffsetLeadInAndClamps() {
        assertEquals(1_200L, TranscriptTiming.effectivePositionMs(1_000L, 0))
        assertEquals(700L, TranscriptTiming.effectivePositionMs(1_000L, -500))
        assertEquals(1_700L, TranscriptTiming.effectivePositionMs(1_000L, 500))
        // Offset clamped to +/-2s, result never negative.
        assertEquals(3_200L, TranscriptTiming.effectivePositionMs(1_000L, 99_000))
        assertEquals(0L, TranscriptTiming.effectivePositionMs(0L, -2_000))
    }

    @Test
    fun interpolator_advancesWhilePlaying_freezesOnPause_capsExtrapolation() {
        val interp = PositionInterpolator(maxExtrapolationMs = 1_500L)
        interp.anchor(positionMs = 10_000L, wallMs = 1_000L, isPlaying = true, playbackRate = 1.0f)
        assertEquals(10_500L, interp.positionAt(1_500L))
        // Cap: a stalled player cannot run away.
        assertEquals(11_500L, interp.positionAt(60_000L))
        interp.setPlaying(false, wallMs = 1_500L)
        assertEquals(10_500L, interp.positionAt(9_000L))
        interp.setPlaying(true, wallMs = 9_000L)
        assertEquals(11_000L, interp.positionAt(9_500L))
    }

    @Test
    fun interpolator_rateChangesAndSeekReanchor() {
        val interp = PositionInterpolator()
        interp.anchor(0L, wallMs = 0L, isPlaying = true, playbackRate = 1.5f)
        assertEquals(1_500L, interp.positionAt(1_000L))
        interp.setRate(0.75f, wallMs = 1_000L)
        assertEquals(2_250L, interp.positionAt(2_000L))
        // Seek: re-anchor jumps immediately.
        interp.anchor(60_000L, wallMs = 2_000L, isPlaying = true, playbackRate = 0.75f)
        assertEquals(60_000L, interp.positionAt(2_000L))
        assertEquals(60_750L, interp.positionAt(3_000L))
    }

    @Test
    fun freeDictionary_parse() {
        val json = """
        [{"word":"improve","phonetic":"/ɪmˈpruːv/",
          "phonetics":[{"text":"/ɪmˈpruːv/"}],
          "meanings":[{"partOfSpeech":"verb",
            "synonyms":["enhance","better"],
            "definitions":[{"definition":"To make something better.",
                             "example":"I want to improve my English.",
                             "synonyms":["upgrade"]}]}]}]
        """.trimIndent()
        val entry = FreeDictionaryClient.parseDictionaryResponse(json)!!
        assertEquals("To make something better.", entry.definition)
        assertEquals("verb", entry.partOfSpeech)
        assertEquals("/ɪmˈpruːv/", entry.ipa)
        assertTrue(entry.synonyms.contains("enhance"))
        assertEquals(listOf("I want to improve my English."), entry.examples)
        assertNull(FreeDictionaryClient.parseDictionaryResponse("[]"))
        assertNull(FreeDictionaryClient.parseDictionaryResponse("not json"))
    }

    @Test
    fun myMemory_parse_rejectsQuotaAndEcho() {
        val ok = """{"responseData":{"translatedText":"يُحسِّن","match":0.9},"responseStatus":200}"""
        assertEquals("يُحسِّن", FreeDictionaryClient.parseMyMemoryResponse(ok, "improve"))
        val quota = """{"responseData":{"translatedText":"MYMEMORY WARNING: YOU USED ALL AVAILABLE FREE TRANSLATIONS"},"responseStatus":200}"""
        assertNull(FreeDictionaryClient.parseMyMemoryResponse(quota, "improve"))
        val echo = """{"responseData":{"translatedText":"improve"},"responseStatus":200}"""
        assertNull(FreeDictionaryClient.parseMyMemoryResponse(echo, "improve"))
        val bad = """{"responseData":{"translatedText":"x"},"responseStatus":403}"""
        assertNull(FreeDictionaryClient.parseMyMemoryResponse(bad, "improve"))
    }
}
