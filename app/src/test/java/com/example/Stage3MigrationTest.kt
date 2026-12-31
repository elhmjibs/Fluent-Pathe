package com.example

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.example.core.ReviewRating
import com.example.data.local.FluentPathDatabase
import com.example.data.repository.FluentPathRepository
import com.example.data.repository.SaveSentenceResult
import com.example.data.repository.SaveVocabResult
import com.example.data.repository.VocabDraft
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Stage 3: v3 -> v4 migration preserves existing data, and the new learning
 * records (graded events, saved sentences, companion memory, collocations)
 * work end to end through the repository.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Stage3MigrationTest {

    private lateinit var db: FluentPathDatabase
    private lateinit var repository: FluentPathRepository

    @Before
    fun setup() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, FluentPathDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = FluentPathRepository(db)
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun roomMigration3To4_preservesReviewHistoryAndCreatesStage3Tables() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "migration_3_4_test.db"
        context.deleteDatabase(dbName)

        val helperFactory = FrameworkSQLiteOpenHelperFactory()
        val openHelper = helperFactory.create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(object : SupportSQLiteOpenHelper.Callback(3) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        // Parent tables the Stage 3 FKs reference (minimal v3 shape).
                        db.execSQL("CREATE TABLE learning_materials (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL)")
                        db.execSQL("CREATE TABLE subtitles (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL)")
                        db.execSQL("CREATE TABLE vocabulary (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL)")
                        // v3 review_events shape (before skill/itemRef columns)
                        db.execSQL(
                            "CREATE TABLE review_events (" +
                                "id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                                "vocabId INTEGER NOT NULL, sessionId INTEGER, rating INTEGER NOT NULL, " +
                                "exerciseType TEXT NOT NULL, wasCorrect INTEGER NOT NULL, " +
                                "responseTimeMs INTEGER NOT NULL, intervalAfterDays REAL NOT NULL, " +
                                "stabilityAfter REAL NOT NULL, reviewedAt INTEGER NOT NULL)"
                        )
                        db.execSQL(
                            "INSERT INTO review_events (id, vocabId, sessionId, rating, exerciseType, " +
                                "wasCorrect, responseTimeMs, intervalAfterDays, stabilityAfter, reviewedAt) " +
                                "VALUES (1, 50, NULL, 3, 'EN_TO_MEANING', 1, 1200, 3.0, 3.12, 1000)"
                        )
                    }
                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {}
                })
                .build()
        )
        openHelper.writableDatabase.close()
        openHelper.close()

        val upgradeHelper = helperFactory.create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(object : SupportSQLiteOpenHelper.Callback(4) {
                    override fun onCreate(db: SupportSQLiteDatabase) {}
                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {
                        assertEquals(3, oldVersion)
                        assertEquals(4, newVersion)
                        FluentPathDatabase.MIGRATION_3_4.migrate(db)
                    }
                })
                .build()
        )
        upgradeHelper.writableDatabase.close()
        upgradeHelper.close()

        val rawDb = SQLiteDatabase.openDatabase(
            context.getDatabasePath(dbName).absolutePath, null, SQLiteDatabase.OPEN_READWRITE
        )
        // Existing review history preserved, new columns defaulted honestly.
        rawDb.rawQuery(
            "SELECT vocabId, exerciseType, skill, itemRefType, itemRefId FROM review_events WHERE id = 1",
            null
        ).use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals(50L, cursor.getLong(0))
            assertEquals("EN_TO_MEANING", cursor.getString(1))
            assertEquals("VOCAB", cursor.getString(2))
            assertEquals("VOCAB", cursor.getString(3))
            assertTrue(cursor.isNull(4))
        }
        // Stage 3 tables exist and accept rows.
        listOf(
            "vocab_collocations", "saved_sentences", "sentence_vocab",
            "companion_profile", "companion_memory"
        ).forEach { table ->
            rawDb.rawQuery(
                "SELECT name FROM sqlite_master WHERE type='table' AND name=?",
                arrayOf(table)
            ).use { cursor -> assertTrue("missing table $table", cursor.moveToFirst()) }
        }
        rawDb.execSQL(
            "INSERT INTO saved_sentences (text, translation, explanation, sourceLabel, " +
                "timingProvenance, createdAt, reviewCount, correctCount) VALUES " +
                "('I make progress every day.', '', '', 'Manual', 'MANUAL', 1000, 0, 0)"
        )
        rawDb.execSQL(
            "INSERT INTO companion_memory (kind, content, sourceRef, confidence, " +
                "userConfirmed, createdAt, updatedAt) VALUES " +
                "('GOAL', 'Speak confidently', 'user', 1.0, 1, 1000, 1000)"
        )
        rawDb.close()
        context.deleteDatabase(dbName)
    }

    @Test
    fun gradedReview_wasCorrectComesFromGradeNotSelfRating() = runBlocking {
        val created = repository.saveNewVocab(
            VocabDraft(
                term = "eventually",
                arabicTranslation = "في نهاية المطاف",
                englishDefinition = "In the end.",
                collocations = listOf("eventually succeed")
            )
        )
        val id = (created as SaveVocabResult.Created).id
        val details = db.vocabDao().getByIdWithDetails(id)!!
        assertEquals(listOf("eventually succeed"), details.collocations.map { it.collocation })

        // Learner pressed Good, but the typed answer was graded wrong.
        repository.recordReview(
            vocab = details.vocab,
            sessionId = null,
            rating = ReviewRating.GOOD,
            exerciseType = "FILL_BLANK",
            responseTimeMs = 4000L,
            gradedCorrect = false
        )
        val event = repository.reviewEvents.first().first()
        assertFalse(event.wasCorrect)
        assertEquals("VOCAB", event.skill)
        assertEquals("VOCAB", event.itemRefType)
        assertEquals(id, event.itemRefId)
    }

    @Test
    fun sentenceMining_savesWithSourceLinksVocabAndDeduplicates() = runBlocking {
        val created = repository.saveNewVocab(
            VocabDraft(
                term = "progress",
                arabicTranslation = "تقدم",
                englishDefinition = "Moving forward."
            )
        )
        val vocabId = (created as SaveVocabResult.Created).id

        val saved = repository.saveSentence(
            text = "Step by step, I make progress every day.",
            sourceLabel = "Daily article",
            timingProvenance = "MANUAL"
        )
        assertTrue(saved is SaveSentenceResult.Created)
        val sentenceId = (saved as SaveSentenceResult.Created).id

        val sentences = repository.savedSentences.first()
        assertEquals(1, sentences.size)
        assertEquals("Daily article", sentences[0].sentence.sourceLabel)
        assertNull(sentences[0].sentence.startMs) // never invented
        assertTrue(sentences[0].vocab.any { it.id == vocabId })

        val duplicate = repository.saveSentence(text = "Step by step, I make progress every day.")
        assertTrue(duplicate is SaveSentenceResult.AlreadySaved)
        assertEquals(1, repository.savedSentences.first().size)

        // Graded sentence practice updates counters and the linked word's event log.
        val withVocab = repository.savedSentences.first().first()
        repository.recordSentenceReview(
            sentence = withVocab.sentence,
            vocab = withVocab.vocab.first(),
            sessionId = null,
            rating = ReviewRating.GOOD,
            exerciseType = "SENTENCE_COMPLETION_SAVED",
            gradedCorrect = true,
            responseTimeMs = 3000L
        )
        val after = repository.savedSentences.first().first().sentence
        assertEquals(1, after.reviewCount)
        assertEquals(1, after.correctCount)
        val event = repository.reviewEvents.first().first()
        assertEquals("SENTENCE", event.itemRefType)
        assertEquals(sentenceId, event.itemRefId)
        assertTrue(event.wasCorrect)

        repository.deleteSavedSentence(sentenceId)
        assertTrue(repository.savedSentences.first().isEmpty())
        // Deleting a sentence never deletes vocabulary.
        assertNotNull(db.vocabDao().getByIdWithDetails(vocabId))
    }

    @Test
    fun companionMemory_seedInspectCorrectDelete() = runBlocking {
        repository.ensureCompanionSeeded(
            englishLevel = "Intermediate",
            articleTopics = "Technology, Movies",
            dailyReviewGoal = 15
        )
        val profile = repository.companionProfile.first()
        assertNotNull(profile)
        assertEquals("Intermediate", profile!!.englishLevel)
        val seeded = repository.companionMemories.first()
        assertTrue(seeded.isNotEmpty())
        assertTrue(seeded.all { it.sourceRef == "settings" })

        // Seeding again must not duplicate or overwrite.
        repository.ensureCompanionSeeded("Advanced", "Sports", 30)
        assertEquals(seeded.size, repository.companionMemories.first().size)
        assertEquals("Intermediate", repository.companionProfile.first()!!.englishLevel)

        val userMemoryId = repository.addCompanionMemory("GOAL", "Speak confidently at work")
        var memories = repository.companionMemories.first()
        val userMemory = memories.first { it.id == userMemoryId }
        assertTrue(userMemory.userConfirmed)

        repository.correctCompanionMemory(userMemory, "Speak confidently with friends")
        memories = repository.companionMemories.first()
        assertEquals(
            "Speak confidently with friends",
            memories.first { it.id == userMemoryId }.content
        )

        repository.deleteCompanionMemory(userMemoryId)
        assertTrue(repository.companionMemories.first().none { it.id == userMemoryId })

        repository.deleteAllCompanionMemories()
        assertTrue(repository.companionMemories.first().isEmpty())
    }
}
