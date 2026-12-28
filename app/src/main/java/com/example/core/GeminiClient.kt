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

    suspend fun generate(apiKey: String, prompt: String): Result =
        generateInternal(apiKey, buildRequestJson(prompt))

    /** JSON-mode generation for structured replies (word lookup, extraction). */
    suspend fun generateJson(apiKey: String, prompt: String, maxOutputTokens: Int = 2048): Result =
        generateInternal(apiKey, buildJsonRequestJson(prompt, maxOutputTokens))

    private suspend fun generateInternal(apiKey: String, requestJson: String): Result {
        val key = apiKey.trim()
        if (key.isBlank()) return Result.Error(NO_KEY_MESSAGE)
        return withContext(Dispatchers.IO) {
            var lastError = "Gemini unavailable."
            for (model in MODELS) {
                val outcome = runCatching {
                    val body = requestJson.toRequestBody("application/json".toMediaType())
                    val request = Request.Builder()
                        .url("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent")
                        .header("x-goog-api-key", key)
                        .post(body)
                        .build()
                    http.newCall(request).execute().use { response ->
                        val payload = response.body?.string().orEmpty()
                        if (response.isSuccessful) {
                            val text = extractText(payload)
                            if (text.isBlank()) Result.Error("Gemini returned an empty answer. Try again.")
                            else Result.Success(text)
                        } else {
                            Result.Error(errorMessageForHttp(response.code, extractErrorDetail(payload)))
                        }
                    }
                }.getOrElse { e ->
                    Result.Error("Could not reach Gemini: ${e.message ?: "network error"}. Check your connection; offline features still work.")
                }
                if (outcome is Result.Success) return@withContext outcome
                lastError = (outcome as Result.Error).message
                // Only a missing/renamed model is worth retrying with the next name.
                if (!lastError.contains("404")) break
            }
            Result.Error(lastError)
        }
    }

    sealed interface SpeechResult {
        data class Success(val wavBytes: ByteArray) : SpeechResult
        data class Error(val message: String) : SpeechResult
    }

    /**
     * Natural AI voice via Gemini TTS (free tier, learner's own key).
     * Returns a playable WAV (the API returns raw 24 kHz PCM, wrapped here).
     * Tries the current flash TTS model, then the previous preview name.
     */
    suspend fun generateSpeech(apiKey: String, text: String, voiceName: String): SpeechResult {
        val key = apiKey.trim()
        if (key.isBlank()) return SpeechResult.Error(NO_KEY_MESSAGE)
        if (text.isBlank()) return SpeechResult.Error("Nothing to speak.")
        return withContext(Dispatchers.IO) {
            var lastError = "AI voice unavailable."
            for (model in TTS_MODELS) {
                val outcome = runCatching {
                    val body = buildSpeechRequestJson(text.take(1200), voiceName)
                        .toRequestBody("application/json".toMediaType())
                    val request = Request.Builder()
                        .url("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent")
                        .header("x-goog-api-key", key)
                        .post(body)
                        .build()
                    http.newCall(request).execute().use { response ->
                        val payload = response.body?.string().orEmpty()
                        if (response.isSuccessful) {
                            val base64 = extractInlineAudioBase64(payload)
                            if (base64.isNullOrBlank()) {
                                SpeechResult.Error("Gemini returned no audio.")
                            } else {
                                val pcm = java.util.Base64.getDecoder().decode(base64)
                                SpeechResult.Success(pcmToWav(pcm))
                            }
                        } else {
                            SpeechResult.Error(errorMessageForHttp(response.code))
                        }
                    }
                }.getOrElse { e -> SpeechResult.Error("Could not reach Gemini voice: ${e.message ?: "network error"}") }
                if (outcome is SpeechResult.Success) return@withContext outcome
                lastError = (outcome as SpeechResult.Error).message
                // Only a missing/renamed model is worth retrying with the next name.
                if (!lastError.contains("404")) break
            }
            SpeechResult.Error(lastError)
        }
    }

    companion object {
        // Free-tier friendly model; change here if Google renames models.
        const val MODEL = "gemini-2.5-flash"
        val MODELS = listOf(MODEL, "gemini-2.0-flash", "gemini-flash-latest")
        const val NO_KEY_MESSAGE =
            "AI needs your free Gemini key. Paste it in Settings (get one free at aistudio.google.com). Offline dictionary and saved words still work without it."
        val TTS_MODELS = listOf("gemini-3.1-flash-tts-preview", "gemini-2.5-flash-preview-tts")
        val AI_VOICES = listOf("Kore", "Aoede", "Leda", "Zephyr", "Puck", "Charon")

        fun errorMessageForHttp(code: Int, detail: String = ""): String {
            val base = when (code) {
                400 -> "Gemini rejected the request (HTTP 400). Check your API key in Settings."
                401, 403 -> "Gemini rejected your API key (HTTP $code). Check the key in Settings."
                404 -> "Gemini model not found (HTTP 404). The model name may have changed."
                429 -> "Gemini free quota reached (HTTP 429). Try again later; free dictionary still works."
                else -> "Gemini request failed (HTTP $code). Try again later."
            }
            val clean = detail.trim().take(160)
            return if (clean.isBlank()) base else "$base ($clean)"
        }

        /** Short server-provided reason from an error payload, for diagnostics. */
        fun extractErrorDetail(payload: String): String {
            val message = Regex("\"message\"\\s*:\\s*\"((?:\\\\.|[^\"\\\\])*)\"")
                .find(payload)?.groupValues?.getOrNull(1).orEmpty()
            return unescapeJson(message).trim()
        }

        fun buildJsonRequestJson(prompt: String, maxOutputTokens: Int = 2048): String =
            """{"contents":[{"parts":[{"text":${jsonString(prompt)}}]}],"generationConfig":{"temperature":0.4,"maxOutputTokens":$maxOutputTokens,"responseMimeType":"application/json"}}"""

        fun buildSpeechRequestJson(text: String, voiceName: String): String =
            """{"contents":[{"parts":[{"text":${jsonString(text)}}]}],"generationConfig":{"responseModalities":["AUDIO"],"speechConfig":{"voiceConfig":{"prebuiltVoiceConfig":{"voiceName":${jsonString(voiceName)}}}}}}"""

        /** Finds candidates[0].content.parts[].inlineData.data (base64 PCM). */
        fun extractInlineAudioBase64(payload: String): String? {
            val regex = Regex(""""inlineData"\s*:\s*\{[^}]*"data"\s*:\s*"([A-Za-z0-9+/=\\s]+)"""")
            return regex.find(payload)?.groupValues?.get(1)?.replace(Regex("\\s"), "")
        }

        /** Wraps raw 16-bit mono PCM in a WAV header so MediaPlayer can play it. */
        fun pcmToWav(pcm: ByteArray, sampleRate: Int = 24000): ByteArray {
            val header = ByteArray(44)
            fun putInt(offset: Int, value: Int) {
                for (i in 0..3) header[offset + i] = (value shr (8 * i)).toByte()
            }
            fun putShort(offset: Int, value: Int) {
                header[offset] = value.toByte()
                header[offset + 1] = (value shr 8).toByte()
            }
            "RIFF".toByteArray().copyInto(header, 0)
            putInt(4, 36 + pcm.size)
            "WAVE".toByteArray().copyInto(header, 8)
            "fmt ".toByteArray().copyInto(header, 12)
            putInt(16, 16) // fmt chunk size
            putShort(20, 1) // PCM
            putShort(22, 1) // mono
            putInt(24, sampleRate)
            putInt(28, sampleRate * 2) // byte rate
            putShort(32, 2) // block align
            putShort(34, 16) // bits per sample
            "data".toByteArray().copyInto(header, 36)
            putInt(40, pcm.size)
            return header + pcm
        }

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
