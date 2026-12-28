package com.example.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/**
 * Free, no-key word information fallbacks so "get word info" always returns
 * something useful even without a Gemini key / over quota:
 *  - dictionaryapi.dev (free, no key): definition, IPA, part of speech,
 *    synonyms, examples.
 *  - MyMemory (free anonymous tier): English -> Arabic translation.
 * Both are best-effort; failures return null and the caller falls through to
 * the offline lexicon. Sources are reported honestly to the UI.
 */
class FreeDictionaryClient(
    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()
) {
    data class FreeEntry(
        val definition: String = "",
        val partOfSpeech: String = "",
        val ipa: String = "",
        val synonyms: List<String> = emptyList(),
        val examples: List<String> = emptyList()
    )

    suspend fun lookup(term: String): FreeEntry? = withContext(Dispatchers.IO) {
        val word = term.trim().lowercase()
        // Dictionary API is single-word; phrases go to translation/offline only.
        if (word.isBlank() || word.contains(' ')) return@withContext null
        runCatching {
            val url = "https://api.dictionaryapi.dev/api/v2/entries/en/" +
                URLEncoder.encode(word, "UTF-8").replace("+", "%20")
            val request = Request.Builder().url(url)
                .header("User-Agent", "FluentPath/1.0 (English learning app)")
                .build()
            http.newCall(request).execute().use { response ->
                if (!response.isSuccessful) null
                else parseDictionaryResponse(response.body?.string().orEmpty())
            }
        }.getOrNull()
    }

    suspend fun translateToArabic(term: String): String? = withContext(Dispatchers.IO) {
        val text = term.trim()
        if (text.isBlank()) return@withContext null
        runCatching {
            val q = URLEncoder.encode(text.take(120), "UTF-8")
            val url = "https://api.mymemory.translated.net/get?q=$q&langpair=en%7Car"
            val request = Request.Builder().url(url)
                .header("User-Agent", "FluentPath/1.0 (English learning app)")
                .build()
            http.newCall(request).execute().use { response ->
                if (!response.isSuccessful) null
                else parseMyMemoryResponse(response.body?.string().orEmpty(), text)
            }
        }.getOrNull()
    }

    companion object {
        fun parseDictionaryResponse(json: String): FreeEntry? {
            val root = runCatching { JSONArray(json) }.getOrNull() ?: return null
            if (root.length() == 0) return null
            var ipa = ""
            var definition = ""
            var partOfSpeech = ""
            val synonyms = linkedSetOf<String>()
            val examples = linkedSetOf<String>()
            for (i in 0 until root.length()) {
                val entry = root.optJSONObject(i) ?: continue
                if (ipa.isBlank()) ipa = entry.optString("phonetic")
                val phonetics = entry.optJSONArray("phonetics")
                if (ipa.isBlank() && phonetics != null) {
                    for (j in 0 until phonetics.length()) {
                        val text = phonetics.optJSONObject(j)?.optString("text").orEmpty()
                        if (text.isNotBlank()) { ipa = text; break }
                    }
                }
                val meanings = entry.optJSONArray("meanings") ?: continue
                for (j in 0 until meanings.length()) {
                    val meaning = meanings.optJSONObject(j) ?: continue
                    val pos = meaning.optString("partOfSpeech")
                    meaning.optJSONArray("synonyms")?.let { arr ->
                        for (k in 0 until arr.length()) arr.optString(k).takeIf { it.isNotBlank() }?.let(synonyms::add)
                    }
                    val definitions = meaning.optJSONArray("definitions") ?: continue
                    for (k in 0 until definitions.length()) {
                        val def = definitions.optJSONObject(k) ?: continue
                        if (definition.isBlank()) {
                            definition = def.optString("definition")
                            partOfSpeech = pos
                        }
                        def.optString("example").takeIf { it.isNotBlank() }?.let(examples::add)
                        def.optJSONArray("synonyms")?.let { arr ->
                            for (m in 0 until arr.length()) arr.optString(m).takeIf { it.isNotBlank() }?.let(synonyms::add)
                        }
                    }
                }
            }
            if (definition.isBlank() && ipa.isBlank()) return null
            return FreeEntry(
                definition = definition,
                partOfSpeech = partOfSpeech.ifBlank { "word" },
                ipa = ipa,
                synonyms = synonyms.take(3),
                examples = examples.take(3)
            )
        }

        fun parseMyMemoryResponse(json: String, sourceText: String): String? {
            val root = runCatching { JSONObject(json) }.getOrNull() ?: return null
            val status = root.optInt("responseStatus", 0)
            if (status != 200) return null
            val translated = root.optJSONObject("responseData")
                ?.optString("translatedText")?.trim().orEmpty()
            if (translated.isBlank()) return null
            // Quota / error strings come back inside translatedText sometimes.
            val upper = translated.uppercase()
            if (upper.contains("QUERY LENGTH LIMIT") || upper.contains("INVALID") ||
                upper.contains("MYMEMORY WARNING")
            ) return null
            // Untranslated echo is not a translation.
            if (translated.equals(sourceText, ignoreCase = true)) return null
            return translated
        }
    }
}
