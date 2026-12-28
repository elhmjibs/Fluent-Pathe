package com.example.core

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.RequestBody.Companion.toRequestBody
import retrofit2.HttpException
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.Multipart
import retrofit2.http.POST
import retrofit2.http.Part
import retrofit2.http.Query
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.URI
import java.util.concurrent.TimeUnit

enum class TranscriptionEngine(val id: String, val label: String, val supportsWordAlignment: Boolean) {
    WHISPERX("whisperx", "WhisperX (word-level)", true),
    FASTER_WHISPER("faster-whisper", "faster-whisper", true),
    WHISPER_LARGE_V3("whisper-large-v3", "Whisper large-v3", false)
}

@JsonClass(generateAdapter = true)
data class HealthResponseDto(
    @Json(name = "status") val status: String = "",
    @Json(name = "engine") val engine: String = "",
    @Json(name = "word_alignment_available") val wordAlignmentAvailable: Boolean = false
)

@JsonClass(generateAdapter = true)
data class WordTimingDto(
    @Json(name = "word") val word: String,
    @Json(name = "start_ms") val startMs: Long,
    @Json(name = "end_ms") val endMs: Long
)

@JsonClass(generateAdapter = true)
data class TranscriptCueDto(
    @Json(name = "start_ms") val startMs: Long,
    @Json(name = "end_ms") val endMs: Long,
    @Json(name = "text") val text: String,
    @Json(name = "words") val words: List<WordTimingDto> = emptyList()
)

@JsonClass(generateAdapter = true)
data class TranscriptionResponseDto(
    @Json(name = "engine") val engine: String = "",
    @Json(name = "language") val language: String = "en",
    @Json(name = "alignment_status") val alignmentStatus: String = "NONE", // ALIGNED, SENTENCE_ONLY, FAILED, NONE
    @Json(name = "warnings") val warnings: List<String> = emptyList(),
    @Json(name = "cues") val cues: List<TranscriptCueDto> = emptyList()
)

@JsonClass(generateAdapter = true)
data class CaptionRequestDto(
    @Json(name = "source_url") val sourceUrl: String,
    @Json(name = "engine") val engine: String,
    @Json(name = "align_words") val alignWords: Boolean,
    @Json(name = "language") val language: String = "en"
)

interface TranscriptionApiService {
    @GET("v1/health")
    suspend fun checkHealth(
        @Header("Authorization") authorization: String? = null
    ): HealthResponseDto

    @GET("v1/captions")
    suspend fun fetchAuthorizedCaptions(
        @Query("source_url") sourceUrl: String,
        @Query("language") language: String = "en",
        @Header("Authorization") authorization: String? = null
    ): TranscriptionResponseDto

    @POST("v1/transcribe")
    suspend fun transcribeAuthorizedSource(
        @Body request: CaptionRequestDto,
        @Header("Authorization") authorization: String? = null
    ): TranscriptionResponseDto

    @Multipart
    @POST("v1/transcribe/audio")
    suspend fun transcribeAudioFile(
        @Part audio: MultipartBody.Part,
        @Part("engine") engine: okhttp3.RequestBody,
        @Part("align_words") alignWords: okhttp3.RequestBody,
        @Part("language") language: okhttp3.RequestBody,
        @Header("Authorization") authorization: String? = null
    ): TranscriptionResponseDto
}

enum class TranscriptionErrorType {
    NOT_CONFIGURED,
    INVALID_BACKEND_URL,
    OFFLINE,
    BACKEND_UNAVAILABLE,
    CAPTIONS_UNAVAILABLE,
    TRANSCRIPTION_FAILED,
    ALIGNMENT_FAILED,
    EMPTY_RESULT
}

sealed interface TranscriptionResult {
    data class Success(
        val cues: List<ParsedCue>,
        val hasWordTimings: Boolean,
        val engineUsed: String,
        val warnings: List<String> = emptyList()
    ) : TranscriptionResult

