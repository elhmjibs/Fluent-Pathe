package com.example.core

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.core.transcription.ModelRegistry
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "fluentpath_prefs")

enum class ThemeMode(val label: String) {
    SYSTEM("System"),
    LIGHT("Light"),
    DARK("Dark")
}

data class UserSettings(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val dailyReviewGoal: Int = 15,
    val readingFontSizeSp: Float = 18f,
    val ttsSpeechRate: Float = 0.95f,
    val preferAmericanEnglish: Boolean = true,
    val notificationsEnabled: Boolean = true,
    val quietHoursEnabled: Boolean = true,
    val quietHoursStartHour: Int = 22,
    val quietHoursEndHour: Int = 7,
    val lastNotifiedWordId: Long = -1L,
    val lastReviewCompletedDate: String = "",
    // On-device whisper.cpp settings (no external transcription backend!)
    val selectedModelId: String = ModelRegistry.DEFAULT_MODEL_ID,
    val transcriptionLanguage: String = "en",
    val transcriptionAutoDetect: Boolean = false,
    val transcriptionThreads: Int = defaultRecommendedThreads(),
    val balancedMode: Boolean = true,
    val allowMobileDataModelDownloads: Boolean = false,
    // Vocabulary-first rebuild settings (2026-12-28)
    val geminiApiKey: String = "",
    val newWordsPerDay: Int = 10,
    val notificationHour: Int = 9,
    val notificationMinute: Int = 0,
    val articleTopics: String = "Technology, Movies, Cooking, Daily life, Science, Travel",
    val englishLevel: String = "Intermediate",
    // Voice quality (2026-12-28): pitch, chosen device voice, optional AI voice
    val ttsPitch: Float = 1.0f,
    val ttsVoiceName: String = "",
    val aiVoiceEnabled: Boolean = false,
    val aiVoiceName: String = "Kore",
    /** Transcript sync calibration: + = highlight later, - = earlier. */
    val transcriptSyncOffsetMs: Int = 0
)

fun defaultRecommendedThreads(): Int {
    val cores = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)
    return (cores / 2).coerceIn(2, 4)
}

class PreferencesStore(private val context: Context) {

    private object Keys {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val DAILY_GOAL = intPreferencesKey("daily_review_goal")
        val READING_FONT_SIZE = floatPreferencesKey("reading_font_size_sp")
        val TTS_RATE = floatPreferencesKey("tts_speech_rate")
        val PREFER_US_ENGLISH = booleanPreferencesKey("prefer_us_english")
        val NOTIFICATIONS_ENABLED = booleanPreferencesKey("notifications_enabled")
        val QUIET_ENABLED = booleanPreferencesKey("quiet_hours_enabled")
        val QUIET_START = intPreferencesKey("quiet_hours_start")
        val QUIET_END = intPreferencesKey("quiet_hours_end")
        val LAST_NOTIFIED_WORD = longPreferencesKey("last_notified_word_id")
        val LAST_REVIEW_DATE = stringPreferencesKey("last_review_date")
        val SELECTED_MODEL_ID = stringPreferencesKey("whisper_selected_model_id")
        val TRANSCRIPTION_LANGUAGE = stringPreferencesKey("whisper_language")
        val TRANSCRIPTION_AUTO_DETECT = booleanPreferencesKey("whisper_auto_detect")
        val TRANSCRIPTION_THREADS = intPreferencesKey("whisper_threads")
        val BALANCED_MODE = booleanPreferencesKey("whisper_balanced_mode")
        val ALLOW_MOBILE_DATA_MODELS = booleanPreferencesKey("whisper_allow_mobile_data")
        val GEMINI_API_KEY = stringPreferencesKey("gemini_api_key")
        val NEW_WORDS_PER_DAY = intPreferencesKey("new_words_per_day")
        val NOTIFICATION_HOUR = intPreferencesKey("notification_hour")
        val NOTIFICATION_MINUTE = intPreferencesKey("notification_minute")
        val ARTICLE_TOPICS = stringPreferencesKey("article_topics")
        val ENGLISH_LEVEL = stringPreferencesKey("english_level")
        val TTS_PITCH = floatPreferencesKey("tts_pitch")
        val TTS_VOICE_NAME = stringPreferencesKey("tts_voice_name")
        val AI_VOICE_ENABLED = booleanPreferencesKey("ai_voice_enabled")
        val AI_VOICE_NAME = stringPreferencesKey("ai_voice_name")
        val TRANSCRIPT_SYNC_OFFSET_MS = intPreferencesKey("transcript_sync_offset_ms")
    }

