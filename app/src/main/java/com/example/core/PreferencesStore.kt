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
    val transcriptionBackendUrl: String = "",
    val transcriptionEngine: String = TranscriptionEngine.WHISPERX.id,
    val transcriptionBearerToken: String = ""
)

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
        val TRANSCRIPTION_BACKEND_URL = stringPreferencesKey("transcription_backend_url")
        val TRANSCRIPTION_ENGINE = stringPreferencesKey("transcription_engine")
        val TRANSCRIPTION_TOKEN = stringPreferencesKey("transcription_bearer_token")
    }

    val settings: Flow<UserSettings> = context.dataStore.data.map { prefs ->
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
            transcriptionBackendUrl = prefs[Keys.TRANSCRIPTION_BACKEND_URL] ?: "",
            transcriptionEngine = prefs[Keys.TRANSCRIPTION_ENGINE] ?: TranscriptionEngine.WHISPERX.id,
            transcriptionBearerToken = prefs[Keys.TRANSCRIPTION_TOKEN] ?: ""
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

    suspend fun setTranscriptionConfig(url: String, engineId: String, bearerToken: String) {
        context.dataStore.edit {
            it[Keys.TRANSCRIPTION_BACKEND_URL] = url.trim()
            it[Keys.TRANSCRIPTION_ENGINE] = engineId
            it[Keys.TRANSCRIPTION_TOKEN] = bearerToken.trim()
        }
    }
}
