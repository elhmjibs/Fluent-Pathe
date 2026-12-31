package com.example.data.local

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Embedded
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Relation
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

data class VocabWithDetails(
    @Embedded val vocab: VocabEntity,
    @Relation(parentColumn = "id", entityColumn = "vocabId")
    val examples: List<VocabExampleEntity> = emptyList(),
    @Relation(parentColumn = "id", entityColumn = "vocabId")
    val synonyms: List<VocabSynonymEntity> = emptyList(),
    @Relation(parentColumn = "id", entityColumn = "vocabId")
    val collocations: List<VocabCollocationEntity> = emptyList()
)

data class SavedSentenceWithVocab(
    @Embedded val sentence: SavedSentenceEntity,
    @Relation(
        parentColumn = "id",
        entityColumn = "id",
        associateBy = androidx.room.Junction(
            value = SentenceVocabEntity::class,
            parentColumn = "sentenceId",
            entityColumn = "vocabId"
        )
    )
    val vocab: List<VocabEntity> = emptyList()
)

data class SubtitleCueWithWords(
    @Embedded val cue: SubtitleCueEntity,
    @Relation(parentColumn = "id", entityColumn = "cueId")
    val words: List<SubtitleWordEntity> = emptyList()
) {
    val sortedWords: List<SubtitleWordEntity>
        get() = words.sortedBy { it.orderIndex }
}

@Dao
interface CollectionDao {
    @Query("SELECT * FROM collections ORDER BY name ASC")
    fun observeAll(): Flow<List<CollectionEntity>>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(collection: CollectionEntity): Long

    @Query("SELECT * FROM collections WHERE LOWER(name) = LOWER(:name) LIMIT 1")
    suspend fun findByName(name: String): CollectionEntity?

    @Delete
    suspend fun delete(collection: CollectionEntity)
}

@Dao
interface LearningMaterialDao {
    @Query("SELECT * FROM learning_materials ORDER BY importDate DESC")
    fun observeAll(): Flow<List<LearningMaterialEntity>>

    @Query("SELECT * FROM learning_materials WHERE id = :id LIMIT 1")
    fun observeById(id: Long): Flow<LearningMaterialEntity?>

