package com.example.data.repository

import com.example.core.FsrsCardState
import com.example.core.FsrsScheduler
import com.example.core.LearningStatus
import com.example.core.OfflineLexicon
import com.example.core.ParsedCue
import com.example.core.ReviewRating
import com.example.core.SubtitleParser
import com.example.data.local.CollectionEntity
import com.example.data.local.FluentPathDatabase
import com.example.data.local.LearningMaterialEntity
import com.example.data.local.NotificationScheduleEntity
import com.example.data.local.ReadingProgressEntity
import com.example.data.local.ReviewEventEntity
import com.example.data.local.ReviewSessionEntity
import com.example.data.local.SubtitleCueEntity
import com.example.data.local.UserPreferenceEntity
import com.example.data.local.VocabEntity
import com.example.data.local.VocabExampleEntity
import com.example.data.local.VocabSynonymEntity
import com.example.data.local.VocabWithDetails
import kotlinx.coroutines.flow.Flow

sealed interface SaveVocabResult {
    data class Created(val id: Long) : SaveVocabResult
    data class DuplicateFound(val existing: VocabEntity) : SaveVocabResult
}

data class VocabDraft(
    val id: Long = 0,
    val term: String,
    val arabicTranslation: String,
    val englishDefinition: String,
    val partOfSpeech: String = "word",
    val ipaPronunciation: String = "",
    val difficultyLevel: String = "Intermediate",
    val entryType: String = "Single Word",
    val sourceLabel: String = "Manual Entry",
    val sourceMaterialId: Long? = null,
    val collectionId: Long? = null,
    val contextSentence: String = "",
    val synonyms: List<String> = emptyList(),
    val examples: List<String> = emptyList(),
    val notes: String = ""
)

class FluentPathRepository(private val db: FluentPathDatabase) {

    val collections: Flow<List<CollectionEntity>> = db.collectionDao().observeAll()
    val materials: Flow<List<LearningMaterialEntity>> = db.learningMaterialDao().observeAll()
    val vocabulary: Flow<List<VocabWithDetails>> = db.vocabDao().observeAllWithDetails()
    val reviewSessions: Flow<List<ReviewSessionEntity>> = db.reviewDao().observeSessions()
    val reviewEvents: Flow<List<ReviewEventEntity>> = db.reviewDao().observeAllEvents()
    val notificationSchedules: Flow<List<NotificationScheduleEntity>> = db.notificationScheduleDao().observeAll()

    fun observeMaterial(id: Long): Flow<LearningMaterialEntity?> = db.learningMaterialDao().observeById(id)
    fun observeSubtitles(materialId: Long): Flow<List<SubtitleCueEntity>> = db.learningMaterialDao().observeSubtitles(materialId)
    fun observeVocabDetail(id: Long): Flow<VocabWithDetails?> = db.vocabDao().observeByIdWithDetails(id)
    fun observeVocabHistory(vocabId: Long): Flow<List<ReviewEventEntity>> = db.reviewDao().observeEventsForVocab(vocabId)

