package com.example.core

import com.example.data.local.VocabEntity
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.max

/**
 * Pure, unit-testable logic for the vocabulary-first rebuild:
 * daily articles, the smart review queue, the vocabulary audiobook,
 * and the AI speaking chat. No Android dependencies here.
 */

// ---------------------------------------------------------------- daily article

data class DailyArticle(
    val title: String,
    val topic: String,
    val body: String,
    val source: String // "Gemini" or "Bundled (offline)"
)

object DailyArticleLogic {
    const val SOURCE_PREFIX = "daily-article:"

    fun dateKey(nowMs: Long = System.currentTimeMillis()): String =
        SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(nowMs))

    fun sourceRefFor(dateKey: String): String = SOURCE_PREFIX + dateKey

    fun isDailyArticleSource(sourceRef: String): Boolean = sourceRef.startsWith(SOURCE_PREFIX)

    /** Mixed topics, rotated deterministically by day so every day feels new. */
    fun topicForDay(topicsCsv: String, nowMs: Long = System.currentTimeMillis()): String {
        val topics = topicsCsv.split(",").map { it.trim() }.filter { it.isNotEmpty() }
            .ifEmpty { listOf("Daily life") }
        val cal = Calendar.getInstance().apply { timeInMillis = nowMs }
        val dayIndex = cal.get(Calendar.DAY_OF_YEAR) + cal.get(Calendar.YEAR) * 366
        return topics[Math.floorMod(dayIndex, topics.size)]
    }

    fun articlePrompt(topic: String, level: String, focusWords: List<String>): String {
        val focus = if (focusWords.isEmpty()) "" else
            "\nNaturally reuse these words the learner is studying, at most once each: " +
                focusWords.take(8).joinToString(", ") + "."
        return """
            Write a short English reading article for an Arabic-speaking learner at $level level.
            Topic: $topic.
            Length: 220-300 words, in 4-6 short paragraphs. Use clear, natural English with
            some useful new vocabulary for this level, but keep every sentence understandable.
            Do not add vocabulary lists, translations, markdown, or explanations.$focus
            Reply in exactly this format:
            TITLE: <a short interesting title>
            BODY:
            <the article text>
        """.trimIndent()
    }

    /** Parses the TITLE:/BODY: format; tolerates a missing TITLE line. */
    fun parseArticleResponse(raw: String, topic: String): DailyArticle? {
        val text = raw.trim()
        if (text.length < 80) return null
        val titleMatch = Regex("(?im)^TITLE:\\s*(.+)$").find(text)
        val bodyStart = Regex("(?im)^BODY:\\s*$").find(text)?.range?.last?.plus(1)
        val body = when {
            bodyStart != null -> text.substring(bodyStart).trim()
            titleMatch != null -> text.substring(titleMatch.range.last + 1).trim()
            else -> text
        }
        if (body.length < 80) return null
        val title = titleMatch?.groupValues?.get(1)?.trim()?.takeIf { it.isNotBlank() }
            ?: "Today's article: $topic"
        return DailyArticle(title = title, topic = topic, body = body, source = "Gemini")
    }

    fun bundledForDay(nowMs: Long = System.currentTimeMillis()): DailyArticle {
        val cal = Calendar.getInstance().apply { timeInMillis = nowMs }
        val dayIndex = cal.get(Calendar.DAY_OF_YEAR) + cal.get(Calendar.YEAR) * 366
        return BundledArticles.all[Math.floorMod(dayIndex, BundledArticles.all.size)]
    }
}

