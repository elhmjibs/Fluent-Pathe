package com.example

import com.example.core.AiVocabularyService
import com.example.core.GeminiClient
import com.example.core.VoiceSelection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Regression tests for the 2026-12-28 fixes:
 *  - word "fetch with AI" no longer needs Firebase (Gemini REST + own key),
 *  - clearer errors when there is no key / quota is hit,
 *  - more human voice selection, chunking, and Gemini AI-voice payloads.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class GeminiAiVoiceFixTest {

    @Test
    fun wordPrompt_asksForJsonWithArabicOnlyTranslation() {
        val prompt = AiVocabularyService.buildWordPrompt("reluctant", "She was reluctant to speak.")
        assertTrue(prompt.contains("\"reluctant\""))
        assertTrue(prompt.contains("She was reluctant to speak."))
        assertTrue(prompt.contains("arabicTranslation"))
        assertTrue(prompt.contains("ONLY a JSON object"))
    }

    @Test
    fun parseWordJson_toleratesMarkdownFences() {
        val detail = AiVocabularyService.parseWordJson(
            """
            ```json
            {"term":"reluctant","arabicTranslation":"متردد","englishDefinition":"unwilling and hesitant",
             "partOfSpeech":"adjective","ipa":"/rɪˈlʌktənt/","difficultyLevel":"Intermediate",
             "entryType":"Single Word","synonyms":["hesitant","unwilling","loath"],
             "examples":["She was reluctant to speak.","He gave a reluctant nod.","They were reluctant to leave."],
             "usageNote":"reluctant to + verb"}
            ```
            """.trimIndent()
        )
        assertEquals("reluctant", detail.term)
        assertEquals("متردد", detail.arabicTranslation)
        assertEquals(3, detail.synonyms.size)
        assertEquals(3, detail.examples.size)
    }

    @Test
    fun parseExtractJson_skipsBlankTerms() {
        val words = AiVocabularyService.parseExtractJson(
            """{"words":[{"term":"steady","arabicTranslation":"ثابت","shortDefinition":"firm","partOfSpeech":"adjective","difficultyLevel":"Intermediate"},{"term":"  "}]}"""
        )
        assertEquals(1, words.size)
        assertEquals("steady", words[0].term)
    }

    @Test
    fun jsonRequest_usesJsonMimeTypeAndEscapesPrompt() {
        val body = GeminiClient.buildJsonRequestJson("Explain \"steady\"\nplease")
        assertTrue(body.contains("\"responseMimeType\":\"application/json\""))
        assertTrue(body.contains("\\\"steady\\\""))
        assertTrue(body.contains("\\n"))
    }

    @Test
    fun httpErrors_areClearAndActionable() {
        assertTrue(GeminiClient.errorMessageForHttp(403).contains("Settings"))
        assertTrue(GeminiClient.errorMessageForHttp(429).contains("quota"))
        assertTrue(GeminiClient.errorMessageForHttp(404).contains("404"))
        assertTrue(GeminiClient.NO_KEY_MESSAGE.contains("aistudio.google.com"))
        assertTrue(GeminiClient.NO_KEY_MESSAGE.contains("Offline"))
    }

    @Test
    fun speechRequest_andAudioExtraction() {
        val body = GeminiClient.buildSpeechRequestJson("Hello Hisham.", "Kore")
        assertTrue(body.contains("\"responseModalities\":[\"AUDIO\"]"))
        assertTrue(body.contains("\"voiceName\":\"Kore\""))

        val payload = """{"candidates":[{"content":{"parts":[{"inlineData":{"mimeType":"audio/L16;codec=pcm;rate=24000","data":"aGVsbG8="}}]}}]}"""
        assertEquals("aGVsbG8=", GeminiClient.extractInlineAudioBase64(payload))
        assertNull(GeminiClient.extractInlineAudioBase64("""{"candidates":[]}"""))
    }

    @Test
    fun pcmToWav_writesPlayableHeader() {
        val wav = GeminiClient.pcmToWav(ByteArray(4800))
        assertEquals(44 + 4800, wav.size)
        assertEquals("RIFF", String(wav.copyOfRange(0, 4)))
        assertEquals("WAVE", String(wav.copyOfRange(8, 12)))
        assertEquals("data", String(wav.copyOfRange(36, 40)))
    }

    @Test
    fun voiceSelection_prefersNaturalUsNetworkVoice() {
        val roboticOffline = VoiceSelection.VoiceInfo(
            name = "en-us-x-sfg-local", language = "en", country = "US",
            networkRequired = false, quality = 200
        )
        val naturalNetwork = VoiceSelection.VoiceInfo(
            name = "en-us-x-tpd-network", language = "en", country = "US",
            networkRequired = true, quality = 400
        )
        val british = VoiceSelection.VoiceInfo(
            name = "en-gb-x-gba-network", language = "en", country = "GB",
            networkRequired = true, quality = 400
        )
        val notInstalled = VoiceSelection.VoiceInfo(
            name = "en-us-neural", language = "en", country = "US",
            networkRequired = true, quality = 500, notInstalled = true
        )
        val picked = VoiceSelection.pickBest(
            listOf(roboticOffline, british, notInstalled, naturalNetwork), preferUs = true
        )
        assertEquals("en-us-x-tpd-network", picked?.name)

        // Learner's explicit choice wins when installed.
        val chosen = VoiceSelection.pickBest(
            listOf(roboticOffline, naturalNetwork), preferUs = true,
            preferredName = "en-us-x-sfg-local"
        )
        assertEquals("en-us-x-sfg-local", chosen?.name)
        assertNotNull(chosen)
    }

    @Test
    fun chunkForSpeech_splitsLongTextAtSentences() {
        val text = (1..8).joinToString(" ") { "Sentence number $it is a simple English sentence for practice." }
        val chunks = VoiceSelection.chunkForSpeech(text, maxChars = 120)
        assertTrue(chunks.size > 1)
        assertTrue(chunks.all { it.length <= 130 })
        assertEquals(listOf("Hello."), VoiceSelection.chunkForSpeech("  Hello.  "))
        assertTrue(VoiceSelection.chunkForSpeech("   ").isEmpty())
    }
}
