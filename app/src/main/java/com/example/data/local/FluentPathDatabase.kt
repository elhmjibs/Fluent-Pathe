package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        CollectionEntity::class,
        LearningMaterialEntity::class,
        SubtitleCueEntity::class,
        SubtitleWordEntity::class,
        ReadingProgressEntity::class,
        VocabEntity::class,
        VocabExampleEntity::class,
        VocabSynonymEntity::class,
        ReviewSessionEntity::class,
        ReviewEventEntity::class,
        NotificationScheduleEntity::class,
        AiCacheEntity::class,
        UserPreferenceEntity::class,
        TranscriptionJobEntity::class,
        VocabCollocationEntity::class,
        SavedSentenceEntity::class,
        SentenceVocabEntity::class,
        CompanionProfileEntity::class,
        CompanionMemoryEntity::class
    ],
    version = 4,
    exportSchema = true
)
abstract class FluentPathDatabase : RoomDatabase() {
    abstract fun collectionDao(): CollectionDao
    abstract fun learningMaterialDao(): LearningMaterialDao
    abstract fun vocabDao(): VocabDao
    abstract fun reviewDao(): ReviewDao
    abstract fun notificationScheduleDao(): NotificationScheduleDao
    abstract fun aiCacheDao(): AiCacheDao
    abstract fun userPreferenceDao(): UserPreferenceDao
    abstract fun transcriptionJobDao(): TranscriptionJobDao
    abstract fun savedSentenceDao(): SavedSentenceDao
    abstract fun companionDao(): CompanionDao

    companion object {
        @Volatile
        private var INSTANCE: FluentPathDatabase? = null

        /**
         * Non-destructive v1 -> v2 migration: adds timingSource to subtitles and creates
         * subtitle_words table without modifying or deleting any vocabulary, materials, or review history.
         */
        val MIGRATION_1_2: Migration = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE subtitles ADD COLUMN timingSource TEXT NOT NULL DEFAULT 'SENTENCE'")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS subtitle_words (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        cueId INTEGER NOT NULL,
                        orderIndex INTEGER NOT NULL,
                        word TEXT NOT NULL,
                        startMs INTEGER NOT NULL,
                        endMs INTEGER NOT NULL,
                        FOREIGN KEY(cueId) REFERENCES subtitles(id) ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_subtitle_words_cueId ON subtitle_words(cueId)")
            }
        }

        /**
         * Non-destructive v2 -> v3 migration: adds timingProvenance to subtitles (preserving existing
         * timingSource semantics) and creates transcription_jobs table for on-device Whisper jobs.
         */
        val MIGRATION_2_3: Migration = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE subtitles ADD COLUMN timingProvenance TEXT NOT NULL DEFAULT 'SENTENCE_ONLY'")
                db.execSQL("UPDATE subtitles SET timingProvenance = 'UNTIMED' WHERE timingSource = 'UNTIMED'")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS transcription_jobs (
                        workId TEXT NOT NULL PRIMARY KEY,
                        materialId INTEGER NOT NULL,
                        modelId TEXT NOT NULL,
                        stage TEXT NOT NULL,
                        progressPercent INTEGER NOT NULL,
                        message TEXT NOT NULL,
                        detectedLanguage TEXT,
                        timingProvenance TEXT,
                        errorCode TEXT,
                        errorMessage TEXT,
                        cueCount INTEGER NOT NULL,
                        wordTimedCueCount INTEGER NOT NULL,
                        elapsedMs INTEGER NOT NULL,
                        startedAt INTEGER NOT NULL,
                        updatedAt INTEGER NOT NULL,
                        FOREIGN KEY(materialId) REFERENCES learning_materials(id) ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_transcription_jobs_materialId ON transcription_jobs(materialId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_transcription_jobs_stage ON transcription_jobs(stage)")
            }
        }

        /**
         * Non-destructive v3 -> v4 migration (Stage 3): adds vocab_collocations,
         * saved_sentences + sentence_vocab (sentence mining), companion_profile +
         * companion_memory (Companion A), and skill/itemRef columns on review_events.
         * No existing table is dropped or rewritten; all vocabulary, materials,
         * subtitles, and review history are preserved.
         */
        val MIGRATION_3_4: Migration = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE review_events ADD COLUMN skill TEXT NOT NULL DEFAULT 'VOCAB'")
                db.execSQL("ALTER TABLE review_events ADD COLUMN itemRefType TEXT NOT NULL DEFAULT 'VOCAB'")
                db.execSQL("ALTER TABLE review_events ADD COLUMN itemRefId INTEGER")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS vocab_collocations (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        vocabId INTEGER NOT NULL,
                        collocation TEXT NOT NULL,
                        orderIndex INTEGER NOT NULL,
                        FOREIGN KEY(vocabId) REFERENCES vocabulary(id) ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_vocab_collocations_vocabId ON vocab_collocations(vocabId)")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS saved_sentences (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        text TEXT NOT NULL,
                        translation TEXT NOT NULL,
                        explanation TEXT NOT NULL,
                        sourceLabel TEXT NOT NULL,
                        sourceMaterialId INTEGER,
                        sourceCueId INTEGER,
                        startMs INTEGER,
                        endMs INTEGER,
                        timingProvenance TEXT NOT NULL,
                        createdAt INTEGER NOT NULL,
                        lastReviewedAt INTEGER,
                        reviewCount INTEGER NOT NULL,
                        correctCount INTEGER NOT NULL,
                        FOREIGN KEY(sourceMaterialId) REFERENCES learning_materials(id) ON DELETE SET NULL,
                        FOREIGN KEY(sourceCueId) REFERENCES subtitles(id) ON DELETE SET NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_saved_sentences_sourceMaterialId ON saved_sentences(sourceMaterialId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_saved_sentences_sourceCueId ON saved_sentences(sourceCueId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_saved_sentences_createdAt ON saved_sentences(createdAt)")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS sentence_vocab (
                        sentenceId INTEGER NOT NULL,
                        vocabId INTEGER NOT NULL,
                        PRIMARY KEY(sentenceId, vocabId),
                        FOREIGN KEY(sentenceId) REFERENCES saved_sentences(id) ON DELETE CASCADE,
                        FOREIGN KEY(vocabId) REFERENCES vocabulary(id) ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_sentence_vocab_vocabId ON sentence_vocab(vocabId)")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS companion_profile (
                        id INTEGER NOT NULL PRIMARY KEY,
                        englishLevel TEXT NOT NULL,
                        goals TEXT NOT NULL,
                        interests TEXT NOT NULL,
                        preferredMode TEXT NOT NULL,
                        reminderPrefsJson TEXT NOT NULL,
                        updatedAt INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS companion_memory (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        kind TEXT NOT NULL,
                        content TEXT NOT NULL,
                        sourceRef TEXT NOT NULL,
                        confidence REAL NOT NULL,
                        userConfirmed INTEGER NOT NULL,
                        createdAt INTEGER NOT NULL,
                        updatedAt INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_companion_memory_kind ON companion_memory(kind)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_companion_memory_updatedAt ON companion_memory(updatedAt)")
            }
        }

        fun getInstance(context: Context): FluentPathDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    FluentPathDatabase::class.java,
                    "fluentpath.db"
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
