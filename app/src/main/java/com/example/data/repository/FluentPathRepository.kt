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

import com.example.core.SubtitleFormat
import com.example.core.SubtitleParseResult
import com.example.core.TimingSource
import com.example.core.YouTubeCaptionFetchResult
import com.example.core.transcription.LocalTranscriptionResult
import com.example.core.transcription.TimingProvenance
import com.example.data.local.SubtitleCueWithWords
import com.example.data.local.SubtitleWordEntity
import com.example.data.local.TranscriptionJobEntity
import com.example.core.companion.CompanionMemoryLogic
import com.example.data.local.CompanionMemoryEntity
import com.example.data.local.CompanionProfileEntity
import com.example.data.local.SavedSentenceEntity
import com.example.data.local.SavedSentenceWithVocab
import com.example.data.local.SentenceVocabEntity
import com.example.data.local.VocabCollocationEntity

sealed interface SaveVocabResult {
    data class Created(val id: Long) : SaveVocabResult
    data class DuplicateFound(val existing: VocabEntity) : SaveVocabResult
}

sealed interface AttachTranscriptResult {
    data class Success(
        val cueCount: Int,
        val wordTimedCueCount: Int,
        val format: SubtitleFormat,
        val warnings: List<String> = emptyList()
    ) : AttachTranscriptResult

    data class Failure(val message: String) : AttachTranscriptResult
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
    val collocations: List<String> = emptyList(),
    val notes: String = ""
)

sealed interface SaveSentenceResult {
    data class Created(val id: Long) : SaveSentenceResult
    data class AlreadySaved(val existing: SavedSentenceEntity) : SaveSentenceResult
}

class FluentPathRepository(private val db: FluentPathDatabase) {

    val collections: Flow<List<CollectionEntity>> = db.collectionDao().observeAll()
    val materials: Flow<List<LearningMaterialEntity>> = db.learningMaterialDao().observeAll()
    val vocabulary: Flow<List<VocabWithDetails>> = db.vocabDao().observeAllWithDetails()
    val reviewSessions: Flow<List<ReviewSessionEntity>> = db.reviewDao().observeSessions()
    val reviewEvents: Flow<List<ReviewEventEntity>> = db.reviewDao().observeAllEvents()
    val notificationSchedules: Flow<List<NotificationScheduleEntity>> = db.notificationScheduleDao().observeAll()
    val savedSentences: Flow<List<SavedSentenceWithVocab>> = db.savedSentenceDao().observeAllWithVocab()
    val companionProfile: Flow<CompanionProfileEntity?> = db.companionDao().observeProfile()
    val companionMemories: Flow<List<CompanionMemoryEntity>> = db.companionDao().observeMemories()

    fun observeMaterial(id: Long): Flow<LearningMaterialEntity?> = db.learningMaterialDao().observeById(id)
    fun observeSubtitles(materialId: Long): Flow<List<SubtitleCueEntity>> = db.learningMaterialDao().observeSubtitles(materialId)
    fun observeSubtitlesWithWords(materialId: Long): Flow<List<SubtitleCueWithWords>> = db.learningMaterialDao().observeSubtitlesWithWords(materialId)
    fun observeVocabDetail(id: Long): Flow<VocabWithDetails?> = db.vocabDao().observeByIdWithDetails(id)
    fun observeVocabHistory(vocabId: Long): Flow<List<ReviewEventEntity>> = db.reviewDao().observeEventsForVocab(vocabId)
    fun observeTranscriptionJobs(): Flow<List<TranscriptionJobEntity>> = db.transcriptionJobDao().observeAll()
    fun observeLatestTranscriptionJob(materialId: Long): Flow<TranscriptionJobEntity?> = db.transcriptionJobDao().observeLatestForMaterial(materialId)
    suspend fun getLatestTranscriptionJob(materialId: Long): TranscriptionJobEntity? = db.transcriptionJobDao().getLatestForMaterial(materialId)
    suspend fun upsertTranscriptionJob(job: TranscriptionJobEntity) = db.transcriptionJobDao().upsert(job)
    suspend fun cleanupOlderJobsForMaterial(materialId: Long, keepWorkId: String) = db.transcriptionJobDao().deleteOlderForMaterial(materialId, keepWorkId)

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

