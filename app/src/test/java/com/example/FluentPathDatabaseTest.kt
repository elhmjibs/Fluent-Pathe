package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.core.LearningAnalyticsEngine
import com.example.core.ReviewRating
import com.example.data.local.FluentPathDatabase
import com.example.data.local.LearningMaterialEntity
import com.example.data.repository.FluentPathRepository
import com.example.data.repository.SaveVocabResult
import com.example.data.repository.VocabDraft
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class FluentPathDatabaseTest {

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
    fun duplicateDetection_preventsDuplicateAndPreservesHistoryOnUpdate() = runBlocking {
        val draft = VocabDraft(
            term = "Eventually",
            arabicTranslation = "في نهاية المطاف",
            englishDefinition = "In the end.",
            synonyms = listOf("finally", "ultimately"),
            examples = listOf("Eventually she succeeded.")
        )
        val created = repository.saveNewVocab(draft)
        assertTrue(created is SaveVocabResult.Created)
        val id = (created as SaveVocabResult.Created).id

        // Record one offline review so history exists
        val original = db.vocabDao().getByIdWithDetails(id)!!.vocab
        repository.recordReview(original, null, ReviewRating.GOOD, "EN_TO_MEANING", 1500L)

        // Attempt to save duplicate in lowercase
        val dup = repository.saveNewVocab(draft.copy(term = "eventually", englishDefinition = "At last, after time."))
        assertTrue(dup is SaveVocabResult.DuplicateFound)

        // Update preserving history
        val existing = (dup as SaveVocabResult.DuplicateFound).existing
        repository.updateExistingVocab(existing, draft.copy(englishDefinition = "At last, after time."), preserveHistory = true)

        val reloaded = db.vocabDao().getByIdWithDetails(id)!!.vocab
        assertEquals("At last, after time.", reloaded.englishDefinition)
        assertEquals(1, reloaded.reps)
        assertEquals(1, reloaded.successfulRecalls)
    }

    @Test
    fun deletingMaterial_preservesVocabularySavedFromIt() = runBlocking {
        val matId = repository.addLearningMaterial(
            title = "Test Story",
            contentType = "STORY",
            sourceRef = "Local",
            extractedText = "Resilience matters every day."
        )
        val saved = repository.saveNewVocab(
            VocabDraft(
                term = "resilience",
                arabicTranslation = "المرونة",
                englishDefinition = "Ability to recover quickly.",
                sourceLabel = "Test Story",
                sourceMaterialId = matId
            )
        )
        val vocabId = (saved as SaveVocabResult.Created).id

        val material: LearningMaterialEntity = db.learningMaterialDao().getById(matId)!!
        repository.deleteMaterial(material)

        val vocabAfterDelete = db.vocabDao().getByIdWithDetails(vocabId)
        assertNotNull(vocabAfterDelete)
        assertEquals("resilience", vocabAfterDelete!!.vocab.normalizedTerm)
    }

    @Test
    fun offlineReviewAndAnalytics_persistAndComputeAccurately() = runBlocking {
        repository.ensureSeededIfFirstLaunch()
        val vocabList = repository.vocabulary.first()
        assertTrue(vocabList.size >= 6)

        val firstWord = vocabList.first().vocab
        val sessionId = repository.startReviewSession()
        repository.recordReview(firstWord, sessionId, ReviewRating.GOOD, "EN_TO_MEANING", 1200L)
        repository.completeReviewSession(sessionId, 1, 1, 1200L)

        val events = repository.reviewEvents.first()
        val sessions = repository.reviewSessions.first()
        val analytics = LearningAnalyticsEngine.compute(
            vocab = repository.vocabulary.first().map { it.vocab },
            events = events,
            sessions = sessions
        )
        assertEquals(1, analytics.todayReviewed)
        assertEquals(100, analytics.overallAccuracyPercent)
        assertEquals(1, analytics.streakDays)
        assertEquals(1, analytics.totalSessions)
    }
}