    suspend fun ensureSeededIfFirstLaunch() {
        val flag = db.userPreferenceDao().get("seeded_v1")
        if (flag != null) return

        val colStories = db.collectionDao().insert(CollectionEntity(name = "Daily Stories", category = "Reading")).takeIf { it > 0 }
            ?: db.collectionDao().findByName("Daily Stories")?.id
        val colSpeaking = db.collectionDao().insert(CollectionEntity(name = "Listening & Video", category = "Media")).takeIf { it > 0 }
            ?: db.collectionDao().findByName("Listening & Video")?.id

        val storyText = """
            Every morning before the city wakes up, Maya brews a warm cup of tea and opens her notebook. She used to feel reluctant to speak English aloud, afraid that a small mistake would ruin the whole conversation. Her habits started to change when she chose curiosity over perfection. Instead of memorizing long lists that felt overwhelming, she decided to break down each short story into calm, meaningful sentences. She paid close attention to the rhythm of natural American speech and glanced at unfamiliar words only after listening once. Whenever a phrase stood out, she wrote it down with the full context sentence so her memory could absorb it effortlessly. Eventually, the steady practice created real momentum, and the words she once struggled to figure out began returning on their own. Learning a language is not about rushing toward the finish line; it is about showing up with quiet resilience every single day.
        """.trimIndent().replace(Regex("\\s+"), " ")

        val storyId = db.learningMaterialDao().insert(
            LearningMaterialEntity(
                title = "The Quiet Habit of Fluency",
                contentType = "STORY",
                sourceRef = "Built-in starter story",
                extractedText = storyText,
                processingStatus = "READY",
                statusNote = "Includes offline word lookup and sentence-by-sentence TTS.",
                collectionId = colStories,
                category = "Reading"
            )
        )
        val storyCues = SubtitleParser.splitPlainTextToCues(storyText).map {
            SubtitleCueEntity(
                materialId = storyId,
                orderIndex = it.orderIndex,
                startMs = it.startMs,
                endMs = it.endMs,
                text = it.text
            )
        }
        db.learningMaterialDao().insertSubtitles(storyCues)

        val articleText = """
            Good communication helps everyone stay on the same page. When a colleague shares a new perspective, try to listen carefully before offering your own opinion. Subtle differences in word choice can completely shift the tone of a message. If an instruction feels unclear, politely ask the speaker to clarify the key point rather than guessing. Over time, consistent active listening will make your everyday English feel more natural and fluent.
        """.trimIndent().replace(Regex("\\s+"), " ")

        val articleId = db.learningMaterialDao().insert(
            LearningMaterialEntity(
                title = "Clear Communication at Work",
                contentType = "ARTICLE",
                sourceRef = "Built-in starter article",
                extractedText = articleText,
                processingStatus = "READY",
                statusNote = "Tap any highlighted word or idiom to save it to your vocabulary.",
                collectionId = colStories,
                category = "Career"
            )
        )
        db.learningMaterialDao().insertSubtitles(
            SubtitleParser.splitPlainTextToCues(articleText).map {
                SubtitleCueEntity(materialId = articleId, orderIndex = it.orderIndex, startMs = it.startMs, endMs = it.endMs, text = it.text)
            }
        )

        // Starter YouTube placeholder note showing honest NEEDS_CAPTIONS flow
        db.learningMaterialDao().insert(
            LearningMaterialEntity(
                title = "Share Any YouTube Video Here",
                contentType = "YOUTUBE",
                sourceRef = "https://www.youtube.com/watch?v=dQw4w9WgXcQ",
                youtubeVideoId = null,
                extractedText = "",
                processingStatus = "NEEDS_CAPTIONS",
                statusNote = "Tip: Open YouTube, tap Share, and choose FluentPath. Then import an SRT/VTT file or paste the transcript to sync word-by-word.",
                collectionId = colSpeaking,
                category = "Video"
            )
        )

        // Seed 6 curated starter vocabulary words directly from the starter story — NO fake review events!
        val seedTerms = listOf("eventually", "reluctant", "curiosity", "break down", "momentum", "resilience")
        val now = System.currentTimeMillis()
        for ((i, term) in seedTerms.withIndex()) {
            val lex = OfflineLexicon.lookup(term) ?: continue
            val vocabId = db.vocabDao().insert(
                VocabEntity(
                    term = lex.term.replaceFirstChar { it.uppercase() },
                    normalizedTerm = SubtitleParser.normalizeTerm(lex.term),
                    arabicTranslation = lex.arabicTranslation,
                    englishDefinition = lex.englishDefinition,
                    partOfSpeech = lex.partOfSpeech,
                    ipaPronunciation = lex.ipa,
                    difficultyLevel = lex.difficultyLevel,
                    entryType = lex.entryType,
                    sourceLabel = "The Quiet Habit of Fluency",
                    sourceMaterialId = storyId,
                    collectionId = colStories,
                    contextSentence = lex.examples.firstOrNull().orEmpty(),
                    dateAdded = now - (seedTerms.size - i) * 60_000L,
                    nextReviewAt = now,
                    learningStatus = LearningStatus.NEW.name,
                    masteryScore = 0
                )
            )
            db.vocabDao().insertSynonyms(
                lex.synonyms.mapIndexed { idx, s -> VocabSynonymEntity(vocabId = vocabId, synonym = s, orderIndex = idx) }
            )
            db.vocabDao().insertExamples(
                lex.examples.mapIndexed { idx, ex -> VocabExampleEntity(vocabId = vocabId, sentence = ex, orderIndex = idx) }
            )
        }

        // Default morning reminder schedule (9:00 AM)
        db.notificationScheduleDao().insert(
            NotificationScheduleEntity(
                label = "Morning Vocabulary",
                hour = 9,
                minute = 0,
                isEnabled = true
            )
        )

        db.userPreferenceDao().put(UserPreferenceEntity("seeded_v1", "true"))
    }