    @Query("SELECT * FROM learning_materials WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): LearningMaterialEntity?

    @Query("SELECT * FROM learning_materials WHERE sourceRef = :sourceRef LIMIT 1")
    suspend fun getBySourceRef(sourceRef: String): LearningMaterialEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(material: LearningMaterialEntity): Long

    @Update
    suspend fun update(material: LearningMaterialEntity)

    @Delete
    suspend fun delete(material: LearningMaterialEntity)

    @Query("UPDATE learning_materials SET progressPercent = :progress, isCompleted = :completed, lastStudiedAt = :timestamp WHERE id = :id")
    suspend fun updateProgress(id: Long, progress: Int, completed: Boolean, timestamp: Long)

    @Transaction
    @Query("SELECT * FROM subtitles WHERE materialId = :materialId ORDER BY orderIndex ASC")
    fun observeSubtitlesWithWords(materialId: Long): Flow<List<SubtitleCueWithWords>>

    @Query("SELECT * FROM subtitles WHERE materialId = :materialId ORDER BY orderIndex ASC")
    fun observeSubtitles(materialId: Long): Flow<List<SubtitleCueEntity>>

    @Query("SELECT * FROM subtitles WHERE materialId = :materialId ORDER BY orderIndex ASC")
    suspend fun getSubtitles(materialId: Long): List<SubtitleCueEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSubtitles(cues: List<SubtitleCueEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSubtitle(cue: SubtitleCueEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSubtitleWords(words: List<SubtitleWordEntity>)

    @Query("DELETE FROM subtitles WHERE materialId = :materialId")
    suspend fun deleteSubtitles(materialId: Long)

    @Transaction
    suspend fun replaceSubtitlesWithWords(
        materialId: Long,
        items: List<Pair<SubtitleCueEntity, List<SubtitleWordEntity>>>
    ) {
        deleteSubtitles(materialId)
        for ((cue, words) in items) {
            val cueId = insertSubtitle(cue.copy(materialId = materialId))
            if (words.isNotEmpty()) {
                insertSubtitleWords(words.map { it.copy(cueId = cueId) })
            }
        }
    }

    @Query("SELECT * FROM reading_progress WHERE materialId = :materialId LIMIT 1")
    suspend fun getReadingProgress(materialId: Long): ReadingProgressEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertReadingProgress(progress: ReadingProgressEntity)
}

@Dao
interface VocabDao {
    @Transaction
    @Query("SELECT * FROM vocabulary ORDER BY dateAdded DESC")
    fun observeAllWithDetails(): Flow<List<VocabWithDetails>>

    @Transaction
    @Query("SELECT * FROM vocabulary WHERE id = :id LIMIT 1")
    fun observeByIdWithDetails(id: Long): Flow<VocabWithDetails?>

    @Transaction
    @Query("SELECT * FROM vocabulary WHERE id = :id LIMIT 1")
    suspend fun getByIdWithDetails(id: Long): VocabWithDetails?

    @Query("SELECT * FROM vocabulary WHERE normalizedTerm = :normalizedTerm LIMIT 1")
    suspend fun findByNormalizedTerm(normalizedTerm: String): VocabEntity?

    @Query("SELECT * FROM vocabulary ORDER BY dateAdded DESC")
    suspend fun getAll(): List<VocabEntity>

    @Query("SELECT * FROM vocabulary WHERE nextReviewAt <= :nowMs ORDER BY nextReviewAt ASC")
    suspend fun getDueWords(nowMs: Long): List<VocabEntity>

    @Query("SELECT * FROM vocabulary WHERE nextReviewAt <= :nowMs ORDER BY nextReviewAt ASC")
    fun observeDueWords(nowMs: Long): Flow<List<VocabEntity>>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(vocab: VocabEntity): Long

    @Update
    suspend fun update(vocab: VocabEntity)

    @Query("DELETE FROM vocabulary WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("UPDATE vocabulary SET encounterCount = encounterCount + 1 WHERE id = :id")
    suspend fun incrementEncounter(id: Long)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertExamples(examples: List<VocabExampleEntity>)

    @Query("DELETE FROM vocab_examples WHERE vocabId = :vocabId")
    suspend fun deleteExamples(vocabId: Long)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSynonyms(synonyms: List<VocabSynonymEntity>)

    @Query("DELETE FROM vocab_synonyms WHERE vocabId = :vocabId")
    suspend fun deleteSynonyms(vocabId: Long)

    @Query("SELECT * FROM vocab_examples")
    fun observeAllExamples(): Flow<List<VocabExampleEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertCollocations(collocations: List<VocabCollocationEntity>)

    @Query("DELETE FROM vocab_collocations WHERE vocabId = :vocabId")
    suspend fun deleteCollocations(vocabId: Long)

    @Query("SELECT * FROM vocab_collocations WHERE vocabId = :vocabId ORDER BY orderIndex ASC")
    suspend fun getCollocations(vocabId: Long): List<VocabCollocationEntity>
}

@Dao
interface SavedSentenceDao {
    @Transaction
    @Query("SELECT * FROM saved_sentences ORDER BY createdAt DESC")
    fun observeAllWithVocab(): Flow<List<SavedSentenceWithVocab>>

    @Query("SELECT * FROM saved_sentences ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<SavedSentenceEntity>>

    @Query("SELECT * FROM saved_sentences WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): SavedSentenceEntity?

    @Query("SELECT * FROM saved_sentences WHERE LOWER(TRIM(text)) = LOWER(TRIM(:text)) LIMIT 1")
    suspend fun findByText(text: String): SavedSentenceEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(sentence: SavedSentenceEntity): Long

    @Update
    suspend fun update(sentence: SavedSentenceEntity)

    @Query("DELETE FROM saved_sentences WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun linkVocab(links: List<SentenceVocabEntity>)

    @Query("SELECT vocabId FROM sentence_vocab WHERE sentenceId = :sentenceId")
    suspend fun getLinkedVocabIds(sentenceId: Long): List<Long>

    @Transaction
    @Query(
        "SELECT s.* FROM saved_sentences s INNER JOIN sentence_vocab sv ON sv.sentenceId = s.id " +
            "WHERE sv.vocabId = :vocabId ORDER BY s.createdAt DESC"
    )
    fun observeForVocab(vocabId: Long): Flow<List<SavedSentenceEntity>>

    @Query(
        "UPDATE saved_sentences SET lastReviewedAt = :nowMs, reviewCount = reviewCount + 1, " +
            "correctCount = correctCount + :correctDelta WHERE id = :id"
    )
    suspend fun recordSentenceReview(id: Long, nowMs: Long, correctDelta: Int)
}

@Dao
interface CompanionDao {
    @Query("SELECT * FROM companion_profile WHERE id = 1 LIMIT 1")
    fun observeProfile(): Flow<CompanionProfileEntity?>

    @Query("SELECT * FROM companion_profile WHERE id = 1 LIMIT 1")
    suspend fun getProfile(): CompanionProfileEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertProfile(profile: CompanionProfileEntity)

    @Query("SELECT * FROM companion_memory ORDER BY updatedAt DESC")
    fun observeMemories(): Flow<List<CompanionMemoryEntity>>

    @Query("SELECT * FROM companion_memory ORDER BY updatedAt DESC")
    suspend fun getMemories(): List<CompanionMemoryEntity>

    @Insert
    suspend fun insertMemory(memory: CompanionMemoryEntity): Long

    @Update
    suspend fun updateMemory(memory: CompanionMemoryEntity)

    @Query("DELETE FROM companion_memory WHERE id = :id")
    suspend fun deleteMemory(id: Long)

    @Query("DELETE FROM companion_memory")
    suspend fun deleteAllMemories()
}

@Dao
interface ReviewDao {
    @Insert
    suspend fun insertSession(session: ReviewSessionEntity): Long

    @Update
    suspend fun updateSession(session: ReviewSessionEntity)

    @Query("SELECT * FROM review_sessions ORDER BY startedAt DESC")
    fun observeSessions(): Flow<List<ReviewSessionEntity>>

    @Insert
    suspend fun insertEvent(event: ReviewEventEntity): Long

    @Query("SELECT * FROM review_events ORDER BY reviewedAt DESC")
    fun observeAllEvents(): Flow<List<ReviewEventEntity>>

    @Query("SELECT * FROM review_events WHERE vocabId = :vocabId ORDER BY reviewedAt DESC")
    fun observeEventsForVocab(vocabId: Long): Flow<List<ReviewEventEntity>>

    @Query("SELECT COUNT(*) FROM review_events WHERE reviewedAt >= :startOfDayMs")
    fun observeTodayCount(startOfDayMs: Long): Flow<Int>

    /** Recent graded results per exercise type, for adaptive exercise selection. */
    @Query("SELECT * FROM review_events ORDER BY reviewedAt DESC LIMIT :limit")
    suspend fun getRecentEvents(limit: Int): List<ReviewEventEntity>
}

@Dao
interface NotificationScheduleDao {
    @Query("SELECT * FROM notification_schedules ORDER BY hour ASC, minute ASC")
    fun observeAll(): Flow<List<NotificationScheduleEntity>>

    @Query("SELECT * FROM notification_schedules WHERE isEnabled = 1 ORDER BY hour ASC, minute ASC")
    suspend fun getEnabled(): List<NotificationScheduleEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(schedule: NotificationScheduleEntity): Long

    @Update
    suspend fun update(schedule: NotificationScheduleEntity)

    @Delete
    suspend fun delete(schedule: NotificationScheduleEntity)
}

@Dao
interface AiCacheDao {
    @Query("SELECT * FROM ai_cache WHERE cacheKey = :key LIMIT 1")
    suspend fun get(key: String): AiCacheEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun put(entry: AiCacheEntity)
}

@Dao
interface UserPreferenceDao {
    @Query("SELECT * FROM user_preferences WHERE pref_key = :key LIMIT 1")
    suspend fun get(key: String): UserPreferenceEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun put(pref: UserPreferenceEntity)
}

@Dao
interface TranscriptionJobDao {
    @Query("SELECT * FROM transcription_jobs ORDER BY updatedAt DESC")
    fun observeAll(): Flow<List<TranscriptionJobEntity>>

    @Query("SELECT * FROM transcription_jobs WHERE materialId = :materialId ORDER BY updatedAt DESC LIMIT 1")
    fun observeLatestForMaterial(materialId: Long): Flow<TranscriptionJobEntity?>

    @Query("SELECT * FROM transcription_jobs WHERE materialId = :materialId ORDER BY updatedAt DESC LIMIT 1")
    suspend fun getLatestForMaterial(materialId: Long): TranscriptionJobEntity?

    @Query("SELECT * FROM transcription_jobs WHERE workId = :workId LIMIT 1")
    suspend fun getByWorkId(workId: String): TranscriptionJobEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(job: TranscriptionJobEntity)

    @Query("DELETE FROM transcription_jobs WHERE materialId = :materialId AND workId != :keepWorkId")
    suspend fun deleteOlderForMaterial(materialId: Long, keepWorkId: String)

    @Query("DELETE FROM transcription_jobs WHERE workId = :workId")
    suspend fun deleteByWorkId(workId: String)
}
