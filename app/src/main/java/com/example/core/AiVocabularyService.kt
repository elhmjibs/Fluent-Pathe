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
    val usageNote: String = "",
    /** Honest source label shown in UI, e.g. "Gemini AI", "Free dictionary + Arabic translation". */
    val source: String = ""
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
    private val apiKeyProvider: suspend () -> String = { "" },
    private val freeDictionary: FreeDictionaryClient = FreeDictionaryClient()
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

        // Layered, flexible lookup — always return something useful:
        // 1) Gemini AI with the learner's free key (richest, context-aware)
        // 2) Free no-key dictionary (definition/IPA/examples) + free Arabic
        //    translation (MyMemory)
        // 3) Built-in offline lexicon
        // Diagnostics from failed layers are kept so the learner can report
        // exactly what happened (HTTP code / reason) instead of "not working".
        val diagnostics = mutableListOf<String>()
        val apiKey = apiKeyProvider()
        if (apiKey.isNotBlank()) {
            val prompt = buildWordPrompt(term, contextSentence)
            when (val result = geminiClient.generateJson(apiKey, prompt)) {
                is GeminiClient.Result.Success -> try {
                    val json = extractJsonObject(result.text)
                    val detail = parseWordJson(json).copy(source = "Gemini AI")
                    aiCacheDao.put(AiCacheEntity(cacheKey = cacheKey, responseJson = detailToJson(detail)))
                    return AiResult.Success(detail, fromCache = false)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.e(TAG, "Word lookup parse failed", e)
                    diagnostics.add("Gemini AI: unreadable answer")
                }
            is GeminiClient.Result.Error -> diagnostics.add("Gemini AI: ${result.message}")
            }
        } else {
            diagnostics.add("Gemini AI: no key in Settings")
        }

        val freeEntry = freeDictionary.lookup(term)
        val arabic = freeDictionary.translateToArabic(term)
        val offline = OfflineLexicon.lookup(term)
        if (freeEntry != null || arabic != null || offline != null) {
            val sources = mutableListOf<String>()
            if (freeEntry != null) sources.add("Free dictionary")
            if (arabic != null) sources.add("Arabic translation (MyMemory)")
            if (freeEntry == null && arabic == null && offline != null) sources.add("Offline glossary")
            val detail = AiWordDetail(
                term = offline?.term ?: term.trim(),
                arabicTranslation = arabic ?: offline?.arabicTranslation.orEmpty(),
                englishDefinition = freeEntry?.definition?.takeIf { it.isNotBlank() }
                    ?: offline?.englishDefinition.orEmpty(),
                partOfSpeech = freeEntry?.partOfSpeech?.takeIf { it.isNotBlank() }
                    ?: offline?.partOfSpeech ?: "word",
                ipa = freeEntry?.ipa?.takeIf { it.isNotBlank() } ?: offline?.ipa.orEmpty(),
                difficultyLevel = offline?.difficultyLevel ?: "Intermediate",
                entryType = offline?.entryType
                    ?: if (term.trim().contains(' ')) "Expression" else "Single Word",
                synonyms = freeEntry?.synonyms?.takeIf { it.isNotEmpty() } ?: offline?.synonyms.orEmpty(),
                examples = freeEntry?.examples?.takeIf { it.isNotEmpty() } ?: offline?.examples.orEmpty(),
                usageNote = if (diagnostics.isEmpty()) "" else diagnostics.joinToString("; "),
                source = sources.joinToString(" + ")
            )
            if (detail.englishDefinition.isNotBlank() || detail.arabicTranslation.isNotBlank()) {
                aiCacheDao.put(AiCacheEntity(cacheKey = cacheKey, responseJson = detailToJson(detail)))
                return AiResult.Success(detail, fromCache = false)
            }
        }

        return AiResult.Error(
            "Could not get word info. " + diagnostics.joinToString("; ") +
                ". Check your connection, or add a free Gemini key in Settings. " +
                "You can still type the meaning and save the word."
        )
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
                usageNote = json.optString("usageNote", ""),
                source = json.optString("source", "")
            )
        }

        fun detailToJson(detail: AiWordDetail): String = JSONObject().apply {
            put("term", detail.term)
            put("arabicTranslation", detail.arabicTranslation)
            put("englishDefinition", detail.englishDefinition)
            put("partOfSpeech", detail.partOfSpeech)
            put("ipa", detail.ipa)
            put("difficultyLevel", detail.difficultyLevel)
            put("entryType", detail.entryType)
            put("synonyms", org.json.JSONArray(detail.synonyms))
            put("examples", org.json.JSONArray(detail.examples))
            put("usageNote", detail.usageNote)
            put("source", detail.source)
        }.toString()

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