    suspend fun findDuplicateVocab(term: String): VocabEntity? {
        return db.vocabDao().findByNormalizedTerm(SubtitleParser.normalizeTerm(term))
    }

    suspend fun saveNewVocab(draft: VocabDraft): SaveVocabResult {
        val norm = SubtitleParser.normalizeTerm(draft.term)
        val existing = db.vocabDao().findByNormalizedTerm(norm)
        if (existing != null) {
            return SaveVocabResult.DuplicateFound(existing)
        }
        val entity = VocabEntity(
            term = draft.term.trim(),
            normalizedTerm = norm,
            arabicTranslation = draft.arabicTranslation.trim(),
            englishDefinition = draft.englishDefinition.trim(),
            partOfSpeech = draft.partOfSpeech.trim().ifBlank { "word" },
            ipaPronunciation = draft.ipaPronunciation.trim(),
            difficultyLevel = draft.difficultyLevel,
            entryType = draft.entryType,
            sourceLabel = draft.sourceLabel.ifBlank { "Manual Entry" },
            sourceMaterialId = draft.sourceMaterialId,
            collectionId = draft.collectionId,
            contextSentence = draft.contextSentence.trim(),
            nextReviewAt = System.currentTimeMillis(),
            learningStatus = LearningStatus.NEW.name
        )
        val id = db.vocabDao().insert(entity)
        replaceSynonymsAndExamples(id, draft.synonyms, draft.examples)
        return SaveVocabResult.Created(id)
    }

    suspend fun updateExistingVocab(
        existing: VocabEntity,
        draft: VocabDraft,
        preserveHistory: Boolean = true,
        incrementEncounter: Boolean = false
    ) {
        val updated = existing.copy(
            term = draft.term.trim().ifBlank { existing.term },
            normalizedTerm = SubtitleParser.normalizeTerm(draft.term.ifBlank { existing.term }),
            arabicTranslation = draft.arabicTranslation.trim().ifBlank { existing.arabicTranslation },
            englishDefinition = draft.englishDefinition.trim().ifBlank { existing.englishDefinition },
            partOfSpeech = draft.partOfSpeech.trim().ifBlank { existing.partOfSpeech },
            ipaPronunciation = draft.ipaPronunciation.trim().ifBlank { existing.ipaPronunciation },
            difficultyLevel = draft.difficultyLevel,
            entryType = draft.entryType,
            contextSentence = draft.contextSentence.trim().ifBlank { existing.contextSentence },
            collectionId = draft.collectionId ?: existing.collectionId,
            notes = draft.notes,
            encounterCount = existing.encounterCount + if (incrementEncounter) 1 else 0,
            // Preserve FSRS review history strictly when requested
            stability = if (preserveHistory) existing.stability else 0.0,
            difficulty = if (preserveHistory) existing.difficulty else 5.0,
            reps = if (preserveHistory) existing.reps else 0,
            lapses = if (preserveHistory) existing.lapses else 0,
            successfulRecalls = if (preserveHistory) existing.successfulRecalls else 0,
            failedRecalls = if (preserveHistory) existing.failedRecalls else 0,
            consecutiveSuccesses = if (preserveHistory) existing.consecutiveSuccesses else 0,
            lastReviewAt = if (preserveHistory) existing.lastReviewAt else null,
            nextReviewAt = if (preserveHistory) existing.nextReviewAt else System.currentTimeMillis(),
            learningStatus = if (preserveHistory) existing.learningStatus else LearningStatus.NEW.name,
            masteryScore = if (preserveHistory) existing.masteryScore else 0
        )
        db.vocabDao().update(updated)
        if (draft.synonyms.isNotEmpty() || draft.examples.isNotEmpty()) {
            replaceSynonymsAndExamples(existing.id, draft.synonyms, draft.examples)
        }
    }

    suspend fun incrementVocabEncounter(vocabId: Long) {
        db.vocabDao().incrementEncounter(vocabId)
    }

