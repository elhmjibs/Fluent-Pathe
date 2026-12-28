package com.example.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

/**
 * Minimal Gemini REST client using the learner's own free API key
 * (from aistudio.google.com), pasted in Settings. The key is only ever
 * read from local preferences and sent to Google's API — never hardcoded,
 * never logged.
 */
class GeminiClient(
    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()
) {
    sealed interface Result {
        data class Success(val text: String) : Result
        data class Error(val message: String) : Result
    }

    suspend fun generate(apiKey: String, prompt: String): Result {
        val key = apiKey.trim()
        if (key.isBlank()) return Result.Error("No Gemini API key set. Add your free key in Settings.")
        return withContext(Dispatchers.IO) {
            runCatching {
                val body = buildRequestJson(prompt)
                    .toRequestBody("application/json".toMediaType())
                val request = Request.Builder()
                    .url("https://generativelanguage.googleapis.com/v1beta/models/$MODEL:generateContent")
                    .header("x-goog-api-key", key)
                    .post(body)
                    .build()
                http.newCall(request).execute().use { response ->
                    val payload = response.body?.string().orEmpty()
                    when {
                        response.isSuccessful -> {
                            val text = extractText(payload)
                            if (text.isBlank()) Result.Error("Gemini returned an empty answer. Try again.")
                            else Result.Success(text)
                        }
                        response.code == 400 || response.code == 403 ->
                            Result.Error("Gemini rejected the request (HTTP ${response.code}). Check your API key in Settings.")
                        response.code == 429 ->
                            Result.Error("Gemini free quota reached for now. Try again later, or use the offline article.")
                        else -> Result.Error("Gemini request failed (HTTP ${response.code}).")
                    }
                }
            }.getOrElse { e ->
                Result.Error("Could not reach Gemini: ${e.message ?: "network error"}")
            }
        }
    }

    companion object {
        // Free-tier friendly model; change here if Google renames models.
        const val MODEL = "gemini-2.5-flash"

        fun buildRequestJson(prompt: String): String =
            """{"contents":[{"parts":[{"text":${jsonString(prompt)}}]}],"generationConfig":{"temperature":0.8,"maxOutputTokens":1200}}"""

        fun jsonString(value: String): String = buildString {
            append('"')
            for (c in value) {
                when (c) {
                    '"' -> append("\\\"")
                    '\\' -> append("\\\\")
                    '\n' -> append("\\n")
                    '\r' -> append("\\r")
                    '\t' -> append("\\t")
                    else -> if (c.code < 0x20) append("\\u%04x".format(c.code)) else append(c)
                }
            }
            append('"')
        }

        /** Extracts and joins every "text" field from a generateContent response. */
        fun extractText(payload: String): String {
            val regex = Regex(""""text"\s*:\s*"((?:\\.|[^"\\])*)"""")
            return regex.findAll(payload)
                .map { unescapeJson(it.groupValues[1]) }
                .joinToString("")
                .trim()
        }

        fun unescapeJson(value: String): String {
            val out = StringBuilder()
            var i = 0
            while (i < value.length) {
                val c = value[i]
                if (c == '\\' && i + 1 < value.length) {
                    when (val next = value[i + 1]) {
                        'n' -> { out.append('\n'); i += 2 }
                        'r' -> { out.append('\r'); i += 2 }
                        't' -> { out.append('\t'); i += 2 }
                        '"' -> { out.append('"'); i += 2 }
                        '\\' -> { out.append('\\'); i += 2 }
                        '/' -> { out.append('/'); i += 2 }
                        'u' -> {
                            val hex = value.substring(i + 2, minOf(i + 6, value.length))
                            val code = hex.toIntOrNull(16)
                            if (code != null && hex.length == 4) {
                                out.append(code.toChar()); i += 6
                            } else { out.append(next); i += 2 }
                        }
                        else -> { out.append(next); i += 2 }
                    }
                } else {
                    out.append(c); i++
                }
            }
            return out.toString()
        }
    }
}
