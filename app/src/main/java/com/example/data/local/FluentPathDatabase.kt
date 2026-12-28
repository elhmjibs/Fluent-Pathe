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
        TranscriptionJobEntity::class
    ],
    version = 3,
    exportSchema = false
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

        fun getInstance(context: Context): FluentPathDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    FluentPathDatabase::class.java,
                    "fluentpath.db"
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