    private suspend fun replaceSynonymsAndExamples(
        vocabId: Long,
        synonyms: List<String>,
        examples: List<String>
    ) {
        val cleanSyn = synonyms.map { it.trim() }.filter { it.isNotEmpty() }.take(3)
        val cleanEx = examples.map { it.trim() }.filter { it.isNotEmpty() }.take(3)
        if (cleanSyn.isNotEmpty()) {
            db.vocabDao().deleteSynonyms(vocabId)
            db.vocabDao().insertSynonyms(cleanSyn.mapIndexed { i, s -> VocabSynonymEntity(vocabId = vocabId, synonym = s, orderIndex = i) })
        }
        if (cleanEx.isNotEmpty()) {
            db.vocabDao().deleteExamples(vocabId)
            db.vocabDao().insertExamples(cleanEx.mapIndexed { i, e -> VocabExampleEntity(vocabId = vocabId, sentence = e, orderIndex = i) })
        }
    }

    suspend fun deleteVocab(id: Long) {
        db.vocabDao().deleteById(id)
    }

    suspend fun createCollection(name: String, category: String = "General"): Long {
        val existing = db.collectionDao().findByName(name.trim())
        if (existing != null) return existing.id
        return db.collectionDao().insert(CollectionEntity(name = name.trim(), category = category))
    }

    suspend fun addLearningMaterial(
        title: String,
        contentType: String,
        sourceRef: String,
        extractedText: String,
        category: String = "General",
        collectionId: Long? = null,
        youtubeVideoId: String? = null,
        statusNote: String = ""
    ): Long {
        val parsedCues: List<ParsedCue> = when {
            contentType in setOf("SRT", "VTT") -> SubtitleParser.parseSubtitles(extractedText)
            extractedText.isNotBlank() -> SubtitleParser.splitPlainTextToCues(extractedText)
            else -> emptyList()
        }
        val status = when {
            contentType == "YOUTUBE" && parsedCues.isEmpty() -> "NEEDS_CAPTIONS"
            contentType == "AUDIO" && parsedCues.isEmpty() -> "READY"
            parsedCues.isEmpty() && extractedText.isBlank() -> "NEEDS_CAPTIONS"
            else -> "READY"
        }
        val materialId = db.learningMaterialDao().insert(
            LearningMaterialEntity(
                title = title.trim().ifBlank { "Untitled $contentType" },
                contentType = contentType,
                sourceRef = sourceRef.trim(),
                youtubeVideoId = youtubeVideoId,
                extractedText = extractedText.trim(),
                processingStatus = status,
                statusNote = statusNote.ifBlank {
                    if (status == "NEEDS_CAPTIONS") {
                        "Automatic YouTube captions are not directly extracted. Import an SRT/VTT file or paste the transcript below."
                    } else ""
                },
                category = category,
                collectionId = collectionId
            )
        )
        if (parsedCues.isNotEmpty()) {
            db.learningMaterialDao().insertSubtitles(
                parsedCues.map {
                    SubtitleCueEntity(
                        materialId = materialId,
                        orderIndex = it.orderIndex,
                        startMs = it.startMs,
                        endMs = it.endMs,
                        text = it.text
                    )
                }
            )
        }
        return materialId
    }

    suspend fun attachSubtitlesToMaterial(materialId: Long, rawSubtitles: String): Int {
        val cues = SubtitleParser.parseSubtitles(rawSubtitles)
        if (cues.isEmpty()) return 0
        db.learningMaterialDao().deleteSubtitles(materialId)
        db.learningMaterialDao().insertSubtitles(
            cues.map {
                SubtitleCueEntity(
                    materialId = materialId,
                    orderIndex = it.orderIndex,
                    startMs = it.startMs,
                    endMs = it.endMs,
                    text = it.text
                )
            }
        )
        val existing = db.learningMaterialDao().getById(materialId)
        if (existing != null) {
            db.learningMaterialDao().update(
                existing.copy(
                    extractedText = cues.joinToString(" ") { it.text },
                    processingStatus = "READY",
                    statusNote = "${cues.size} synchronized subtitle cues imported."
                )
            )
        }
        return cues.size
    }

    suspend fun updateMaterial(material: LearningMaterialEntity) {
        db.learningMaterialDao().update(material)
    }

    suspend fun deleteMaterial(material: LearningMaterialEntity) {
        // VocabEntity uses ForeignKey.SET_NULL so saved vocabulary and history are preserved!
        db.learningMaterialDao().delete(material)
    }

    suspend fun getReadingProgress(materialId: Long): ReadingProgressEntity? {
        return db.learningMaterialDao().getReadingProgress(materialId)
    }

