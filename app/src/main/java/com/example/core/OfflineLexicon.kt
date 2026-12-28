package com.example.core

data class LexiconEntry(
    val term: String,
    val arabicTranslation: String,
    val englishDefinition: String,
    val partOfSpeech: String,
    val ipa: String,
    val synonyms: List<String>,
    val examples: List<String>,
    val difficultyLevel: String = "Intermediate",
    val entryType: String = "Single Word"
)

/**
 * Compact built-in offline English-Arabic glossary for immediate offline taps
 * on common intermediate words before optional Gemini AI enrichment is requested.
 */
object OfflineLexicon {

    private val entries: Map<String, LexiconEntry> = listOf(
        LexiconEntry(
            term = "eventually",
            arabicTranslation = "في نهاية المطاف",
            englishDefinition = "In the end, especially after a long time or a series of problems.",
            partOfSpeech = "adverb",
            ipa = "/ɪˈvɛn.tʃu.ə.li/",
            synonyms = listOf("finally", "ultimately", "in time"),
            examples = listOf(
                "Keep practicing every day, and you will eventually speak with confidence.",
                "They searched for hours and eventually found the quiet café.",
                "She eventually realized that slow progress still moves her forward."
            )
        ),
        LexiconEntry(
            term = "consistent",
            arabicTranslation = "ثابت / مستمر",
            englishDefinition = "Doing something regularly in the same steady way over time.",
            partOfSpeech = "adjective",
            ipa = "/kənˈsɪs.tənt/",
            synonyms = listOf("steady", "reliable", "regular"),
            examples = listOf(
                "Consistent daily reading builds vocabulary faster than long weekend sessions.",
                "His pronunciation has shown consistent improvement this month.",
                "Stay consistent even when you only have ten minutes to study."
            )
        ),
        LexiconEntry(
            term = "curiosity",
            arabicTranslation = "الفضول",
            englishDefinition = "A strong desire to know, explore, or learn more about something.",
            partOfSpeech = "noun",
            ipa = "/ˌkjʊr.iˈɑː.sə.ti/",
            synonyms = listOf("interest", "wonder", "inquisitiveness"),
            examples = listOf(
                "Curiosity turns difficult articles into exciting discoveries.",
                "Out of curiosity, she paused the video to check the new idiom.",
                "A sense of curiosity keeps learners coming back every day."
            )
        ),
        LexiconEntry(
            term = "break down",
            arabicTranslation = "يُقسّم / يبسط",
            englishDefinition = "To divide a complex idea or task into smaller, easier parts.",
            partOfSpeech = "phrasal verb",
            ipa = "/breɪk daʊn/",
            synonyms = listOf("simplify", "divide", "analyze"),
            examples = listOf(
                "Let's break down this long sentence one clause at a time.",
                "He likes to break down new goals into simple daily habits.",
                "Good teachers break down hard topics into clear examples."
            ),
            entryType = "Phrasal Verb"
        ),
        LexiconEntry(
            term = "reluctant",
            arabicTranslation = "متردد",
            englishDefinition = "Unwilling or hesitant to do something because you are unsure.",
            partOfSpeech = "adjective",
            ipa = "/rɪˈlʌk.tənt/",
            synonyms = listOf("hesitant", "unwilling", "unsure"),
            examples = listOf(
                "At first, he was reluctant to speak English during team meetings.",
                "She felt reluctant to leave her comfortable routine behind.",
                "Don't be reluctant to make mistakes while learning a language."
            )
        ),
        LexiconEntry(
            term = "perspective",
            arabicTranslation = "منظور / وجهة نظر",
            englishDefinition = "A particular way of thinking about or seeing a situation.",
            partOfSpeech = "noun",
            ipa = "/pərˈspɛk.tɪv/",
            synonyms = listOf("viewpoint", "outlook", "angle"),
            examples = listOf(
                "Listening to real interviews gave him a fresh perspective on daily life.",
                "Traveling helps people understand another person's perspective.",
                "From my perspective, context makes vocabulary easier to remember."
            )
        ),
        LexiconEntry(
            term = "momentum",
            arabicTranslation = "زخم / اندفاع",
            englishDefinition = "The strength or speed that keeps progress moving forward once it starts.",
            partOfSpeech = "noun",
            ipa = "/moʊˈmɛn.təm/",
            synonyms = listOf("drive", "impetus", "energy"),
            examples = listOf(
                "Reviewing a few words each morning keeps your momentum alive.",
                "The project gained real momentum after the first successful week.",
                "Short daily victories create lasting momentum."
            ),
            difficultyLevel = "Upper-Intermediate"
        ),
        LexiconEntry(
            term = "figure out",
            arabicTranslation = "يفهم / يكتشف الحل",
            englishDefinition = "To understand or solve something by thinking carefully about it.",
            partOfSpeech = "phrasal verb",
            ipa = "/ˈfɪɡ.jər aʊt/",
            synonyms = listOf("solve", "understand", "discover"),
            examples = listOf(
                "Can you figure out the meaning of this phrase from the sentence?",
                "She finally figured out how to adjust her speaking rhythm.",
                "Give yourself a moment to figure out the pattern."
            ),
            entryType = "Phrasal Verb"
        ),
        LexiconEntry(
            term = "subtle",
            arabicTranslation = "دقيق / لطيف",
            englishDefinition = "Small, delicate, and not immediately obvious, yet still important.",
            partOfSpeech = "adjective",
            ipa = "/ˈsʌt.əl/",
            synonyms = listOf("delicate", "slight", "nuanced"),
            examples = listOf(
                "There is a subtle difference between 'speak' and 'talk' in natural English.",
                "Notice the subtle change in tone when a speaker asks a polite question.",
                "Her accent carries subtle hints of her hometown."
            ),
            difficultyLevel = "Upper-Intermediate"
        ),
        LexiconEntry(
            term = "resilience",
            arabicTranslation = "المرونة / القدرة على التعافي",
            englishDefinition = "The ability to recover quickly from difficulties and keep going.",
            partOfSpeech = "noun",
            ipa = "/rɪˈzɪl.jəns/",
            synonyms = listOf("strength", "toughness", "perseverance"),
            examples = listOf(
                "Learning a new language requires patience and resilience.",
                "Her resilience helped her stay focused after a difficult week.",
                "Small setbacks build resilience when you keep showing up."
            ),
            difficultyLevel = "Upper-Intermediate"
        ),
        LexiconEntry(
            term = "glance",
            arabicTranslation = "يلقي نظرة خاطفة",
            englishDefinition = "To look quickly at someone or something for a brief moment.",
            partOfSpeech = "verb",
            ipa = "/ɡlæns/",
            synonyms = listOf("peek", "glimpse", "look"),
            examples = listOf(
                "He glanced at the transcript while listening to the podcast.",
                "She gave a quick glance at her watch before leaving.",
                "Try to listen first and only glance at the subtitles when needed."
            )
        ),
        LexiconEntry(
            term = "habit",
            arabicTranslation = "عادة",
            englishDefinition = "Something you do regularly, often without having to think about it.",
            partOfSpeech = "noun",
            ipa = "/ˈhæb.ɪt/",
            synonyms = listOf("routine", "practice", "custom"),
            examples = listOf(
                "Reading for ten minutes before sleep is a wonderful habit.",
                "Good study habits matter more than sudden bursts of motivation.",
                "He made a habit of saving three useful words every evening."
            ),
            difficultyLevel = "Beginner"
        ),
        LexiconEntry(
            term = "meaningful",
            arabicTranslation = "ذو معنى / هادف",
            englishDefinition = "Having real value, importance, or a clear purpose.",
            partOfSpeech = "adjective",
            ipa = "/ˈmiː.nɪŋ.fəl/",
            synonyms = listOf("valuable", "important", "significant"),
            examples = listOf(
                "Saving words from stories you enjoy creates meaningful practice.",
                "They had a meaningful conversation about career goals.",
                "Every meaningful skill takes steady time to grow."
            )
        ),
        LexiconEntry(
            term = "attention",
            arabicTranslation = "انتباه / تركيز",
            englishDefinition = "Notice or careful focus given to someone or something.",
            partOfSpeech = "noun",
            ipa = "/əˈtɛn.ʃən/",
            synonyms = listOf("focus", "concentration", "notice"),
            examples = listOf(
                "Pay close attention to how native speakers stress key words.",
                "Quiet spaces make it easier to keep your attention on reading.",
                "The speaker captured everyone's attention in the first minute."
            ),
            difficultyLevel = "Beginner"
        ),
        LexiconEntry(
            term = "rhythm",
            arabicTranslation = "إيقاع",
            englishDefinition = "A regular, repeated pattern of sound or movement.",
            partOfSpeech = "noun",
            ipa = "/ˈrɪð.əm/",
            synonyms = listOf("cadence", "flow", "pattern"),
            examples = listOf(
                "Shadowing short video clips helps you absorb the rhythm of English.",
                "She found a calm daily rhythm for reading and reviewing.",
                "Natural speech has a clear rhythm of stressed and soft syllables."
            )
        ),
        LexiconEntry(
            term = "overwhelming",
            arabicTranslation = "مُرهق / طاغٍ",
            englishDefinition = "Very strong or large, making it hard to deal with or understand.",
            partOfSpeech = "adjective",
            ipa = "/ˌoʊ.vərˈwɛl.mɪŋ/",
            synonyms = listOf("intense", "daunting", "excessive"),
            examples = listOf(
                "Long word lists can feel overwhelming, so start with five words a day.",
                "The response to her first English presentation was overwhelming.",
                "When a text feels overwhelming, listen to it one sentence at a time."
            )
        ),
        LexiconEntry(
            term = "steady",
            arabicTranslation = "ثابت / مستقر",
            englishDefinition = "Continuing evenly at the same pace without sudden stops.",
            partOfSpeech = "adjective",
            ipa = "/ˈstɛd.i/",
            synonyms = listOf("constant", "even", "balanced"),
            examples = listOf(
                "Steady effort turns unfamiliar words into effortless speech.",
                "Keep a steady pace while reading aloud.",
                "Her confidence grew through steady weekly practice."
            )
        ),
        LexiconEntry(
            term = "clarify",
            arabicTranslation = "يوضح",
            englishDefinition = "To make a statement or idea clearer and easier to understand.",
            partOfSpeech = "verb",
            ipa = "/ˈklær.ə.faɪ/",
            synonyms = listOf("explain", "simplify", "illuminate"),
            examples = listOf(
                "Could you clarify what that expression means in this context?",
                "A short example sentence can quickly clarify a tricky verb.",
                "She paused to clarify the difference between the two synonyms."
            )
        ),
        LexiconEntry(
            term = "fluent",
            arabicTranslation = "طليق / فصيح",
            englishDefinition = "Able to express yourself easily, naturally, and accurately in a language.",
            partOfSpeech = "adjective",
            ipa = "/ˈfluː.ənt/",
            synonyms = listOf("smooth", "articulate", "natural"),
            examples = listOf(
                "Becoming fluent happens gradually through listening and active recall.",
                "He speaks fluent English and Arabic during international calls.",
                "Reading real conversations makes your phrasing more fluent."
            )
        ),
        LexiconEntry(
            term = "effortless",
            arabicTranslation = "بلا جهد / سلس",
            englishDefinition = "Seeming very easy and natural, requiring little noticeable strain.",
            partOfSpeech = "adjective",
            ipa = "/ˈɛf.ərt.ləs/",
            synonyms = listOf("smooth", "natural", "easy"),
            examples = listOf(
                "After many reviews, recalling the phrase finally felt effortless.",
                "Good design makes daily learning feel effortless.",
                "Her calm delivery made the difficult speech look effortless."
            )
        ),
        LexiconEntry(
            term = "context",
            arabicTranslation = "سياق",
            englishDefinition = "The words or situation surrounding something that help explain its meaning.",
            partOfSpeech = "noun",
            ipa = "/ˈkɑːn.tɛkst/",
            synonyms = listOf("setting", "background", "situation"),
            examples = listOf(
                "Always save a word with the context sentence where you first met it.",
                "In this context, 'run' means to manage a small business.",
                "Context gives memory a strong anchor."
            )
        ),
        LexiconEntry(
            term = "absorb",
            arabicTranslation = "يستوعب / يمتص",
            englishDefinition = "To take in information or knowledge deeply and understand it naturally.",
            partOfSpeech = "verb",
            ipa = "/əbˈzɔːrb/",
            synonyms = listOf("grasp", "take in", "assimilate"),
            examples = listOf(
                "It is easier to absorb new vocabulary inside a compelling story.",
                "Take a short break so your brain can absorb what you just read.",
                "Listening repeatedly helps you absorb natural grammar patterns."
            )
        ),
        LexiconEntry(
            term = "on the same page",
            arabicTranslation = "على نفس الموجة / متفقين",
            englishDefinition = "Having the same understanding or agreement about a plan or situation.",
            partOfSpeech = "idiom",
            ipa = "/ɑːn ðə seɪm peɪdʒ/",
            synonyms = listOf("aligned", "in agreement", "united"),
            examples = listOf(
                "Let's review the notes quickly so everyone is on the same page.",
                "Clear communication keeps a team on the same page.",
                "I'm glad we are finally on the same page about the schedule."
            ),
            entryType = "Idiom"
        )
    ).associateBy { SubtitleParser.normalizeTerm(it.term) }

    fun lookup(rawTerm: String): LexiconEntry? {
        val norm = SubtitleParser.normalizeTerm(rawTerm)
        entries[norm]?.let { return it }
        // Simple suffix normalization for inflected words (e.g., glanced -> glance, habits -> habit)
        val candidates = listOfNotNull(
            norm.removeSuffix("s").takeIf { norm.endsWith("s") && norm.length > 3 },
            norm.removeSuffix("ed").takeIf { norm.endsWith("ed") && norm.length > 4 },
            (norm.removeSuffix("ed") + "e").takeIf { norm.endsWith("ed") && norm.length > 4 },
            norm.removeSuffix("ing").takeIf { norm.endsWith("ing") && norm.length > 5 },
            (norm.removeSuffix("ing") + "e").takeIf { norm.endsWith("ing") && norm.length > 5 },
            norm.removeSuffix("ly").takeIf { norm.endsWith("ly") && norm.length > 4 }
        )
        for (c in candidates) {
            entries[c]?.let { return it }
        }
        return null
    }

    fun starterWords(): List<LexiconEntry> = entries.values.take(10)
}
