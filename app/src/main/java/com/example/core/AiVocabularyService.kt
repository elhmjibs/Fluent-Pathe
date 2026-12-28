package com.example.core

import android.util.Log
import com.example.data.local.AiCacheDao
import com.example.data.local.AiCacheEntity
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout
import org.json.JSONObject

private const val TAG = "AiVocabularyService"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L

private val TRANSIENT_HTTP_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded"
)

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
 * Optional Gemini-powered assistant backed by Firebase AI Logic.
 * No API key is embedded in the APK. Valid responses are cached locally in Room.
 */
class AiVocabularyService(private val aiCacheDao: AiCacheDao) {

    private val wordSchema = Schema.obj(
        properties = mapOf(
            "term" to Schema.string(description = "Normalized English word or phrase"),
            "arabicTranslation" to Schema.string(description = "Concise, accurate Arabic translation of ONLY this word or phrase"),
            "englishDefinition" to Schema.string(description = "Clear American English definition suitable for an intermediate learner"),
            "partOfSpeech" to Schema.string(description = "noun, verb, adjective, adverb, phrasal verb, or idiom"),
            "ipa" to Schema.string(description = "General American IPA pronunciation inside slashes"),
            "difficultyLevel" to Schema.enumeration(listOf("Beginner", "Intermediate", "Upper-Intermediate", "Advanced")),
            "entryType" to Schema.enumeration(listOf("Single Word", "Phrasal Verb", "Idiom", "Expression", "Multiword")),
            "synonyms" to Schema.array(items = Schema.string(), description = "Three useful English synonyms"),
            "examples" to Schema.array(items = Schema.string(), description = "Three natural American English example sentences"),
            "usageNote" to Schema.string(description = "Brief usage or grammar note in English")
        ),
        optionalProperties = listOf("usageNote")
    )

    private val extractSchema = Schema.obj(
        properties = mapOf(
            "words" to Schema.array(
                items = Schema.obj(
                    properties = mapOf(
                        "term" to Schema.string(),
                        "arabicTranslation" to Schema.string(),
                        "shortDefinition" to Schema.string(),
                        "partOfSpeech" to Schema.string(),
                        "difficultyLevel" to Schema.string()
                    )
                ),
                description = "Up to 8 useful intermediate/upper-intermediate English words, idioms, or phrasal verbs from the text"
            )
        )
    )

    private fun structuredConfig(schema: Schema, level: ThinkingLevel, maxTokens: Int = 4096) =
        generationConfig {
            responseMimeType = "application/json"
            responseSchema = schema
            maxOutputTokens = maxTokens
            thinkingConfig = thinkingConfig { thinkingLevel = level }
        }

    private fun textConfig(level: ThinkingLevel) = generationConfig {
        maxOutputTokens = 2048
        thinkingConfig = thinkingConfig { thinkingLevel = level }
    }

