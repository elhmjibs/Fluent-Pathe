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
    version = 1,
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

        // Explicit migration registry ready for future schema upgrades without destroying user data
        val MIGRATION_1_2: Migration = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // Reserved for future non-destructive schema changes
            }
        }

        fun getInstance(context: Context): FluentPathDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    FluentPathDatabase::class.java,
                    "fluentpath.db"
                )
                    .addMigrations()
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
