package com.example.core.transcription

import android.content.Context
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.example.data.local.TranscriptionJobEntity
import com.example.data.repository.FluentPathRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Coordinates WorkManager-backed on-device transcription jobs, exposes live per-material
 * progress state across navigation, and restores last persisted job states from Room.
 */
class TranscriptionManager(
    private val context: Context,
    private val repository: FluentPathRepository,
    val modelManager: ModelManager,
    private val engine: LocalTranscriptionEngine
) {
    private val workManager: WorkManager by lazy { WorkManager.getInstance(context) }

    private val _progressByMaterial = MutableStateFlow<Map<Long, TranscriptionProgress>>(emptyMap())
    val progressByMaterial: StateFlow<Map<Long, TranscriptionProgress>> = _progressByMaterial.asStateFlow()

    fun publishProgress(progress: TranscriptionProgress) {
        if (progress.materialId <= 0L) return
        _progressByMaterial.update { it + (progress.materialId to progress) }
    }

    fun clearProgress(materialId: Long) {
        _progressByMaterial.update { it - materialId }
    }

    fun restoreFromEntity(job: TranscriptionJobEntity?) {
        if (job == null) return
        val existing = _progressByMaterial.value[job.materialId]
        // Do not overwrite an active in-memory progress flow with stale DB state.
        if (existing != null && existing.isActive) return
        val stage = runCatching { TranscriptionStage.valueOf(job.stage) }
            .getOrDefault(TranscriptionStage.IDLE)
        val provenance = job.timingProvenance?.let { TimingProvenance.fromString(it) }
        publishProgress(
            TranscriptionProgress(
                materialId = job.materialId,
                stage = stage,
                progressPercent = job.progressPercent,
                message = job.message,
                modelId = job.modelId,
                detectedLanguage = job.detectedLanguage,
                timingProvenance = provenance,
                errorCode = job.errorCode,
                errorMessage = job.errorMessage,
                cueCount = job.cueCount,
                wordTimedCueCount = job.wordTimedCueCount,
                elapsedMs = job.elapsedMs
            )
        )
    }

    /**
     * Enqueues an offline transcription job for a local audio/video material.
     * Uses `ExistingWorkPolicy.KEEP` to prevent duplicate simultaneous jobs for the same item.
     */
    fun startTranscription(
        materialId: Long,
        mediaUri: String,
        modelId: String,
        language: String,
        autoDetect: Boolean,
        threads: Int,
        useTokenTimestamps: Boolean = true
    ): String {
        val uniqueName = LocalTranscriptionWorker.uniqueWorkName(materialId)
        val request = OneTimeWorkRequestBuilder<LocalTranscriptionWorker>()
            .setInputData(
                workDataOf(
                    LocalTranscriptionWorker.KEY_MATERIAL_ID to materialId,
                    LocalTranscriptionWorker.KEY_MEDIA_URI to mediaUri,
                    LocalTranscriptionWorker.KEY_MODEL_ID to modelId,
                    LocalTranscriptionWorker.KEY_LANGUAGE to language,
                    LocalTranscriptionWorker.KEY_AUTO_DETECT to autoDetect,
                    LocalTranscriptionWorker.KEY_THREADS to threads,
                    LocalTranscriptionWorker.KEY_USE_TOKEN_TIMESTAMPS to useTokenTimestamps
                )
            )
            .addTag(uniqueName)
            .addTag("local_transcription")
            .build()

        publishProgress(
            TranscriptionProgress(
                materialId = materialId,
                stage = TranscriptionStage.PREPARING_MEDIA,
                progressPercent = 1,
                message = "Starting offline transcription...",
                modelId = modelId
            )
        )

        workManager.enqueueUniqueWork(uniqueName, ExistingWorkPolicy.KEEP, request)
        return request.id.toString()
    }

    fun cancelTranscription(materialId: Long) {
        engine.requestCancel()
        val uniqueName = LocalTranscriptionWorker.uniqueWorkName(materialId)
        workManager.cancelUniqueWork(uniqueName)
        publishProgress(
            TranscriptionProgress(
                materialId = materialId,
                stage = TranscriptionStage.CANCELLED,
                progressPercent = 0,
                message = "Cancelling transcription..."
            )
        )
    }

    suspend fun releaseIdleEngine() {
        engine.releaseIdleModel()
    }
}