    data class Error(
        val type: TranscriptionErrorType,
        val message: String
    ) : TranscriptionResult
}

sealed interface BackendHealthResult {
    data class Online(val engine: String, val wordAlignmentAvailable: Boolean) : BackendHealthResult
    data class Error(val message: String) : BackendHealthResult
}

/**
 * Modular client for a user-deployed Whisper / faster-whisper / WhisperX backend.
 *
 * Does NOT include any fake endpoints, mock transcripts, or unauthorized YouTube scraping.
 * See docs/TRANSCRIPTION_BACKEND.md for the FastAPI deployment contract.
 */
class TranscriptionRepository(private val appContext: Context) {

    private val moshi: Moshi = Moshi.Builder()
        .addLast(KotlinJsonAdapterFactory())
        .build()

    private val okHttpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .build()

    private fun buildService(rawBaseUrl: String): Result<TranscriptionApiService> {
        val trimmed = rawBaseUrl.trim()
        if (trimmed.isBlank()) {
            return Result.failure(IllegalArgumentException("NOT_CONFIGURED"))
        }
        val uri = runCatching { URI(trimmed) }.getOrNull()
            ?: return Result.failure(IllegalArgumentException("Invalid backend URL format."))
        val scheme = uri.scheme?.lowercase().orEmpty()
        if (scheme != "https") {
            return Result.failure(
                IllegalArgumentException(
                    "Backend URL must use HTTPS (required by Android network security policy). Use a reverse proxy or HTTPS tunnel for local Whisper servers."
                )
            )
        }
        if (uri.host.isNullOrBlank()) {
            return Result.failure(IllegalArgumentException("Backend URL is missing a valid hostname."))
        }
        val normalized = if (trimmed.endsWith('/')) trimmed else "$trimmed/"
        return runCatching {
            Retrofit.Builder()
                .baseUrl(normalized)
                .client(okHttpClient)
                .addConverterFactory(MoshiConverterFactory.create(moshi))
                .build()
                .create(TranscriptionApiService::class.java)
        }
    }

    private fun authHeader(token: String): String? {
        val clean = token.trim()
        return if (clean.isEmpty()) null else "Bearer $clean"
    }

    suspend fun checkHealth(baseUrl: String, bearerToken: String = ""): BackendHealthResult =
        withContext(Dispatchers.IO) {
            if (baseUrl.isBlank()) {
                return@withContext BackendHealthResult.Error("No backend URL configured.")
            }
            if (!NetworkUtils.isOnline(appContext)) {
                return@withContext BackendHealthResult.Error("Device is offline. Connect to the internet to check the backend.")
            }
            val service = buildService(baseUrl).getOrElse {
                return@withContext BackendHealthResult.Error(it.message ?: "Invalid backend URL.")
            }
            try {
                val res = service.checkHealth(authHeader(bearerToken))
                BackendHealthResult.Online(
                    engine = res.engine.ifBlank { "unknown" },
                    wordAlignmentAvailable = res.wordAlignmentAvailable
                )
            } catch (e: HttpException) {
                BackendHealthResult.Error("Backend responded with HTTP ${e.code()}. Check your URL and optional access token.")
            } catch (e: SocketTimeoutException) {
                BackendHealthResult.Error("Backend connection timed out.")
            } catch (e: IOException) {
                BackendHealthResult.Error("Could not reach backend server: ${e.localizedMessage ?: "connection failed"}")
            }
        }

