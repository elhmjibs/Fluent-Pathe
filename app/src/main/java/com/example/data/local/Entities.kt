package com.example.data.local

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "collections",
    indices = [Index(value = ["name"], unique = true)]
)
data class CollectionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val category: String = "General",
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "learning_materials",
    foreignKeys = [
        ForeignKey(
            entity = CollectionEntity::class,
            parentColumns = ["id"],
            childColumns = ["collectionId"],
            onDelete = ForeignKey.SET_NULL
        )
    ],
    indices = [Index("collectionId"), Index("contentType")]
)
data class LearningMaterialEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    /** YOUTUBE, TEXT, ARTICLE, STORY, PDF, TXT, SRT, VTT, AUDIO */
    val contentType: String,
    val sourceRef: String = "",
    val youtubeVideoId: String? = null,
    val extractedText: String = "",
    val processingStatus: String = "READY", // READY, NEEDS_CAPTIONS, PROCESSING, ERROR
    val statusNote: String = "",
    val progressPercent: Int = 0,
    val isCompleted: Boolean = false,
    val collectionId: Long? = null,
    val category: String = "General",
    val importDate: Long = System.currentTimeMillis(),
    val lastStudiedAt: Long? = null
)

@Entity(
    tableName = "subtitles",
    foreignKeys = [
        ForeignKey(
            entity = LearningMaterialEntity::class,
            parentColumns = ["id"],
            childColumns = ["materialId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("materialId")]
)
data class SubtitleCueEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val materialId: Long,
    val orderIndex: Int,
    val startMs: Long,
    val endMs: Long,
    val text: String,
    /** WORD, SENTENCE, or UNTIMED — never fabricate WORD timings when only cue timings exist. */
    val timingSource: String = "SENTENCE",
    /** ENGINE_TOKEN_DERIVED, FORCED_ALIGNMENT, SENTENCE_ONLY, or UNTIMED. */
    val timingProvenance: String = "SENTENCE_ONLY"
)

@Entity(
    tableName = "subtitle_words",
    foreignKeys = [
        ForeignKey(
            entity = SubtitleCueEntity::class,
            parentColumns = ["id"],
            childColumns = ["cueId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("cueId")]
)
data class SubtitleWordEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val cueId: Long,
    val orderIndex: Int,
    val word: String,
    val startMs: Long,
    val endMs: Long
)

@Entity(
    tableName = "reading_progress",
    foreignKeys = [
        ForeignKey(
            entity = LearningMaterialEntity::class,
            parentColumns = ["id"],
            childColumns = ["materialId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["materialId"], unique = true)]
)
data class ReadingProgressEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val materialId: Long,
    val lastSentenceIndex: Int = 0,
    val lastPositionMs: Long = 0L,
    val scrollOffset: Int = 0,
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "vocabulary",
    foreignKeys = [
        ForeignKey(
            entity = CollectionEntity::class,
            parentColumns = ["id"],
            childColumns = ["collectionId"],
            onDelete = ForeignKey.SET_NULL
        ),
        // Deleting a learning material MUST NOT delete vocabulary saved from it!
        ForeignKey(
            entity = LearningMaterialEntity::class,
            parentColumns = ["id"],
            childColumns = ["sourceMaterialId"],
            onDelete = ForeignKey.SET_NULL
        )
    ],
    indices = [
        Index(value = ["normalizedTerm"], unique = true),
        Index("collectionId"),
        Index("sourceMaterialId"),
        Index("nextReviewAt"),
        Index("learningStatus")
    ]
)
data class VocabEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val term: String,
    val normalizedTerm: String,
    val arabicTranslation: String = "",
    val englishDefinition: String = "",
    val partOfSpeech: String = "word",
    val ipaPronunciation: String = "",
    val audioUri: String? = null,
    val difficultyLevel: String = "Intermediate", // Beginner, Intermediate, Upper-Intermediate, Advanced
    val entryType: String = "Single Word", // Single Word, Phrasal Verb, Idiom, Expression, Multiword
    val sourceLabel: String = "Manual Entry",
    val sourceMaterialId: Long? = null,
    val collectionId: Long? = null,
    val contextSentence: String = "",
    val encounterCount: Int = 1,
    val dateAdded: Long = System.currentTimeMillis(),
    // FSRS review state
    val stability: Double = 0.0,
    val difficulty: Double = 5.0,
    val reps: Int = 0,
    val lapses: Int = 0,
    val successfulRecalls: Int = 0,
    val failedRecalls: Int = 0,
    val consecutiveSuccesses: Int = 0,
    val intervalDays: Double = 0.0,
    val lastReviewAt: Long? = null,
    val nextReviewAt: Long = System.currentTimeMillis(),
    val learningStatus: String = "NEW", // NEW, LEARNING, REVIEW, MASTERED
    val masteryScore: Int = 0,
    val notes: String = ""
)

@Entity(
    tableName = "vocab_examples",
    foreignKeys = [
        ForeignKey(
            entity = VocabEntity::class,
            parentColumns = ["id"],
            childColumns = ["vocabId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("vocabId")]
)
data class VocabExampleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val vocabId: Long,
    val sentence: String,
    val orderIndex: Int = 0
)

@Entity(
    tableName = "vocab_synonyms",
    foreignKeys = [
        ForeignKey(
            entity = VocabEntity::class,
            parentColumns = ["id"],
            childColumns = ["vocabId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("vocabId")]
)
data class VocabSynonymEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val vocabId: Long,
    val synonym: String,
    val orderIndex: Int = 0
)

@Entity(tableName = "review_sessions")
data class ReviewSessionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val startedAt: Long = System.currentTimeMillis(),
    val endedAt: Long? = null,
    val totalReviewed: Int = 0,
    val correctCount: Int = 0,
    val averageResponseMs: Long = 0L
)

@Entity(
    tableName = "review_events",
    foreignKeys = [
        ForeignKey(
            entity = VocabEntity::class,
            parentColumns = ["id"],
            childColumns = ["vocabId"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = ReviewSessionEntity::class,
            parentColumns = ["id"],
            childColumns = ["sessionId"],
            onDelete = ForeignKey.SET_NULL
        )
    ],
    indices = [Index("vocabId"), Index("sessionId"), Index("reviewedAt")]
)
data class ReviewEventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val vocabId: Long,
    val sessionId: Long? = null,
    val rating: Int, // 1=Again, 2=Hard, 3=Good, 4=Easy
    val exerciseType: String,
    val wasCorrect: Boolean,
    val responseTimeMs: Long = 0L,
    val intervalAfterDays: Double = 0.0,
    val stabilityAfter: Double = 0.0,
    val reviewedAt: Long = System.currentTimeMillis(),
    /** Stage 3: skill this event trained — VOCAB, READING, LISTENING, SPEAKING, WRITING, GRAMMAR. */
    @ColumnInfo(defaultValue = "'VOCAB'") val skill: String = "VOCAB",
    /** Stage 3: what kind of item was practised — VOCAB, SENTENCE, or GRAMMAR_PATTERN. */
    @ColumnInfo(defaultValue = "'VOCAB'") val itemRefType: String = "VOCAB",
    /** Stage 3: id of the practised item (vocab id, saved-sentence id, …); null for legacy rows. */
    val itemRefId: Long? = null
)

/** Stage 3: common word combinations, e.g. "make progress", "heavy rain". */
@Entity(
    tableName = "vocab_collocations",
    foreignKeys = [
        ForeignKey(
            entity = VocabEntity::class,
            parentColumns = ["id"],
            childColumns = ["vocabId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("vocabId")]
)
data class VocabCollocationEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val vocabId: Long,
    val collocation: String,
    val orderIndex: Int = 0
)

/**
 * Stage 3 sentence mining: a useful sentence saved from a video, reading, review,
 * or typed manually. Source and timing provenance are kept exactly as they were —
 * word timestamps are never invented; startMs/endMs are only set when the source
 * cue really had them.
 */
@Entity(
    tableName = "saved_sentences",
    foreignKeys = [
        ForeignKey(
            entity = LearningMaterialEntity::class,
            parentColumns = ["id"],
            childColumns = ["sourceMaterialId"],
            // Deleting a material must not delete sentences mined from it.
            onDelete = ForeignKey.SET_NULL
        ),
        ForeignKey(
            entity = SubtitleCueEntity::class,
            parentColumns = ["id"],
            childColumns = ["sourceCueId"],
            onDelete = ForeignKey.SET_NULL
        )
    ],
    indices = [Index("sourceMaterialId"), Index("sourceCueId"), Index("createdAt")]
)
data class SavedSentenceEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val text: String,
    val translation: String = "",
    val explanation: String = "",
    val sourceLabel: String = "Manual",
    val sourceMaterialId: Long? = null,
    val sourceCueId: Long? = null,
    val startMs: Long? = null,
    val endMs: Long? = null,
    /** ENGINE_TOKEN_DERIVED, CAPTION_TRACK_WORDS, FORCED_ALIGNMENT, SENTENCE_ONLY, UNTIMED, or MANUAL. */
    val timingProvenance: String = "MANUAL",
    val createdAt: Long = System.currentTimeMillis(),
    val lastReviewedAt: Long? = null,
    val reviewCount: Int = 0,
    val correctCount: Int = 0
)

/** Links a saved sentence to the vocabulary items it contains/teaches. */
@Entity(
    tableName = "sentence_vocab",
    primaryKeys = ["sentenceId", "vocabId"],
    foreignKeys = [
        ForeignKey(
            entity = SavedSentenceEntity::class,
            parentColumns = ["id"],
            childColumns = ["sentenceId"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = VocabEntity::class,
            parentColumns = ["id"],
            childColumns = ["vocabId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("vocabId")]
)
data class SentenceVocabEntity(
    val sentenceId: Long,
    val vocabId: Long
)

/**
 * Companion A: the learner profile the companion keeps (single row, id = 1).
 * Seeded only from real settings/records or explicit user statements.
 */
@Entity(tableName = "companion_profile")
data class CompanionProfileEntity(
    @PrimaryKey val id: Long = 1,
    val englishLevel: String = "Intermediate",
    val goals: String = "",
    val interests: String = "",
    val preferredMode: String = "FRIENDLY",
    val reminderPrefsJson: String = "",
    val updatedAt: Long = System.currentTimeMillis()
)

/**
 * Companion A: one structured learning memory. Every row traces to a stored record
 * ([sourceRef], e.g. "vocab:12", "settings", "user") or an explicit user statement.
 * The learner can inspect, correct, and delete these; [userConfirmed] distinguishes
 * confirmed facts from app-derived observations. Never fabricated history.
 */
@Entity(
    tableName = "companion_memory",
    indices = [Index("kind"), Index("updatedAt")]
)
data class CompanionMemoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** GOAL, INTEREST, PREFERENCE, STRENGTH, WEAKNESS, NOTE */
    val kind: String,
    val content: String,
    val sourceRef: String = "user",
    val confidence: Double = 1.0,
    val userConfirmed: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "notification_schedules")
data class NotificationScheduleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val label: String,
    val hour: Int,
    val minute: Int,
    val isEnabled: Boolean = true,
    val daysMask: Int = 0b1111111, // Mon..Sun
    val lastFiredDate: String? = null,
    val lastWordId: Long? = null
)

@Entity(
    tableName = "ai_cache",
    indices = [Index(value = ["cacheKey"], unique = true)]
)
data class AiCacheEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val cacheKey: String,
    val responseJson: String,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "user_preferences")
data class UserPreferenceEntity(
    @PrimaryKey @ColumnInfo(name = "pref_key") val key: String,
    val value: String
)

@Entity(
    tableName = "transcription_jobs",
    foreignKeys = [
        ForeignKey(
            entity = LearningMaterialEntity::class,
            parentColumns = ["id"],
            childColumns = ["materialId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("materialId"), Index("stage")]
)
data class TranscriptionJobEntity(
    @PrimaryKey val workId: String,
    val materialId: Long,
    val modelId: String,
    val stage: String,
    val progressPercent: Int = 0,
    val message: String = "",
    val detectedLanguage: String? = null,
    val timingProvenance: String? = null,
    val errorCode: String? = null,
    val errorMessage: String? = null,
    val cueCount: Int = 0,
    val wordTimedCueCount: Int = 0,
    val elapsedMs: Long = 0L,
    val startedAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)
