package com.example

import com.example.core.DailyArticleLogic
import com.example.core.GeminiClient
import com.example.core.ReviewQueueLogic
import com.example.core.SpeakChatLogic
import com.example.core.SpeakMessage
import com.example.core.VocabAudiobookLogic
import com.example.data.local.VocabEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VocabularyRebuildTest {

    private val now = 1_800_000_000_000L
    private val day = 86_400_000L

    private fun word(
        id: Long,
        term: String = "word$id",
        reps: Int = 1,
        lapses: Int = 0,
        mastery: Int = 50,
        nextReviewAt: Long = now - day,
        dateAdded: Long = now - 10 * day,
        successful: Int = 2,
        failed: Int = 0,
        status: String = "REVIEW",
        definition: String = "a meaning",
        arabic: String = "معنى",
        context: String = "I use word$id every day."
    ) = VocabEntity(
        id = id,
        term = term,
        normalizedTerm = term.lowercase(),
        arabicTranslation = arabic,
        englishDefinition = definition,
        contextSentence = context,
        dateAdded = dateAdded,
        reps = reps,
        lapses = lapses,
        successfulRecalls = successful,
        failedRecalls = failed,
        nextReviewAt = nextReviewAt,
        learningStatus = status,
        masteryScore = mastery
    )

    @Test
    fun reviewQueue_dueWeakFirst_thenNewWordsCapped() {
        val strong = word(1, mastery = 95, nextReviewAt = now - day)
        val weak = word(2, lapses = 4, mastery = 10, failed = 4, successful = 1, nextReviewAt = now - 5 * day)
        val notDue = word(3, nextReviewAt = now + 3 * day)
        val fresh = (10L..25L).map { word(it, reps = 0, dateAdded = now - it) }

        val queue = ReviewQueueLogic.selectQueue(
            vocab = listOf(strong, weak, notDue) + fresh,
            nowMs = now,
            dailyGoal = 15,
            newWordsPerDay = 5
        )

        assertEquals(2L, queue.first().id) // weakest, most overdue first
        assertTrue(queue.none { it.id == 3L }) // not due yet
        assertEquals(5, queue.count { it.reps == 0 }) // new-word cap respected
        assertTrue(queue.size <= 15)
    }

    @Test
    fun weakWords_andNotificationWords_prioritizeFailures() {
        val words = listOf(
            word(1, mastery = 90),
            word(2, lapses = 3, mastery = 20, failed = 3, successful = 1),
            word(3, nextReviewAt = now + day, lapses = 9, mastery = 0)
        )
        assertEquals(3L, ReviewQueueLogic.weakWords(words, now).first().id) // weakest overall
        val notify = ReviewQueueLogic.notificationWords(words, now)
        assertEquals(2, notify.size) // only due words
        assertEquals(2L, notify.first().id)
        assertEquals(2, ReviewQueueLogic.dueCount(words, now))
    }

    @Test
    fun dailyArticle_topicRotatesAndBundledFallbackExists() {
        val topics = "Technology, Movies, Cooking"
        val t1 = DailyArticleLogic.topicForDay(topics, now)
        val t2 = DailyArticleLogic.topicForDay(topics, now + day)
        assertTrue(t1 in topics.split(", "))
        assertTrue(t1 != t2)
        val bundled = DailyArticleLogic.bundledForDay(now)
        assertTrue(bundled.body.length > 400)
        assertEquals("Bundled (offline)", bundled.source)
        assertTrue(DailyArticleLogic.isDailyArticleSource(DailyArticleLogic.sourceRefFor("2026-12-28")))
    }

    @Test
    fun dailyArticle_parseGeminiFormatAndRejectShort() {
        val raw = "TITLE: The City at Dawn\nBODY:\n" + "The city wakes slowly. ".repeat(12)
        val article = DailyArticleLogic.parseArticleResponse(raw, "Travel")
        assertNotNull(article)
        assertEquals("The City at Dawn", article!!.title)
        assertTrue(article.body.startsWith("The city wakes"))
        assertNull(DailyArticleLogic.parseArticleResponse("too short", "Travel"))
    }

    @Test
    fun audiobook_dueWeakFirst_scriptHasMeaningAndExample() {
        val words = listOf(
            word(1, term = "brave", nextReviewAt = now + day),
            word(2, term = "fragile", lapses = 2, mastery = 15)
        )
        val queue = VocabAudiobookLogic.buildQueue(words, nowMs = now)
        assertEquals("fragile", queue.first().term)
        assertTrue(queue.first().script.contains("a meaning"))
        assertTrue(queue.first().script.contains("Example:"))
        assertEquals(0, VocabAudiobookLogic.nextIndex(1, 2))
        assertEquals(1, VocabAudiobookLogic.previousIndex(0, 2))
        assertEquals(-1, VocabAudiobookLogic.nextIndex(0, 0))
    }

    @Test
    fun speakChat_promptAndParse_withCorrection() {
        val prompt = SpeakChatLogic.chatPrompt(
            history = listOf(SpeakMessage(false, "Hello!")),
            userText = "I goed to market yesterday",
            level = "Intermediate",
            focusWords = listOf("fragile")
        )
        assertTrue(prompt.contains("I goed to market"))
        assertTrue(prompt.contains("fragile"))

        val reply = SpeakChatLogic.parseReply(
            "REPLY: Nice! What did you buy?\nCORRECTION: I went to the market yesterday.\nTIP: Use 'went' for the past of 'go'."
        )
        assertEquals("Nice! What did you buy?", reply.reply)
        assertEquals("I went to the market yesterday.", reply.correction)
        assertTrue(reply.tip.contains("went"))

        val none = SpeakChatLogic.parseReply("REPLY: Great!\nCORRECTION: NONE\nTIP: NONE")
        assertEquals("", none.correction)
        assertEquals("", none.tip)
    }

    @Test
    fun geminiClient_extractsTextAndEscapesJson() {
        val payload = """{"candidates":[{"content":{"parts":[{"text":"Hello \"world\"\nLine two"}]}}]}"""
        assertEquals("Hello \"world\"\nLine two", GeminiClient.extractText(payload))
        val request = GeminiClient.buildRequestJson("Say \"hi\"\nplease")
        assertTrue(request.contains("\\\"hi\\\""))
        assertTrue(request.contains("\\nplease"))
    }
}