    val settings: Flow<UserSettings> = context.dataStore.data.map { prefs ->
        val rawModelId = prefs[Keys.SELECTED_MODEL_ID]
        val validModelId = if (ModelRegistry.findById(rawModelId) != null) {
            rawModelId!!
        } else {
            ModelRegistry.DEFAULT_MODEL_ID
        }
        UserSettings(
            themeMode = runCatching {
                ThemeMode.valueOf(prefs[Keys.THEME_MODE] ?: ThemeMode.SYSTEM.name)
            }.getOrDefault(ThemeMode.SYSTEM),
            dailyReviewGoal = prefs[Keys.DAILY_GOAL] ?: 15,
            readingFontSizeSp = prefs[Keys.READING_FONT_SIZE] ?: 18f,
            ttsSpeechRate = prefs[Keys.TTS_RATE] ?: 0.95f,
            preferAmericanEnglish = prefs[Keys.PREFER_US_ENGLISH] ?: true,
            notificationsEnabled = prefs[Keys.NOTIFICATIONS_ENABLED] ?: true,
            quietHoursEnabled = prefs[Keys.QUIET_ENABLED] ?: true,
            quietHoursStartHour = prefs[Keys.QUIET_START] ?: 22,
            quietHoursEndHour = prefs[Keys.QUIET_END] ?: 7,
            lastNotifiedWordId = prefs[Keys.LAST_NOTIFIED_WORD] ?: -1L,
            lastReviewCompletedDate = prefs[Keys.LAST_REVIEW_DATE] ?: "",
            selectedModelId = validModelId,
            transcriptionLanguage = prefs[Keys.TRANSCRIPTION_LANGUAGE] ?: "en",
            transcriptionAutoDetect = prefs[Keys.TRANSCRIPTION_AUTO_DETECT] ?: false,
            transcriptionThreads = (prefs[Keys.TRANSCRIPTION_THREADS] ?: defaultRecommendedThreads()).coerceIn(1, 8),
            balancedMode = prefs[Keys.BALANCED_MODE] ?: true,
            allowMobileDataModelDownloads = prefs[Keys.ALLOW_MOBILE_DATA_MODELS] ?: false,
            geminiApiKey = prefs[Keys.GEMINI_API_KEY] ?: "",
            newWordsPerDay = (prefs[Keys.NEW_WORDS_PER_DAY] ?: 10).coerceIn(1, 50),
            notificationHour = (prefs[Keys.NOTIFICATION_HOUR] ?: 9).coerceIn(0, 23),
            notificationMinute = (prefs[Keys.NOTIFICATION_MINUTE] ?: 0).coerceIn(0, 59),
            articleTopics = prefs[Keys.ARTICLE_TOPICS]?.takeIf { it.isNotBlank() }
                ?: "Technology, Movies, Cooking, Daily life, Science, Travel",
            englishLevel = prefs[Keys.ENGLISH_LEVEL]?.takeIf { it.isNotBlank() } ?: "Intermediate",
            ttsPitch = (prefs[Keys.TTS_PITCH] ?: 1.0f).coerceIn(0.7f, 1.4f),
            ttsVoiceName = prefs[Keys.TTS_VOICE_NAME] ?: "",
            aiVoiceEnabled = prefs[Keys.AI_VOICE_ENABLED] ?: false,
            aiVoiceName = prefs[Keys.AI_VOICE_NAME]?.takeIf { it.isNotBlank() } ?: "Kore",
            transcriptSyncOffsetMs = (prefs[Keys.TRANSCRIPT_SYNC_OFFSET_MS] ?: 0).coerceIn(-2000, 2000)
        )
    }

    suspend fun getCurrent(): UserSettings = settings.first()

    suspend fun setThemeMode(mode: ThemeMode) {
        context.dataStore.edit { it[Keys.THEME_MODE] = mode.name }
    }

    suspend fun setDailyReviewGoal(goal: Int) {
        context.dataStore.edit { it[Keys.DAILY_GOAL] = goal.coerceIn(5, 100) }
    }