    private val primaryWordModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-4-hydrogen",
            generationConfig = structuredConfig(wordSchema, ThinkingLevel.LOW)
        )
    }

    private val fallbackWordModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.5-flash-lite",
            generationConfig = structuredConfig(wordSchema, ThinkingLevel.MINIMAL)
        )
    }

    private val primaryExtractModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-4-hydrogen",
            generationConfig = structuredConfig(extractSchema, ThinkingLevel.LOW, maxTokens = 4096)
        )
    }

    private val fallbackExtractModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.5-flash-lite",
            generationConfig = structuredConfig(extractSchema, ThinkingLevel.MINIMAL, maxTokens = 4096)
        )
    }

    private val primaryTextModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-4-hydrogen",
            generationConfig = textConfig(ThinkingLevel.LOW)
        )
    }

    private val fallbackTextModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.5-flash-lite",
            generationConfig = textConfig(ThinkingLevel.MINIMAL)
        )
    }

    private fun isTransientFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) return true
        if (e is ServerException) {
            val msg = e.message.orEmpty().lowercase()
            if ("app check" in msg || NON_TRANSIENT_HTTP_REGEX.containsMatchIn(msg)) return false
            return TRANSIENT_HTTP_REGEX.containsMatchIn(msg) ||
                TRANSIENT_PHRASES.any { it in msg }
        }
        return false
    }

    private suspend fun <T> runWithFallback(
        primary: GenerativeModel,
        fallback: GenerativeModel,
        block: suspend (GenerativeModel) -> T
    ): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primary) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary AI model timed out; failing over to flash-lite", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientFailure(e)) throw e
            Log.w(TAG, "Primary AI model hit transient error; failing over to flash-lite", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallback) }
    }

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

        val prompt = buildString {
            appendLine("Explain the English vocabulary item \"$term\" for an intermediate learner.")
            if (contextSentence.isNotBlank()) {
                appendLine("Context sentence where it appeared: \"$contextSentence\"")
            }
            appendLine("Keep ALL fields in clear, natural American English EXCEPT arabicTranslation which must be the concise Arabic translation of ONLY \"$term\".")
            appendLine("Provide exactly 3 useful synonyms and 3 natural example sentences.")
        }

        return try {
            val jsonStr = runWithFallback(primaryWordModel, fallbackWordModel) { model ->
                val sb = StringBuilder()
                model.generateContentStream(prompt).collect { chunk ->
                    sb.append(chunk.text.orEmpty())
                }
                sb.toString()
            }
            if (jsonStr.isBlank()) {
                return AiResult.Error("AI returned an empty response. Please try again.")
            }
            val detail = parseWordJson(jsonStr)
            aiCacheDao.put(AiCacheEntity(cacheKey = cacheKey, responseJson = jsonStr))
            AiResult.Success(detail, fromCache = false)
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "Word lookup timed out", e)
            AiResult.Error("AI request timed out. Check your connection and try again.")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Word lookup failed", e)
            AiResult.Error(e.localizedMessage ?: "AI lookup failed. You can still edit and save manually offline.")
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

        val prompt = """
            Analyze the following English text and select up to 8 genuinely useful vocabulary words, phrasal verbs, or idioms for an intermediate English learner.
            Keep definitions in clear American English. Only arabicTranslation should be in Arabic (word/phrase translation only).

            TEXT:
            $snippet
        """.trimIndent()

        return try {
            val jsonStr = runWithFallback(primaryExtractModel, fallbackExtractModel) { model ->
                val sb = StringBuilder()
                model.generateContentStream(prompt).collect { chunk ->
                    sb.append(chunk.text.orEmpty())
                }
                sb.toString()
            }
            if (jsonStr.isBlank()) return AiResult.Error("AI returned an empty vocabulary list.")
            val words = parseExtractJson(jsonStr)
            aiCacheDao.put(AiCacheEntity(cacheKey = cacheKey, responseJson = jsonStr))
            AiResult.Success(words, fromCache = false)
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "Extract vocab timed out", e)
            AiResult.Error("Extraction timed out. Try again when your connection is stronger.")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Extract vocab failed", e)
            AiResult.Error(e.localizedMessage ?: "Failed to extract vocabulary.")
        }
    }

    suspend fun explainTextHelper(cacheKeySuffix: String, prompt: String): AiResult<String> {
        val cacheKey = "helper:$cacheKeySuffix"
        aiCacheDao.get(cacheKey)?.let { cached ->
            if (cached.responseJson.isNotBlank()) {
                return AiResult.Success(cached.responseJson, fromCache = true)
            }
        }
        return try {
            val text = runWithFallback(primaryTextModel, fallbackTextModel) { model ->
                val sb = StringBuilder()
                model.generateContentStream(prompt).collect { chunk ->
                    sb.append(chunk.text.orEmpty())
                }
                sb.toString().trim()
            }
            if (text.isBlank()) return AiResult.Error("AI returned an empty explanation.")
            aiCacheDao.put(AiCacheEntity(cacheKey = cacheKey, responseJson = text))
            AiResult.Success(text, fromCache = false)
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "AI helper timed out", e)
            AiResult.Error("AI request timed out. Please try again.")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "AI helper failed", e)
            AiResult.Error(e.localizedMessage ?: "Could not reach AI service.")
        }
    }

    private fun parseWordJson(jsonString: String): AiWordDetail {
        val json = JSONObject(jsonString)
        val synArray = json.optJSONArray("synonyms")
        val exArray = json.optJSONArray("examples")
        val synonyms = if (synArray != null) {
            (0 until synArray.length()).map { synArray.getString(it) }.filter { it.isNotBlank() }.take(3)
        } else emptyList()
        val examples = if (exArray != null) {
            (0 until exArray.length()).map { exArray.getString(it) }.filter { it.isNotBlank() }.take(3)
        } else emptyList()

        return AiWordDetail(
            term = json.getString("term"),
            arabicTranslation = json.optString("arabicTranslation", ""),
            englishDefinition = json.optString("englishDefinition", ""),
            partOfSpeech = json.optString("partOfSpeech", "word"),
            ipa = json.optString("ipa", ""),
            difficultyLevel = json.optString("difficultyLevel", "Intermediate"),
            entryType = json.optString("entryType", "Single Word"),
            synonyms = synonyms,
            examples = examples,
            usageNote = json.optString("usageNote", "")
        )
    }

    private fun parseExtractJson(jsonString: String): List<AiExtractedWord> {
        val json = JSONObject(jsonString)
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