    suspend fun saveReadingProgress(
        materialId: Long,
        sentenceIndex: Int,
        totalSentences: Int,
        positionMs: Long = 0L
    ) {
        val now = System.currentTimeMillis()
        db.learningMaterialDao().upsertReadingProgress(
            ReadingProgressEntity(
                materialId = materialId,
                lastSentenceIndex = sentenceIndex.coerceAtLeast(0),
                lastPositionMs = positionMs.coerceAtLeast(0L),
                updatedAt = now
            )
        )
        val percent = if (totalSentences > 0) {
            (((sentenceIndex + 1).toFloat() / totalSentences) * 100).toInt().coerceIn(0, 100)
        } else 0
        db.learningMaterialDao().updateProgress(materialId, percent, percent >= 95, now)
    }

    suspend fun getDueVocabulary(nowMs: Long = System.currentTimeMillis()): List<VocabWithDetails> {
        val dueEntities = db.vocabDao().getDueWords(nowMs)
        return dueEntities.mapNotNull { db.vocabDao().getByIdWithDetails(it.id) }
    }

    suspend fun getAllVocabularySnapshot(): List<VocabWithDetails> {
        return db.vocabDao().getAll().mapNotNull { db.vocabDao().getByIdWithDetails(it.id) }
    }

    suspend fun startReviewSession(): Long {
        return db.reviewDao().insertSession(ReviewSessionEntity(startedAt = System.currentTimeMillis()))
    }

    suspend fun completeReviewSession(sessionId: Long, totalReviewed: Int, correctCount: Int, avgMs: Long) {
        db.reviewDao().updateSession(
            ReviewSessionEntity(
                id = sessionId,
                startedAt = System.currentTimeMillis() - (totalReviewed * avgMs),
                endedAt = System.currentTimeMillis(),
                totalReviewed = totalReviewed,
                correctCount = correctCount,
                averageResponseMs = avgMs
            )
        )
    }

    suspend fun recordReview(
        vocab: VocabEntity,
        sessionId: Long?,
        rating: ReviewRating,
        exerciseType: String,
        responseTimeMs: Long,
        nowMs: Long = System.currentTimeMillis()
    ): VocabEntity {
        val currentState = FsrsCardState(
            stability = vocab.stability,
            difficulty = vocab.difficulty,
            reps = vocab.reps,
            lapses = vocab.lapses,
            successfulRecalls = vocab.successfulRecalls,
            failedRecalls = vocab.failedRecalls,
            consecutiveSuccesses = vocab.consecutiveSuccesses,
            intervalDays = vocab.intervalDays,
            lastReviewAt = vocab.lastReviewAt,
            nextReviewAt = vocab.nextReviewAt,
            status = runCatching { LearningStatus.valueOf(vocab.learningStatus) }.getOrDefault(LearningStatus.NEW)
        )
        val result = FsrsScheduler.schedule(currentState, rating, nowMs)
        val next = result.updatedState
        val mastery = FsrsScheduler.calculateMasteryScore(next, nowMs)

        val updatedVocab = vocab.copy(
            stability = next.stability,
            difficulty = next.difficulty,
            reps = next.reps,
            lapses = next.lapses,
            successfulRecalls = next.successfulRecalls,
            failedRecalls = next.failedRecalls,
            consecutiveSuccesses = next.consecutiveSuccesses,
            intervalDays = next.intervalDays,
            lastReviewAt = next.lastReviewAt,
            nextReviewAt = next.nextReviewAt,
            learningStatus = next.status.name,
            masteryScore = mastery
        )
        db.vocabDao().update(updatedVocab)

        db.reviewDao().insertEvent(
            ReviewEventEntity(
                vocabId = vocab.id,
                sessionId = sessionId,
                rating = rating.value,
                exerciseType = exerciseType,
                wasCorrect = rating != ReviewRating.AGAIN,
                responseTimeMs = responseTimeMs,
                intervalAfterDays = result.scheduledIntervalDays,
                stabilityAfter = next.stability,
                reviewedAt = nowMs
            )
        )
        return updatedVocab
    }

    suspend fun addNotificationSchedule(label: String, hour: Int, minute: Int): Long {
        return db.notificationScheduleDao().insert(
            NotificationScheduleEntity(label = label.trim().ifBlank { "English Reminder" }, hour = hour, minute = minute, isEnabled = true)
        )
    }

    suspend fun updateNotificationSchedule(schedule: NotificationScheduleEntity) {
        db.notificationScheduleDao().update(schedule)
    }

    suspend fun deleteNotificationSchedule(schedule: NotificationScheduleEntity) {
        db.notificationScheduleDao().delete(schedule)
    }
}
