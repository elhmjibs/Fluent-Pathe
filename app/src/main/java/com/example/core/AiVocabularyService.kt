package com.example.core

import android.util.Log
import com.example.data.local.AiCacheDao
import com.example.data.local.AiCacheEntity
import kotlinx.coroutines.CancellationException
import org.json.JSONObject

private const val TAG = "AiVocabularyService"

data class AiWordDetail(
    val term: String,
    val arabicTranslation: String,
    val englishDefinition: String,
    val partOfSpeech: String,
    val ipa: String,
    val difficultyLevel: String,
    val entryType: String,
    val synonyms: List<String>,
    val examples: List<String>,
    val usageNote: String = ""
)

data class AiExtractedWord(
    val term: String,
    val arabicTranslation: String,
    val shortDefinition: String,
    val partOfSpeech: String,
    val difficultyLevel: String
)

sealed interface AiResult<out T> {
    data class Success<T>(val data: T, val fromCache: Boolean = false) : AiResult<T>
    data class Error(val message: String) : AiResult<Nothing>
}

/**
 * Optional Gemini-powered vocabulary assistant over the free Gemini REST API,
 * using the learner's own free key pasted in Settings (x-goog-api-key header).
 *
 * This replaced Firebase AI Logic on 2026-12-28: the app ships without
 * google-services.json, so FirebaseApp was never initialized and every
 * "fetch with AI" failed. No Firebase, no App Check, no embedded key.
 * Without a key (or offline / over quota) callers get a clear [AiResult.Error]
 * and the offline dictionary / manual save flow keeps working.
 * Valid responses are cached locally in Room.
 */