    suspend fun requestAuthorizedTranscript(
        baseUrl: String,
        sourceUrl: String,
        engine: TranscriptionEngine,
        bearerToken: String = ""
    ): TranscriptionResult = withContext(Dispatchers.IO) {
        val service = prepareServiceOrError(baseUrl)
            ?: return@withContext missingOrInvalidError(baseUrl)
        if (!NetworkUtils.isOnline(appContext)) {
            return@withContext TranscriptionResult.Error(
                TranscriptionErrorType.OFFLINE,
                "You are offline. Connect to the internet or import a local SRT/VTT file."
            )
        }
        val auth = authHeader(bearerToken)
        try {
            // Try authorized captions endpoint first, then fall back to transcription job.
            val dto = try {
                service.fetchAuthorizedCaptions(sourceUrl = sourceUrl, authorization = auth)
            } catch (e: HttpException) {
                if (e.code() == 404) {
                    service.transcribeAuthorizedSource(
                        request = CaptionRequestDto(
                            sourceUrl = sourceUrl,
                            engine = engine.id,
                            alignWords = engine.supportsWordAlignment
                        ),
                        authorization = auth
                    )
                } else {
                    throw e
                }
            }
            mapDtoToResult(dto, engine.id)
        } catch (e: HttpException) {
            mapHttpException(e)
        } catch (_: SocketTimeoutException) {
            TranscriptionResult.Error(
                TranscriptionErrorType.BACKEND_UNAVAILABLE,
                "The transcription backend timed out. Try a shorter audio clip or retry later."
            )
        } catch (e: IOException) {
            TranscriptionResult.Error(
                TranscriptionErrorType.BACKEND_UNAVAILABLE,
                "Could not connect to the transcription backend (${e.localizedMessage ?: "network error"})."
            )
        }
    }

    suspend fun transcribeLocalAudio(
        baseUrl: String,
        audioUri: Uri,
        engine: TranscriptionEngine,
        bearerToken: String = ""
    ): TranscriptionResult = withContext(Dispatchers.IO) {
        val service = prepareServiceOrError(baseUrl)
            ?: return@withContext missingOrInvalidError(baseUrl)
        if (!NetworkUtils.isOnline(appContext)) {
            return@withContext TranscriptionResult.Error(
                TranscriptionErrorType.OFFLINE,
                "You are offline. Connect to the internet to send audio to your transcription backend."
            )
        }
        val bytes = appContext.contentResolver.openInputStream(audioUri)?.use { it.readBytes() }
            ?: return@withContext TranscriptionResult.Error(
                TranscriptionErrorType.TRANSCRIPTION_FAILED,
                "Could not read the selected audio file."
            )
        if (bytes.size > 50 * 1024 * 1024) {
            return@withContext TranscriptionResult.Error(
                TranscriptionErrorType.TRANSCRIPTION_FAILED,
                "Audio file exceeds the 50 MB upload limit for mobile requests."
            )
        }

        val fileName = resolveFileName(audioUri)
        val mime = appContext.contentResolver.getType(audioUri)?.toMediaTypeOrNull()
            ?: "audio/mpeg".toMediaType()
        val audioPart = MultipartBody.Part.createFormData(
            name = "file",
            filename = fileName,
            body = bytes.toRequestBody(mime)
        )
        val plain = "text/plain".toMediaType()
        try {
            val dto = service.transcribeAudioFile(
                audio = audioPart,
                engine = engine.id.toRequestBody(plain),
                alignWords = engine.supportsWordAlignment.toString().toRequestBody(plain),
                language = "en".toRequestBody(plain),
                authorization = authHeader(bearerToken)
            )
            mapDtoToResult(dto, engine.id)
        } catch (e: HttpException) {
            mapHttpException(e)
        } catch (_: SocketTimeoutException) {
            TranscriptionResult.Error(
                TranscriptionErrorType.BACKEND_UNAVAILABLE,
                "Transcription timed out while waiting for the backend."
            )
        } catch (e: IOException) {
            TranscriptionResult.Error(
                TranscriptionErrorType.BACKEND_UNAVAILABLE,
                "Upload failed: ${e.localizedMessage ?: "connection error"}"
            )
        }
    }

    private fun prepareServiceOrError(baseUrl: String): TranscriptionApiService? {
        return buildService(baseUrl).getOrNull()
    }

