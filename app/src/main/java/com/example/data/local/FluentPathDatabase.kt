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
        UserPreferenceEntity::class
    ],
    version = 2,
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

        fun getInstance(context: Context): FluentPathDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    FluentPathDatabase::class.java,
                    "fluentpath.db"
                )
                    .addMigrations(MIGRATION_1_2)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