/** Offline article pack used when no Gemini key is set or the network fails. */
object BundledArticles {
    val all: List<DailyArticle> = listOf(
        DailyArticle(
            "Why Small Habits Change Your Life", "Daily life",
            """
            Many people wait for a big moment to change their life. They imagine a new job, a new city, or a perfect Monday morning. But real change usually begins with something much smaller: a tiny habit repeated every day.

            A habit is an action you do almost without thinking. Brushing your teeth is a habit. Checking your phone is also a habit. Because habits are automatic, they are powerful. They quietly decide how your day looks, and over months, they decide who you become.

            The secret is to make the first step so easy that you cannot refuse it. If you want to read more, read one page. If you want to learn English, learn five words and say them out loud. A small success gives you confidence, and confidence makes the next step easier.

            Of course, some days will be difficult. You will be tired, busy, or simply not in the mood. On those days, do the minimum and protect the chain. Missing once is normal; missing twice starts a new, unwanted habit.

            In the end, you do not rise to the level of your dreams. You fall to the level of your daily system. Build a kind system, repeat it patiently, and let time do the heavy work for you.
            """.trimIndent(), "Bundled (offline)"
        ),
        DailyArticle(
            "The Phone in Your Pocket Is a Supercomputer", "Technology",
            """
            Fifty years ago, a computer filled an entire room. It was slow, expensive, and only a few experts knew how to use it. Today, the phone in your pocket is millions of times more powerful, and a child can use it without any training.

            This small device contains a camera, a map, a library, a cinema, and a translator. It can recognize your face, understand your voice, and connect you to almost anyone on Earth in seconds. For language learners, it is especially valuable: dictionaries, videos, flashcards, and conversation partners are always available.

            However, power has a price. The same phone that teaches you English can also steal your attention. Every notification is designed to pull you back. Many people check their phones more than a hundred times a day, often without a real reason.

            The solution is not to throw the phone away. The solution is to use it with intention. Decide what you want before you unlock the screen. Turn off notifications that do not matter. Keep learning apps on the first screen and distracting apps far away.

            Technology is a tool. In careful hands, it can make you smarter, faster, and more connected. The question is simple: are you using your phone, or is your phone using you?
            """.trimIndent(), "Bundled (offline)"
        ),
        DailyArticle(
            "Cooking at Home: Cheaper, Healthier, Happier", "Cooking",
            """
            Eating in restaurants is enjoyable, but cooking at home has quiet advantages that many people forget. First, it is usually much cheaper. The ingredients for a family meal often cost less than one plate in a restaurant.

            Second, home cooking is healthier because you control everything. You choose fresh vegetables, good oil, and the amount of salt. There are no hidden ingredients and no mysterious sauces. Even simple food, prepared with care, can taste wonderful.

            Third, cooking is a skill that grows with practice. Your first attempts may be slow or imperfect, and that is completely normal. Every recipe teaches you something: how heat changes food, how spices work together, and how timing matters. Soon, you stop following instructions exactly and start trusting your own taste.

            Cooking also brings people together. Preparing food with family or friends creates conversation and laughter. The meal becomes a memory, not just fuel for the body.

            You do not need expensive equipment or complicated recipes to begin. Start with one dish you love, cook it every weekend, and improve it a little each time. In a few months, you will be surprised by what your own hands can create.
            """.trimIndent(), "Bundled (offline)"
        ),
        DailyArticle(
            "Why We Love Stories on Screen", "Movies",
            """
            Human beings have always loved stories. Long before cinema existed, people sat around fires and listened to tales of heroes, danger, and love. Movies simply gave those stories light, sound, and movement.

            A good film does more than entertain us. It lets us live another life for two hours. We can travel to other countries, enter other minds, and feel emotions we may never experience ourselves. When a character changes, we quietly ask whether we could change too.

            That is why the most memorable characters are rarely perfect. We remember the teacher who becomes a criminal, the quiet man who finds courage, or the stranger who learns to care. Their transformation feels true because real people are also full of contradictions.

            For English learners, movies are a gift. You hear natural speech, real pronunciation, and expressions that textbooks rarely teach. Watching with English subtitles connects sound and spelling, and pausing to repeat a line trains both your ear and your mouth.

            So the next time you watch a film, do not only follow the plot. Listen to how people speak, notice the words they choose, and steal one beautiful sentence for yourself.
            """.trimIndent(), "Bundled (offline)"
        ),
        DailyArticle(
            "Sleep: The Free Medicine", "Science",
            """
            We spend about one third of our lives asleep, yet many people treat sleep as wasted time. Scientists disagree. Sleep is when the brain repairs itself, organizes memories, and prepares for the next day.

            During deep sleep, your brain moves new information from short-term storage to long-term memory. This is why studying before bed can be so effective: while you sleep, your mind quietly reviews what you learned, including new English words.

            Lack of sleep has the opposite effect. After a short night, concentration falls, mood becomes unstable, and even simple decisions feel difficult. Drivers who are very tired can be as dangerous as drivers who drank alcohol.

            Good sleep does not require expensive products. Keep a regular schedule, make your room dark and cool, and stop using bright screens shortly before bed. Coffee late in the day can also disturb your night, even if you fall asleep easily.

            Think of sleep as part of your training, not a break from it. Athletes, musicians, and language learners all improve while they rest. Protect your sleep, and your waking hours will thank you.
            """.trimIndent(), "Bundled (offline)"
        ),
        DailyArticle(
            "Walking Through an Old City", "Travel",
            """
            Every old city has two maps. The first map shows streets, squares, and famous buildings. The second map is invisible: it is made of smells, sounds, memories, and small daily rituals.

            In the morning, shopkeepers open their doors and greet their neighbors. The smell of fresh bread mixes with coffee and spices. Cats sleep in sunny corners, and children run to school through narrow streets that were built centuries ago.

            Tourists usually hurry from one famous place to another, taking photographs and checking lists. But the real soul of a city is often found between the famous places: in a quiet courtyard, a small workshop, or a conversation with an old man who has lived on the same street for seventy years.

            Walking slowly changes what you notice. You see carved doors, hidden gardens, and details that speed makes invisible. You also begin to understand how people actually live, work, and celebrate in that place.

            Travel does not always require a plane ticket. Sometimes the most interesting journey is a slow walk through your own city, looking at familiar streets with fresh eyes.
            """.trimIndent(), "Bundled (offline)"
        )
    )
}