    private fun missingOrInvalidError(baseUrl: String): TranscriptionResult {
        return if (baseUrl.isBlank()) {
            TranscriptionResult.Error(
                TranscriptionErrorType.NOT_CONFIGURED,
                "No transcription backend is configured. Add your self-hosted Whisper / faster-whisper / WhisperX HTTPS URL in Settings, or import an SRT/VTT file directly."
            )
        } else {
            val msg = buildService(baseUrl).exceptionOrNull()?.message ?: "Invalid transcription backend URL."
            TranscriptionResult.Error(TranscriptionErrorType.INVALID_BACKEND_URL, msg)
        }
    }

    private fun mapHttpException(e: HttpException): TranscriptionResult {
        return when (e.code()) {
            401, 403 -> TranscriptionResult.Error(
                TranscriptionErrorType.BACKEND_UNAVAILABLE,
                "Authentication failed (HTTP ${e.code()}). Verify your backend access token in Settings."
            )
            404 -> TranscriptionResult.Error(
                TranscriptionErrorType.CAPTIONS_UNAVAILABLE,
                "No authorized captions were found for this media on the backend."
            )
            422 -> TranscriptionResult.Error(
                TranscriptionErrorType.ALIGNMENT_FAILED,
                "The backend could not align timestamps for this audio (HTTP 422)."
            )
            502, 503, 504 -> TranscriptionResult.Error(
                TranscriptionErrorType.BACKEND_UNAVAILABLE,
                "Transcription backend is temporarily unavailable (HTTP ${e.code()})."
            )
            else -> TranscriptionResult.Error(
                TranscriptionErrorType.TRANSCRIPTION_FAILED,
                "Transcription failed with HTTP ${e.code()}."
            )
        }
    }

    private fun mapDtoToResult(dto: TranscriptionResponseDto, fallbackEngine: String): TranscriptionResult {
        val validCues = mutableListOf<ParsedCue>()
        val warnings = dto.warnings.toMutableList()
        var index = 0

        for (cueDto in dto.cues) {
            val text = cueDto.text.trim()
            if (text.isEmpty() || cueDto.startMs < 0L || cueDto.endMs <= cueDto.startMs) {
                continue
            }
            val validWords = cueDto.words
                .mapIndexedNotNull { wIdx, w ->
                    val wordText = w.word.trim()
                    if (wordText.isEmpty() || w.startMs < 0L || w.endMs <= w.startMs) null
                    else ParsedWordTiming(
                        orderIndex = wIdx,
                        word = wordText,
                        startMs = w.startMs,
                        endMs = w.endMs
                    )
                }
            val hasRealWords = validWords.isNotEmpty()
            validCues.add(
                ParsedCue(
                    orderIndex = index++,
                    startMs = cueDto.startMs,
                    endMs = cueDto.endMs,
                    text = text,
                    timingSource = if (hasRealWords) TimingSource.WORD else TimingSource.SENTENCE,
                    words = validWords
                )
            )
        }

        if (validCues.isEmpty()) {
            return TranscriptionResult.Error(
                TranscriptionErrorType.EMPTY_RESULT,
                "The backend returned no valid timestamped transcript cues."
            )
        }

        if (dto.alignmentStatus.equals("FAILED", ignoreCase = true)) {
            warnings.add("Word-level alignment failed on the backend; saved sentence-level timings only.")
        }

        val hasWordTimings = validCues.any { it.words.isNotEmpty() }
        return TranscriptionResult.Success(
            cues = validCues,
            hasWordTimings = hasWordTimings,
            engineUsed = dto.engine.ifBlank { fallbackEngine },
            warnings = warnings
        )
    }

    private fun resolveFileName(uri: Uri): String {
        runCatching {
            appContext.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0 && cursor.moveToFirst()) {
                    return cursor.getString(idx) ?: "audio.mp3"
                }
            }
        }
        return "audio.mp3"
    }
}