    suspend fun setReadingFontSize(sizeSp: Float) {
        context.dataStore.edit { it[Keys.READING_FONT_SIZE] = sizeSp.coerceIn(14f, 28f) }
    }

    suspend fun setTtsSpeechRate(rate: Float) {
        context.dataStore.edit { it[Keys.TTS_RATE] = rate.coerceIn(0.5f, 1.8f) }
    }

    suspend fun setPreferAmericanEnglish(prefer: Boolean) {
        context.dataStore.edit { it[Keys.PREFER_US_ENGLISH] = prefer }
    }

    suspend fun setNotificationsEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.NOTIFICATIONS_ENABLED] = enabled }
    }

    suspend fun setQuietHours(enabled: Boolean, startHour: Int, endHour: Int) {
        context.dataStore.edit {
            it[Keys.QUIET_ENABLED] = enabled
            it[Keys.QUIET_START] = startHour.coerceIn(0, 23)
            it[Keys.QUIET_END] = endHour.coerceIn(0, 23)
        }
    }

    suspend fun setLastNotifiedWordId(id: Long) {
        context.dataStore.edit { it[Keys.LAST_NOTIFIED_WORD] = id }
    }

    suspend fun setSelectedModelId(modelId: String) {
        if (ModelRegistry.findById(modelId) == null) return
        context.dataStore.edit { it[Keys.SELECTED_MODEL_ID] = modelId }
    }

    suspend fun setTranscriptionLanguage(languageCode: String, autoDetect: Boolean) {
        context.dataStore.edit {
            it[Keys.TRANSCRIPTION_LANGUAGE] = languageCode.ifBlank { "en" }
            it[Keys.TRANSCRIPTION_AUTO_DETECT] = autoDetect
        }
    }

    suspend fun setTranscriptionThreads(threads: Int) {
        context.dataStore.edit { it[Keys.TRANSCRIPTION_THREADS] = threads.coerceIn(1, 8) }
    }

    suspend fun setBalancedMode(enabled: Boolean) {
        context.dataStore.edit {
            it[Keys.BALANCED_MODE] = enabled
            if (enabled) {
                it[Keys.TRANSCRIPTION_THREADS] = defaultRecommendedThreads()
            }
        }
    }

    suspend fun setAllowMobileDataModelDownloads(allow: Boolean) {
        context.dataStore.edit { it[Keys.ALLOW_MOBILE_DATA_MODELS] = allow }
    }

    suspend fun setGeminiApiKey(key: String) {
        context.dataStore.edit { it[Keys.GEMINI_API_KEY] = key.trim() }
    }

    suspend fun setNewWordsPerDay(count: Int) {
        context.dataStore.edit { it[Keys.NEW_WORDS_PER_DAY] = count.coerceIn(1, 50) }
    }

    suspend fun setNotificationTime(hour: Int, minute: Int) {
        context.dataStore.edit {
            it[Keys.NOTIFICATION_HOUR] = hour.coerceIn(0, 23)
            it[Keys.NOTIFICATION_MINUTE] = minute.coerceIn(0, 59)
        }
    }

    suspend fun setArticleTopics(topics: String) {
        context.dataStore.edit { it[Keys.ARTICLE_TOPICS] = topics.trim() }
    }

    suspend fun setTtsPitch(pitch: Float) {
        context.dataStore.edit { it[Keys.TTS_PITCH] = pitch.coerceIn(0.7f, 1.4f) }
    }

    suspend fun setTtsVoiceName(name: String) {
        context.dataStore.edit { it[Keys.TTS_VOICE_NAME] = name }
    }

    suspend fun setAiVoiceEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.AI_VOICE_ENABLED] = enabled }
    }

    suspend fun setAiVoiceName(name: String) {
        context.dataStore.edit { it[Keys.AI_VOICE_NAME] = name.ifBlank { "Kore" } }
    }

    suspend fun setTranscriptSyncOffsetMs(offsetMs: Int) {
        context.dataStore.edit { it[Keys.TRANSCRIPT_SYNC_OFFSET_MS] = offsetMs.coerceIn(-2000, 2000) }
    }

    suspend fun setEnglishLevel(level: String) {
        context.dataStore.edit { it[Keys.ENGLISH_LEVEL] = level.trim().ifBlank { "Intermediate" } }
    }
}