// ---------------------------------------------------------------- smart review

object ReviewQueueLogic {
    /**
     * Builds today's queue: due words first (most overdue and weakest first),
     * then brand-new words up to [newWordsPerDay], capped at [dailyGoal].
     */
    fun selectQueue(
        vocab: List<VocabEntity>,
        nowMs: Long = System.currentTimeMillis(),
        dailyGoal: Int = 15,
        newWordsPerDay: Int = 10
    ): List<VocabEntity> {
        val due = vocab.filter { it.nextReviewAt <= nowMs && it.reps > 0 }
            .sortedWith(
                compareByDescending<VocabEntity> { weaknessScore(it, nowMs) }
                    .thenBy { it.nextReviewAt }
            )
        val fresh = vocab.filter { it.reps == 0 }
            .sortedBy { it.dateAdded }
            .take(newWordsPerDay.coerceAtLeast(0))
        return (due + fresh).distinctBy { it.id }.take(dailyGoal.coerceAtLeast(1))
    }

    /** Higher = needs more practice: lapses, failures, low mastery, long overdue. */
    fun weaknessScore(vocab: VocabEntity, nowMs: Long = System.currentTimeMillis()): Double {
        val overdueDays = max(0.0, (nowMs - vocab.nextReviewAt) / 86_400_000.0)
        val failureRate = if (vocab.successfulRecalls + vocab.failedRecalls > 0) {
            vocab.failedRecalls.toDouble() / (vocab.successfulRecalls + vocab.failedRecalls)
        } else 0.0
        return vocab.lapses * 3.0 +
            failureRate * 5.0 +
            (100 - vocab.masteryScore) / 20.0 +
            overdueDays.coerceAtMost(14.0) * 0.5 +
            if (vocab.learningStatus == "LEARNING") 1.0 else 0.0
    }

    fun weakWords(vocab: List<VocabEntity>, nowMs: Long = System.currentTimeMillis(), limit: Int = 8): List<VocabEntity> =
        vocab.filter { it.reps > 0 }
            .sortedByDescending { weaknessScore(it, nowMs) }
            .take(limit)

    fun dueCount(vocab: List<VocabEntity>, nowMs: Long = System.currentTimeMillis()): Int =
        vocab.count { it.nextReviewAt <= nowMs }

    /** Words the notification should mention: due + weakest, capped for readability. */
    fun notificationWords(
        vocab: List<VocabEntity>,
        nowMs: Long = System.currentTimeMillis(),
        limit: Int = 5
    ): List<VocabEntity> =
        vocab.filter { it.nextReviewAt <= nowMs }
            .sortedByDescending { weaknessScore(it, nowMs) }
            .take(limit)
}