class AiVocabularyService(
    private val aiCacheDao: AiCacheDao,
    private val geminiClient: GeminiClient = GeminiClient(),
    private val apiKeyProvider: suspend () -> String = { "" }
) {

    suspend fun lookupWordDetails(
        term: String,
        contextSentence: String = "",
        forceRefresh: Boolean = false
    ): AiResult<AiWordDetail> {
        val norm = SubtitleParser.normalizeTerm(term)
        val cacheKey = "word:$norm"
        if (!forceRefresh) {
            aiCacheDao.get(cacheKey)?.let { cached ->
                runCatching { parseWordJson(cached.responseJson) }.getOrNull()?.let {
                    return AiResult.Success(it, fromCache = true)
                }
            }
        }

        val prompt = buildWordPrompt(term, contextSentence)
        return when (val result = geminiClient.generateJson(apiKeyProvider(), prompt)) {
            is GeminiClient.Result.Error -> AiResult.Error(result.message)
            is GeminiClient.Result.Success -> try {
                val json = extractJsonObject(result.text)
                val detail = parseWordJson(json)
                aiCacheDao.put(AiCacheEntity(cacheKey = cacheKey, responseJson = json))
                AiResult.Success(detail, fromCache = false)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Word lookup parse failed", e)
                AiResult.Error("AI returned an unreadable answer. Try again, or edit and save manually offline.")
            }
        }
    }

    suspend fun extractUsefulVocabulary(text: String): AiResult<List<AiExtractedWord>> {
        val snippet = text.trim().take(3500)
        if (snippet.length < 15) {
            return AiResult.Error("Not enough text to extract vocabulary.")
        }
        val cacheKey = "extract:${snippet.hashCode()}"
        aiCacheDao.get(cacheKey)?.let { cached ->
            runCatching { parseExtractJson(cached.responseJson) }.getOrNull()?.let {
                return AiResult.Success(it, fromCache = true)
            }
        }

        return when (val result = geminiClient.generateJson(apiKeyProvider(), buildExtractPrompt(snippet))) {
            is GeminiClient.Result.Error -> AiResult.Error(result.message)
            is GeminiClient.Result.Success -> try {
                val json = extractJsonObject(result.text)
                val words = parseExtractJson(json)
                if (words.isEmpty()) {
                    AiResult.Error("AI returned an empty vocabulary list.")
                } else {
                    aiCacheDao.put(AiCacheEntity(cacheKey = cacheKey, responseJson = json))
                    AiResult.Success(words, fromCache = false)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Extract vocab parse failed", e)
                AiResult.Error("AI returned an unreadable answer. Please try again.")
            }
        }
    }

    suspend fun explainTextHelper(cacheKeySuffix: String, prompt: String): AiResult<String> {
        val cacheKey = "helper:$cacheKeySuffix"
        aiCacheDao.get(cacheKey)?.let { cached ->
            if (cached.responseJson.isNotBlank()) {
                return AiResult.Success(cached.responseJson, fromCache = true)
            }
        }
        return when (val result = geminiClient.generate(apiKeyProvider(), prompt)) {
            is GeminiClient.Result.Error -> AiResult.Error(result.message)
            is GeminiClient.Result.Success -> {
                val text = result.text.trim()
                if (text.isBlank()) {
                    AiResult.Error("AI returned an empty explanation.")
                } else {
                    aiCacheDao.put(AiCacheEntity(cacheKey = cacheKey, responseJson = text))
                    AiResult.Success(text, fromCache = false)
                }
            }
        }
    }

    companion object {
        fun buildWordPrompt(term: String, contextSentence: String = ""): String = buildString {
            appendLine("Explain the English vocabulary item \"$term\" for an intermediate learner.")
            if (contextSentence.isNotBlank()) {
                appendLine("Context sentence where it appeared: \"$contextSentence\"")
            }
            appendLine("Keep ALL fields in clear, natural American English EXCEPT arabicTranslation, which must be the concise Arabic translation of ONLY \"$term\".")
            appendLine("Reply with ONLY a JSON object, no markdown, with exactly these fields:")
            appendLine(
                """{"term":"normalized word or phrase","arabicTranslation":"Arabic translation only","englishDefinition":"clear definition","partOfSpeech":"noun|verb|adjective|adverb|phrasal verb|idiom","ipa":"/General American IPA/","difficultyLevel":"Beginner|Intermediate|Upper-Intermediate|Advanced","entryType":"Single Word|Phrasal Verb|Idiom|Expression|Multiword","synonyms":["3 useful synonyms"],"examples":["3 natural example sentences"],"usageNote":"brief usage or grammar note"}"""
            )
        }

        fun buildExtractPrompt(snippet: String): String = """
            Analyze the following English text and select up to 8 genuinely useful vocabulary words, phrasal verbs, or idioms for an intermediate English learner.
            Keep definitions in clear American English. Only arabicTranslation should be in Arabic (word/phrase translation only).
            Reply with ONLY a JSON object, no markdown, shaped exactly like:
            {"words":[{"term":"...","arabicTranslation":"...","shortDefinition":"...","partOfSpeech":"...","difficultyLevel":"Intermediate"}]}

            TEXT:
            $snippet
        """.trimIndent()

        /** Tolerates markdown fences / surrounding prose around the JSON object. */
        fun extractJsonObject(text: String): String {
            val start = text.indexOf('{')
            val end = text.lastIndexOf('}')
            return if (start >= 0 && end > start) text.substring(start, end + 1) else text.trim()
        }

        fun parseWordJson(jsonString: String): AiWordDetail {
            val json = JSONObject(extractJsonObject(jsonString))
            fun stringList(key: String): List<String> {
                val array = json.optJSONArray(key) ?: return emptyList()
                return (0 until array.length())
                    .map { array.optString(it) }
                    .filter { it.isNotBlank() }
                    .take(3)
            }
            return AiWordDetail(
                term = json.optString("term").ifBlank { throw IllegalArgumentException("missing term") },
                arabicTranslation = json.optString("arabicTranslation", ""),
                englishDefinition = json.optString("englishDefinition", ""),
                partOfSpeech = json.optString("partOfSpeech", "word"),
                ipa = json.optString("ipa", ""),
                difficultyLevel = json.optString("difficultyLevel", "Intermediate"),
                entryType = json.optString("entryType", "Single Word"),
                synonyms = stringList("synonyms"),
                examples = stringList("examples"),
                usageNote = json.optString("usageNote", "")
            )
        }

        fun parseExtractJson(jsonString: String): List<AiExtractedWord> {
            val json = JSONObject(extractJsonObject(jsonString))
            val arr = json.optJSONArray("words") ?: return emptyList()
            return (0 until arr.length()).mapNotNull { i ->
                val obj = arr.optJSONObject(i) ?: return@mapNotNull null
                val term = obj.optString("term").trim()
                if (term.isBlank()) null else AiExtractedWord(
                    term = term,
                    arabicTranslation = obj.optString("arabicTranslation", ""),
                    shortDefinition = obj.optString("shortDefinition", ""),
                    partOfSpeech = obj.optString("partOfSpeech", "word"),
                    difficultyLevel = obj.optString("difficultyLevel", "Intermediate")
                )
            }
        }
    }
}
