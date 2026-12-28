package com.example.core.transcription

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.example.FluentPathApp
import com.example.R
import com.example.data.local.TranscriptionJobEntity
import kotlinx.coroutines.CancellationException
import java.io.File

/**
 * WorkManager worker executing on-device audio extraction + whisper.cpp transcription safely
 * across navigation and screen switches without requesting restricted foreground-service permissions.
 */
class LocalTranscriptionWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    companion object {
        const val KEY_MATERIAL_ID = "material_id"
        const val KEY_MEDIA_URI = "media_uri"
        const val KEY_MODEL_ID = "model_id"
        const val KEY_LANGUAGE = "language"
        const val KEY_AUTO_DETECT = "auto_detect"
        const val KEY_THREADS = "threads"
        const val KEY_USE_TOKEN_TIMESTAMPS = "use_token_timestamps"

        const val KEY_OUT_STAGE = "out_stage"
        const val KEY_OUT_ERROR = "out_error"
        const val KEY_OUT_PROGRESS = "out_progress"
        const val KEY_OUT_MESSAGE = "out_message"

        const val CHANNEL_ID = "fluentpath_transcription"
        private const val NOTIFICATION_ID_BASE = 4100

        fun uniqueWorkName(materialId: Long): String = "local_transcribe_material_$materialId"
    }

    override suspend fun doWork(): Result {
        val app = applicationContext as? FluentPathApp ?: return Result.failure(
            workDataOf(KEY_OUT_STAGE to TranscriptionStage.FAILED.name, KEY_OUT_ERROR to "Application context unavailable.")
        )
        val container = app.container
        val repo = container.repository
        val modelManager = container.modelManager
        val engine = container.transcriptionEngine
        val preprocessor = container.audioPreprocessor

        val materialId = inputData.getLong(KEY_MATERIAL_ID, -1L)
        val mediaUriStr = inputData.getString(KEY_MEDIA_URI).orEmpty()
        val modelId = inputData.getString(KEY_MODEL_ID).orEmpty().ifBlank { ModelRegistry.DEFAULT_MODEL_ID }
        val language = inputData.getString(KEY_LANGUAGE).orEmpty().ifBlank { "en" }
        val autoDetect = inputData.getBoolean(KEY_AUTO_DETECT, false)
        val threads = inputData.getInt(KEY_THREADS, 2).coerceIn(1, 8)
        val useTokenTimestamps = inputData.getBoolean(KEY_USE_TOKEN_TIMESTAMPS, true)

        val workIdStr = id.toString()
        val startedAt = System.currentTimeMillis()
        var tempPcmFile: File? = null

        suspend fun emitStage(
            stage: TranscriptionStage,
            percent: Int,
            message: String,
            detectedLanguage: String? = null,
            provenance: TimingProvenance? = null,
            errorCode: String? = null,
            errorMessage: String? = null,
            cueCount: Int = 0,
            wordTimedCueCount: Int = 0,
            elapsedMs: Long = 0L
        ) {
            val clamped = percent.coerceIn(0, 100)
            val entity = TranscriptionJobEntity(
                workId = workIdStr,
                materialId = materialId,
                modelId = modelId,
                stage = stage.name,
                progressPercent = clamped,
                message = message,
                detectedLanguage = detectedLanguage,
                timingProvenance = provenance?.name,
                errorCode = errorCode,
                errorMessage = errorMessage,
                cueCount = cueCount,
                wordTimedCueCount = wordTimedCueCount,
                elapsedMs = elapsedMs,
                startedAt = startedAt,
                updatedAt = System.currentTimeMillis()
            )
            repo.upsertTranscriptionJob(entity)
            container.transcriptionManager.publishProgress(
                TranscriptionProgress(
                    materialId = materialId,
                    stage = stage,
                    progressPercent = clamped,
                    message = message,
                    modelId = modelId,
                    detectedLanguage = detectedLanguage,
                    timingProvenance = provenance,
                    errorCode = errorCode,
                    errorMessage = errorMessage,
                    cueCount = cueCount,
                    wordTimedCueCount = wordTimedCueCount,
                    elapsedMs = elapsedMs
                )
            )
            setProgressAsync(
                workDataOf(
                    KEY_OUT_STAGE to stage.name,
                    KEY_OUT_PROGRESS to clamped,
                    KEY_OUT_MESSAGE to message
                )
            )
            postNotification(materialId, stage, clamped, message)
        }

        if (materialId <= 0L || mediaUriStr.isBlank()) {
            emitStage(
                TranscriptionStage.FAILED, 0,
                "Invalid media reference.",
                errorCode = LocalTranscriptionErrorCode.UNSUPPORTED_MEDIA.name,
                errorMessage = "Missing media file URI for transcription."
            )
            return Result.failure(workDataOf(KEY_OUT_ERROR to "Missing media file URI."))
        }

        val modelSpec = ModelRegistry.findById(modelId)
        if (modelSpec == null) {
            emitStage(
                TranscriptionStage.FAILED, 0,
                "Selected Whisper model was not found.",
                errorCode = LocalTranscriptionErrorCode.MODEL_NOT_INSTALLED.name,
                errorMessage = "Unknown Whisper model ID: $modelId"
            )
            return Result.failure(workDataOf(KEY_OUT_ERROR to "Unknown model."))
        }

        try {
            repo.cleanupOlderJobsForMaterial(materialId, workIdStr)
            emitStage(TranscriptionStage.PREPARING_MEDIA, 2, "Checking model and media file...")

            // Verify model is installed before decoding media
            val modelFile = modelManager.getModelFileIfReady(modelSpec.id)
            if (modelFile == null) {
                val msg = "${modelSpec.displayName} is not downloaded. Download it in Settings or from the transcript panel."
                emitStage(
                    TranscriptionStage.FAILED, 0, msg,
                    errorCode = LocalTranscriptionErrorCode.MODEL_NOT_INSTALLED.name,
                    errorMessage = msg
                )
                return Result.failure(workDataOf(KEY_OUT_ERROR to msg))
            }

            if (isStopped) {
                emitStage(TranscriptionStage.CANCELLED, 0, "Transcription cancelled.")
                return Result.success()
            }

            emitStage(TranscriptionStage.EXTRACTING_AUDIO, 5, "Extracting 16 kHz mono audio locally...")
            val uri = Uri.parse(mediaUriStr)
            val preprocessResult = preprocessor.preprocess(
                uri = uri,
                onProgress = { pct ->
                    // Map audio extraction to 5%..25% of overall progress
                    val mapped = 5 + ((pct * 20) / 100)
                    container.transcriptionManager.publishProgress(
                        TranscriptionProgress(
                            materialId = materialId,
                            stage = TranscriptionStage.EXTRACTING_AUDIO,
                            progressPercent = mapped,
                            message = "Extracting audio ($pct%)...",
                            modelId = modelId
                        )
                    )
                }
            )

            if (preprocessResult is AudioPreprocessResult.Failure) {
                val err = preprocessResult.error
                val stage = if (err.code == LocalTranscriptionErrorCode.CANCELLED || isStopped) {
                    TranscriptionStage.CANCELLED
                } else {
                    TranscriptionStage.FAILED
                }
                emitStage(
                    stage = stage,
                    percent = 0,
                    message = err.message,
                    errorCode = err.code.name,
                    errorMessage = err.message
                )
                return if (stage == TranscriptionStage.CANCELLED) Result.success()
                else Result.failure(workDataOf(KEY_OUT_ERROR to err.message))
            }

            val audio = (preprocessResult as AudioPreprocessResult.Success).audio
            tempPcmFile = audio.pcmFile

            if (isStopped) {
                emitStage(TranscriptionStage.CANCELLED, 0, "Transcription cancelled.")
                return Result.success()
            }

            emitStage(TranscriptionStage.TRANSCRIBING, 26, "Transcribing offline with ${modelSpec.displayName}...")
            val transcribeOutcome = engine.transcribe(
                pcmFile = audio.pcmFile,
                modelSpec = modelSpec,
                language = language,
                autoDetect = autoDetect,
                threads = threads,
                useTokenTimestamps = useTokenTimestamps,
                onProgress = { pct ->
                    // Map native whisper.cpp decoding to 26%..90%
                    val mapped = 26 + ((pct * 64) / 100)
                    container.transcriptionManager.publishProgress(
                        TranscriptionProgress(
                            materialId = materialId,
                            stage = TranscriptionStage.TRANSCRIBING,
                            progressPercent = mapped,
                            message = "Transcribing offline ($pct%)...",
                            modelId = modelId
                        )
                    )
                    if (pct % 10 == 0) {
                        postNotification(materialId, TranscriptionStage.TRANSCRIBING, mapped, "Transcribing offline ($pct%)...")
                    }
                }
            )

            if (isStopped) {
                emitStage(TranscriptionStage.CANCELLED, 0, "Transcription cancelled.")
                return Result.success()
            }

            when (transcribeOutcome) {
                is EngineTranscribeOutcome.Failure -> {
                    val err = transcribeOutcome.error
                    val stage = if (err.code == LocalTranscriptionErrorCode.CANCELLED) {
                        TranscriptionStage.CANCELLED
                    } else {
                        TranscriptionStage.FAILED
                    }
                    emitStage(
                        stage = stage,
                        percent = 0,
                        message = err.message,
                        errorCode = err.code.name,
                        errorMessage = err.message
                    )
                    return if (stage == TranscriptionStage.CANCELLED) Result.success()
                    else Result.failure(workDataOf(KEY_OUT_ERROR to err.message))
                }

                is EngineTranscribeOutcome.Success -> {
                    val result = transcribeOutcome.result
                    emitStage(
                        TranscriptionStage.PROCESSING_TIMESTAMPS, 92,
                        "Finalizing timestamps and sentence cues...",
                        detectedLanguage = result.detectedLanguage,
                        provenance = result.overallProvenance
                    )

                    emitStage(
                        TranscriptionStage.SAVING_TRANSCRIPT, 96,
                        "Saving transcript to your library...",
                        detectedLanguage = result.detectedLanguage,
                        provenance = result.overallProvenance
                    )

                    val saved = repo.saveLocalTranscriptionResult(materialId, result)
                    val wordTimedCount = result.cues.count {
                        it.words.isNotEmpty() && it.provenance == TimingProvenance.ENGINE_TOKEN_DERIVED
                    }
                    val doneMsg = when {
                        saved is com.example.data.repository.AttachTranscriptResult.Failure -> saved.message
                        wordTimedCount > 0 -> "Saved ${result.cues.size} cues with Whisper token timing ($wordTimedCount cues)."
                        else -> "Saved ${result.cues.size} cues with sentence-level sync."
                    }
                    if (saved is com.example.data.repository.AttachTranscriptResult.Failure) {
                        emitStage(
                            TranscriptionStage.FAILED, 0, doneMsg,
                            errorCode = LocalTranscriptionErrorCode.STORAGE_ERROR.name,
                            errorMessage = doneMsg
                        )
                        return Result.failure(workDataOf(KEY_OUT_ERROR to doneMsg))
                    }

                    emitStage(
                        TranscriptionStage.COMPLETED, 100, doneMsg,
                        detectedLanguage = result.detectedLanguage,
                        provenance = result.overallProvenance,
                        cueCount = result.cues.size,
                        wordTimedCueCount = wordTimedCount,
                        elapsedMs = result.elapsedMs
                    )
                    return Result.success(
                        workDataOf(
                            KEY_OUT_STAGE to TranscriptionStage.COMPLETED.name,
                            KEY_OUT_PROGRESS to 100,
                            KEY_OUT_MESSAGE to doneMsg
                        )
                    )
                }
            }
        } catch (ce: CancellationException) {
            engine.requestCancel()
            emitStage(TranscriptionStage.CANCELLED, 0, "Transcription cancelled. Previous transcript was preserved.")
            throw ce
        } catch (t: Throwable) {
            val msg = "Transcription stopped: ${t.message ?: t.javaClass.simpleName}"
            emitStage(
                TranscriptionStage.FAILED, 0, msg,
                errorCode = LocalTranscriptionErrorCode.UNKNOWN.name,
                errorMessage = msg
            )
            return Result.failure(workDataOf(KEY_OUT_ERROR to msg))
        } finally {
            runCatching { tempPcmFile?.delete() }
            runCatching { preprocessor.cleanupTempFiles() }
        }
    }

    private fun postNotification(materialId: Long, stage: TranscriptionStage, percent: Int, text: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                applicationContext,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return
        }
        val nm = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && nm.getNotificationChannel(CHANNEL_ID) == null) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Offline Transcription",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Progress updates while Whisper transcribes local media offline."
            }
            nm.createNotificationChannel(channel)
        }

        val builder = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification_book)
            .setContentTitle(
                when (stage) {
                    TranscriptionStage.COMPLETED -> "Transcript Ready"
                    TranscriptionStage.FAILED -> "Transcription Failed"
                    TranscriptionStage.CANCELLED -> "Transcription Cancelled"
                    else -> "Transcribing on Device"
                }
            )
            .setContentText(text)
            .setOnlyAlertOnce(true)
            .setOngoing(!stage.isTerminal)
            .setAutoCancel(stage.isTerminal)

        if (!stage.isTerminal) {
            builder.setProgress(100, percent.coerceIn(0, 100), stage == TranscriptionStage.PREPARING_MEDIA)
        } else {
            builder.setProgress(0, 0, false)
        }

        runCatching {
            NotificationManagerCompat.from(applicationContext)
                .notify(NOTIFICATION_ID_BASE + (materialId % 100).toInt(), builder.build())
        }
    }
}