// ---------------------------------------------------------------- audiobook

data class AudiobookEntry(
    val vocabId: Long,
    val term: String,
    val script: String
)

object VocabAudiobookLogic {
    /** Due/weak words first, then the rest; each entry is one TTS utterance. */
    fun buildQueue(
        vocab: List<VocabEntity>,
        examplesByVocabId: Map<Long, List<String>> = emptyMap(),
        nowMs: Long = System.currentTimeMillis(),
        limit: Int = 50
    ): List<AudiobookEntry> {
        val ordered = vocab.sortedWith(
            compareByDescending<VocabEntity> { it.nextReviewAt <= nowMs }
                .thenByDescending { ReviewQueueLogic.weaknessScore(it, nowMs) }
        ).take(limit)
        return ordered.map { word ->
            val example = examplesByVocabId[word.id]?.firstOrNull()?.takeIf { it.isNotBlank() }
                ?: word.contextSentence.takeIf { it.isNotBlank() }
            val script = buildString {
                append(word.term).append(". ")
                if (word.englishDefinition.isNotBlank()) append(word.englishDefinition).append(". ")
                if (example != null) append("Example: ").append(example)
            }.trim()
            AudiobookEntry(vocabId = word.id, term = word.term, script = script)
        }
    }

    fun nextIndex(current: Int, size: Int): Int = if (size == 0) -1 else (current + 1) % size
    fun previousIndex(current: Int, size: Int): Int =
        if (size == 0) -1 else if (current <= 0) size - 1 else current - 1
}

// ---------------------------------------------------------------- speak chat

data class SpeakMessage(val fromUser: Boolean, val text: String, val correction: String = "")

data class SpeakReply(val reply: String, val correction: String, val tip: String)

object SpeakChatLogic {
    fun chatPrompt(
        history: List<SpeakMessage>,
        userText: String,
        level: String,
        focusWords: List<String>
    ): String {
        val transcript = history.takeLast(8).joinToString("\n") {
            (if (it.fromUser) "Learner: " else "Teacher: ") + it.text
        }
        val focus = if (focusWords.isEmpty()) "" else
            "\nWhen natural, use or invite these words: ${focusWords.take(6).joinToString(", ")}."
        return """
            You are a friendly English speaking teacher chatting with an Arabic-speaking learner
            at $level level. Keep replies short (2-4 sentences), warm, and easy to understand.
            Always end with one simple question so the learner keeps speaking.
            Gently correct only the most important mistake, if there is one.$focus
            Conversation so far:
            $transcript
            Learner: $userText
            Reply in exactly this format:
            REPLY: <your spoken reply, ending with a question>
            CORRECTION: <corrected version of the learner's sentence, or NONE>
            TIP: <one short vocabulary or grammar tip, or NONE>
        """.trimIndent()
    }

    fun parseReply(raw: String): SpeakReply {
        fun field(name: String): String =
            Regex("(?im)^$name:\\s*(.+)$").find(raw)?.groupValues?.get(1)?.trim().orEmpty()
        val reply = field("REPLY").ifBlank { raw.trim() }
        val correction = field("CORRECTION").takeUnless { it.equals("NONE", true) }.orEmpty()
        val tip = field("TIP").takeUnless { it.equals("NONE", true) }.orEmpty()
        return SpeakReply(reply = reply, correction = correction, tip = tip)
    }

    /** Offline fallback so the Speak tab still works without a Gemini key. */
    fun offlineReply(userText: String, turn: Int): SpeakReply {
        val prompts = listOf(
            "Good try! Tell me more about your day. What did you do this morning?",
            "Interesting! Why do you like that? Try to answer with 'because'.",
            "Nice speaking. What is one thing you want to do this weekend?",
            "Great. Can you describe your city in three sentences?",
            "Well done. What food do you love cooking, and how do you make it?"
        )
        return SpeakReply(
            reply = prompts[Math.floorMod(turn, prompts.size)],
            correction = "",
            tip = "Add a free Gemini key in Settings for real AI conversation and corrections."
        )
    }
}