        // Starter YouTube guide card (no broken placeholder URL)
        db.learningMaterialDao().insert(
            LearningMaterialEntity(
                title = "Share Any YouTube Video Here",
                contentType = "YOUTUBE",
                sourceRef = "",
                youtubeVideoId = null,
                extractedText = "",
                processingStatus = "NEEDS_CAPTIONS",
                statusNote = "Tip: Open YouTube, tap Share, and choose FluentPath — or add a YouTube URL in Library. Import an SRT/VTT file or paste text for YouTube transcripts; import a local audio/video file for offline Whisper transcription.",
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
        replaceCollocations(id, draft.collocations)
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
        if (draft.collocations.isNotEmpty()) {
            replaceCollocations(existing.id, draft.collocations)
        }
    }

    private suspend fun replaceCollocations(vocabId: Long, collocations: List<String>) {
        val clean = collocations.map { it.trim() }.filter { it.isNotEmpty() }.distinct().take(6)
        if (clean.isEmpty()) return
        db.vocabDao().deleteCollocations(vocabId)
        db.vocabDao().insertCollocations(
            clean.mapIndexed { i, c -> VocabCollocationEntity(vocabId = vocabId, collocation = c, orderIndex = i) }
        )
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
        val parseOutcome = when {
            contentType in setOf("SRT", "VTT") -> SubtitleParser.parseStrict(extractedText, filenameHint = "file.${contentType.lowercase()}")
            contentType == "YOUTUBE" && extractedText.isNotBlank() -> SubtitleParser.parseStrict(extractedText)
            extractedText.isNotBlank() -> SubtitleParseResult.Success(
                cues = SubtitleParser.splitPlainTextToCues(extractedText),
                format = SubtitleFormat.UNTIMED_TEXT,
                hasWordTimings = false
            )
            else -> null
        }
        val parsedCues: List<ParsedCue> = when (parseOutcome) {
            is SubtitleParseResult.Success -> parseOutcome.cues
            else -> emptyList()
        }
        val status = when {
            contentType == "YOUTUBE" && parsedCues.isEmpty() -> "NEEDS_CAPTIONS"
            contentType in setOf("AUDIO", "VIDEO") && parsedCues.isEmpty() -> "READY"
            parsedCues.isEmpty() && extractedText.isBlank() -> "NEEDS_CAPTIONS"
            parseOutcome is SubtitleParseResult.Error -> "ERROR"
            else -> "READY"
        }
        val computedNote = statusNote.ifBlank {
            when {
                parseOutcome is SubtitleParseResult.Error -> parseOutcome.message
                status == "NEEDS_CAPTIONS" -> "No transcript attached yet. Import an SRT/VTT file or paste transcript text."
                parseOutcome is SubtitleParseResult.Success && parseOutcome.hasWordTimings ->
                    "Imported ${parsedCues.size} cues with word-level timing (${parseOutcome.format.label})."
                parseOutcome is SubtitleParseResult.Success && parseOutcome.format == SubtitleFormat.UNTIMED_TEXT && contentType == "YOUTUBE" ->
                    "Attached ${parsedCues.size} untimed sentences (no timestamps). Auto-sync requires SRT/VTT timing."
                else -> ""
            }
        }
        val materialId = db.learningMaterialDao().insert(
            LearningMaterialEntity(
                title = title.trim().ifBlank { "Untitled $contentType" },
                contentType = contentType,
                sourceRef = sourceRef.trim(),
                youtubeVideoId = youtubeVideoId,
                extractedText = extractedText.trim(),
                processingStatus = status,
                statusNote = computedNote,
                category = category,
                collectionId = collectionId
            )
        )
        if (parsedCues.isNotEmpty()) {
            persistParsedCues(materialId, parsedCues)
        }
        return materialId
    }

    suspend fun attachSubtitlesToMaterial(
        materialId: Long,
        rawSubtitles: String,
        filenameHint: String? = null
    ): AttachTranscriptResult {
        return when (val parsed = SubtitleParser.parseStrict(rawSubtitles, filenameHint)) {
            is SubtitleParseResult.Error -> AttachTranscriptResult.Failure(parsed.message)
            is SubtitleParseResult.Success -> {
                val wordTimedCount = parsed.cues.count { it.words.isNotEmpty() }
                persistParsedCues(materialId, parsed.cues)
                val existing = db.learningMaterialDao().getById(materialId)
                if (existing != null) {
                    val summaryNote = buildString {
                        when {
                            parsed.format == SubtitleFormat.UNTIMED_TEXT ->
                                append("Attached ${parsed.cues.size} untimed sentence(s). Import SRT/VTT or aligned captions for timestamp sync.")
                            wordTimedCount > 0 ->
                                append("Imported ${parsed.cues.size} cues (${parsed.format.label}) with word-level timing on $wordTimedCount cue(s).")
                            else ->
                                append("Imported ${parsed.cues.size} cues (${parsed.format.label}) with sentence-level timing.")
                        }
                        if (parsed.warnings.isNotEmpty()) {
                            append(" ")
                            append(parsed.warnings.joinToString(" "))
                        }
                    }
                    db.learningMaterialDao().update(
                        existing.copy(
                            extractedText = parsed.cues.joinToString(" ") { it.text },
                            processingStatus = "READY",
                            statusNote = summaryNote
                        )
                    )
                }
                AttachTranscriptResult.Success(
                    cueCount = parsed.cues.size,
                    wordTimedCueCount = wordTimedCount,
                    format = parsed.format,
                    warnings = parsed.warnings
                )
            }
        }
    }

    /**
     * Atomically replaces subtitles for [materialId] only after a valid on-device Whisper
     * result has been produced. Preserves existing vocabulary (never touches `vocabulary` table).
     */
    suspend fun saveLocalTranscriptionResult(
        materialId: Long,
        result: LocalTranscriptionResult
    ): AttachTranscriptResult {
        if (result.cues.isEmpty()) {
            return AttachTranscriptResult.Failure("No transcript cues were detected by Whisper.")
        }
        val pairs = result.cues.map { cue ->
            val hasWords = cue.words.isNotEmpty() && cue.provenance == TimingProvenance.ENGINE_TOKEN_DERIVED
            val timingSource = if (hasWords) TimingSource.WORD else TimingSource.SENTENCE
            val entity = SubtitleCueEntity(
                materialId = materialId,
                orderIndex = cue.orderIndex,
                startMs = cue.startMs,
                endMs = cue.endMs,
                text = cue.text,
                timingSource = timingSource.name,
                timingProvenance = cue.provenance.name
            )
            val wordEntities = if (hasWords) {
                cue.words.map { w ->
                    SubtitleWordEntity(
                        cueId = 0L,
                        orderIndex = w.orderIndex,
                        word = w.word,
                        startMs = w.startMs,
                        endMs = w.endMs
                    )
                }
            } else emptyList()
            entity to wordEntities
        }
        db.learningMaterialDao().replaceSubtitlesWithWords(materialId, pairs)

        val wordTimedCount = result.cues.count {
            it.words.isNotEmpty() && it.provenance == TimingProvenance.ENGINE_TOKEN_DERIVED
        }
        val existing = db.learningMaterialDao().getById(materialId)
        if (existing != null) {
            val modeLabel = if (wordTimedCount > 0) {
                "word-level timing from Whisper tokens"
            } else {
                "sentence-level timing only"
            }
            val langLabel = if (result.autoDetected) {
                "auto-detected ${result.detectedLanguage}"
            } else {
                result.detectedLanguage
            }
            val warnSuffix = if (result.warnings.isNotEmpty()) " ${result.warnings.joinToString(" ")}" else ""
            db.learningMaterialDao().update(
                existing.copy(
                    extractedText = result.cues.joinToString(" ") { it.text },
                    processingStatus = "READY",
                    statusNote = "Transcribed offline via ${result.modelDisplayName} ($langLabel, $modeLabel, ${result.cues.size} cues).$warnSuffix"
                )
            )
        }
        return AttachTranscriptResult.Success(
            cueCount = result.cues.size,
            wordTimedCueCount = wordTimedCount,
            format = if (wordTimedCount > 0) SubtitleFormat.VTT else SubtitleFormat.SRT,
            warnings = result.warnings
        )
    }

    /**
     * Stores a fetched YouTube caption track exactly like an imported transcript:
     * cues (and genuine caption-track word timings, when present) go into Room, so the
     * transcript, sync highlighting, and word tap all keep working offline afterwards.
     * Only replaces existing cues after a successful fetch with readable cues.
     */
    suspend fun saveFetchedYouTubeTranscript(
        materialId: Long,
        result: YouTubeCaptionFetchResult.Success
    ): AttachTranscriptResult {
        if (result.cues.isEmpty()) {
            return AttachTranscriptResult.Failure("The fetched caption track contained no readable cues.")
        }
        persistParsedCues(
            materialId = materialId,
            cues = result.cues,
            wordTimingProvenance = TimingProvenance.CAPTION_TRACK_WORDS
        )
        val wordTimedCount = result.cues.count { it.words.isNotEmpty() }
        val existing = db.learningMaterialDao().getById(materialId)
        if (existing != null) {
            val trackLabel = buildString {
                append(result.track.displayName)
                if (result.track.isAutoGenerated) append(" (auto-generated)")
            }
            val timingLabel = if (wordTimedCount > 0) {
                "word-level timing from the caption track on $wordTimedCount cue(s)"
            } else {
                "sentence-level timing"
            }
            val warnSuffix = if (result.warnings.isNotEmpty()) {
                " " + result.warnings.joinToString(" ")
            } else {
                ""
            }
            val placeholderTitle = existing.title.startsWith("YouTube Video (")
            db.learningMaterialDao().update(
                existing.copy(
                    title = if (placeholderTitle && !result.videoTitle.isNullOrBlank()) {
                        result.videoTitle
                    } else {
                        existing.title
                    },
                    extractedText = result.cues.joinToString(" ") { it.text },
                    processingStatus = "READY",
                    statusNote = "Fetched ${result.cues.size} YouTube caption cues " +
                        "($trackLabel) with $timingLabel.$warnSuffix"
                )
            )
        }
        return AttachTranscriptResult.Success(
            cueCount = result.cues.size,
            wordTimedCueCount = wordTimedCount,
            format = SubtitleFormat.VTT,
            warnings = result.warnings
        )
    }

    private suspend fun persistParsedCues(
        materialId: Long,
        cues: List<ParsedCue>,
        wordTimingProvenance: TimingProvenance = TimingProvenance.FORCED_ALIGNMENT
    ) {
        val pairs = cues.map { cue ->
            val provenance = when (cue.timingSource) {
                TimingSource.WORD -> wordTimingProvenance
                TimingSource.SENTENCE -> TimingProvenance.SENTENCE_ONLY
                TimingSource.UNTIMED -> TimingProvenance.UNTIMED
            }
            val entity = SubtitleCueEntity(
                materialId = materialId,
                orderIndex = cue.orderIndex,
                startMs = cue.startMs,
                endMs = cue.endMs,
                text = cue.text,
                timingSource = cue.timingSource.name,
                timingProvenance = provenance.name
            )
            val wordEntities = cue.words.map { w ->
                SubtitleWordEntity(
                    cueId = 0L,
                    orderIndex = w.orderIndex,
                    word = w.word,
                    startMs = w.startMs,
                    endMs = w.endMs
                )
            }
            entity to wordEntities
        }
        db.learningMaterialDao().replaceSubtitlesWithWords(materialId, pairs)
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

    /** Today's cached daily article, if it was already generated/imported. */
    suspend fun findDailyArticle(dateKey: String): LearningMaterialEntity? =
        db.learningMaterialDao().getBySourceRef(
            com.example.core.DailyArticleLogic.sourceRefFor(dateKey)
        )

    /** Stores a generated/bundled daily article as a normal reading material. */
    suspend fun saveDailyArticle(
        dateKey: String,
        article: com.example.core.DailyArticle
    ): Long = addLearningMaterial(
        title = article.title,
        contentType = "ARTICLE",
        sourceRef = com.example.core.DailyArticleLogic.sourceRefFor(dateKey),
        extractedText = article.body,
        category = "Daily article · ${article.topic}",
        statusNote = "Daily article (${article.source}). Tap any word to save it."
    )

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

    /**
     * Record one review. Stage 3: [gradedCorrect] is the deterministic grade of
     * the learner's actual answer when the exercise is checkable (typed/MC/
     * sentence creation); it — not the self-rating — decides wasCorrect/accuracy.
     * Null keeps the legacy self-assessed behaviour for uncheckable cards.
     */
    suspend fun recordReview(
        vocab: VocabEntity,
        sessionId: Long?,
        rating: ReviewRating,
        exerciseType: String,
        responseTimeMs: Long,
        nowMs: Long = System.currentTimeMillis(),
        gradedCorrect: Boolean? = null,
        skill: String = "VOCAB",
        itemRefType: String = "VOCAB",
        itemRefId: Long? = null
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
                wasCorrect = gradedCorrect ?: (rating != ReviewRating.AGAIN),
                responseTimeMs = responseTimeMs,
                intervalAfterDays = result.scheduledIntervalDays,
                stabilityAfter = next.stability,
                reviewedAt = nowMs,
                skill = skill,
                itemRefType = itemRefType,
                itemRefId = itemRefId ?: vocab.id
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

    // --- Stage 3: sentence mining ---

    fun observeSavedSentencesForVocab(vocabId: Long): Flow<List<SavedSentenceEntity>> =
        db.savedSentenceDao().observeForVocab(vocabId)

    /**
     * Save a mined sentence with its real source. Timing fields are stored
     * exactly as supplied by the source cue (null when untimed/manual) —
     * timestamps are never invented. Known vocabulary inside the sentence is
     * linked automatically so it can be reviewed in context.
     */
    suspend fun saveSentence(
        text: String,
        sourceLabel: String = "Manual",
        sourceMaterialId: Long? = null,
        sourceCueId: Long? = null,
        startMs: Long? = null,
        endMs: Long? = null,
        timingProvenance: String = "MANUAL",
        translation: String = "",
        explanation: String = ""
    ): SaveSentenceResult {
        val cleanText = text.trim()
        require(cleanText.isNotEmpty()) { "Sentence text must not be blank" }
        db.savedSentenceDao().findByText(cleanText)?.let {
            return SaveSentenceResult.AlreadySaved(it)
        }
        val id = db.savedSentenceDao().insert(
            SavedSentenceEntity(
                text = cleanText,
                translation = translation.trim(),
                explanation = explanation.trim(),
                sourceLabel = sourceLabel.ifBlank { "Manual" },
                sourceMaterialId = sourceMaterialId,
                sourceCueId = sourceCueId,
                startMs = startMs,
                endMs = endMs,
                timingProvenance = timingProvenance
            )
        )
        linkKnownVocabInSentence(id, cleanText)
        return SaveSentenceResult.Created(id)
    }

    private suspend fun linkKnownVocabInSentence(sentenceId: Long, text: String) {
        fun plain(s: String): String =
            s.lowercase().replace(Regex("[^\\p{L}\\p{N} ]"), " ").replace(Regex("\\s+"), " ").trim()
        val normalizedText = " " + plain(text) + " "
        val links = db.vocabDao().getAll()
            .filter { vocab ->
                val term = plain(vocab.term)
                term.isNotBlank() && normalizedText.contains(" $term ")
            }
            .map { SentenceVocabEntity(sentenceId = sentenceId, vocabId = it.id) }
        if (links.isNotEmpty()) db.savedSentenceDao().linkVocab(links)
    }

    suspend fun deleteSavedSentence(id: Long) {
        db.savedSentenceDao().deleteById(id)
    }

    /** Record a graded saved-sentence exercise (completion/reconstruction/create-new). */
    suspend fun recordSentenceReview(
        sentence: SavedSentenceEntity,
        vocab: VocabEntity?,
        sessionId: Long?,
        rating: ReviewRating,
        exerciseType: String,
        gradedCorrect: Boolean,
        responseTimeMs: Long,
        nowMs: Long = System.currentTimeMillis()
    ) {
        db.savedSentenceDao().recordSentenceReview(
            id = sentence.id,
            nowMs = nowMs,
            correctDelta = if (gradedCorrect) 1 else 0
        )
        // The event log is vocab-keyed; when a linked word exists the result also
        // feeds that word's FSRS schedule. Sentence-only practice still counts on
        // the sentence itself (reviewCount/correctCount above).
        if (vocab != null) {
            recordReview(
                vocab = vocab,
                sessionId = sessionId,
                rating = rating,
                exerciseType = exerciseType,
                responseTimeMs = responseTimeMs,
                nowMs = nowMs,
                gradedCorrect = gradedCorrect,
                skill = "VOCAB",
                itemRefType = "SENTENCE",
                itemRefId = sentence.id
            )
        }
    }

    suspend fun getRecentReviewEvents(limit: Int = 300): List<ReviewEventEntity> =
        db.reviewDao().getRecentEvents(limit)

    // --- Stage 3 / Companion A: structured learning memory ---

    /**
     * Create the companion profile + seed memories from real settings, once.
     * Existing profile/memories are never overwritten.
     */
    suspend fun ensureCompanionSeeded(
        englishLevel: String,
        articleTopics: String,
        dailyReviewGoal: Int
    ) {
        if (db.companionDao().getProfile() == null) {
            db.companionDao().upsertProfile(
                CompanionMemoryLogic.seedProfile(englishLevel, articleTopics)
            )
        }
        if (db.companionDao().getMemories().isEmpty()) {
            CompanionMemoryLogic.seedMemoriesFromSettings(
                englishLevel, articleTopics, dailyReviewGoal
            ).forEach { db.companionDao().insertMemory(it) }
        }
    }

    suspend fun updateCompanionProfile(profile: CompanionProfileEntity) {
        db.companionDao().upsertProfile(
            profile.copy(id = 1, updatedAt = System.currentTimeMillis())
        )
    }

    suspend fun addCompanionMemory(kind: String, content: String): Long {
        require(content.isNotBlank()) { "Memory content must not be blank" }
        return db.companionDao().insertMemory(CompanionMemoryLogic.userMemory(kind, content))
    }

    suspend fun correctCompanionMemory(memory: CompanionMemoryEntity, newContent: String) {
        require(newContent.isNotBlank()) { "Memory content must not be blank" }
        db.companionDao().updateMemory(CompanionMemoryLogic.corrected(memory, newContent))
    }

    suspend fun deleteCompanionMemory(id: Long) {
        db.companionDao().deleteMemory(id)
    }

    suspend fun deleteAllCompanionMemories() {
        db.companionDao().deleteAllMemories()
    }
}
