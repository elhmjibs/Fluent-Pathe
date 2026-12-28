package com.example.core

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.MainActivity
import com.example.R
import com.example.data.local.FluentPathDatabase
import java.util.Calendar
import java.util.concurrent.TimeUnit

object NotificationScheduler {
    const val CHANNEL_ID = "fluentpath_daily_vocab"
    private const val WORK_PREFIX = "fluentpath_reminder_"

    fun createNotificationChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                context.getString(R.string.notification_channel_name),
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = context.getString(R.string.notification_channel_desc)
            }
            val manager = context.getSystemService(NotificationManager::class.java)
            manager?.createNotificationChannel(channel)
        }
    }

    fun computeDelayMs(hour: Int, minute: Int, nowMs: Long = System.currentTimeMillis()): Long {
        val now = Calendar.getInstance().apply { timeInMillis = nowMs }
        val target = Calendar.getInstance().apply {
            timeInMillis = nowMs
            set(Calendar.HOUR_OF_DAY, hour.coerceIn(0, 23))
            set(Calendar.MINUTE, minute.coerceIn(0, 59))
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            if (timeInMillis <= now.timeInMillis + 1_000L) {
                add(Calendar.DAY_OF_YEAR, 1)
            }
        }
        return (target.timeInMillis - now.timeInMillis).coerceAtLeast(1_000L)
    }

    fun isInQuietHours(
        currentHour: Int,
        enabled: Boolean,
        startHour: Int,
        endHour: Int
    ): Boolean {
        if (!enabled) return false
        return if (startHour <= endHour) {
            currentHour in startHour until endHour
        } else {
            currentHour >= startHour || currentHour < endHour
        }
    }

    fun scheduleReminder(context: Context, scheduleId: Long, hour: Int, minute: Int) {
        val delayMs = computeDelayMs(hour, minute)
        val data = androidx.work.workDataOf(
            "schedule_id" to scheduleId,
            "hour" to hour,
            "minute" to minute
        )
        val request = OneTimeWorkRequestBuilder<DailyWordReminderWorker>()
            .setInitialDelay(delayMs, TimeUnit.MILLISECONDS)
            .setInputData(data)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(
            "$WORK_PREFIX$scheduleId",
            ExistingWorkPolicy.REPLACE,
            request
        )
    }

    fun cancelReminder(context: Context, scheduleId: Long) {
        WorkManager.getInstance(context).cancelUniqueWork("$WORK_PREFIX$scheduleId")
    }

    suspend fun rescheduleAll(context: Context) {
        val db = FluentPathDatabase.getInstance(context)
        val prefs = PreferencesStore(context).getCurrent()
        val schedules = db.notificationScheduleDao().getEnabled()
        if (!prefs.notificationsEnabled) {
            schedules.forEach { cancelReminder(context, it.id) }
            return
        }
        schedules.forEach { schedule ->
            scheduleReminder(context, schedule.id, schedule.hour, schedule.minute)
        }
    }

    suspend fun sendWordNotificationNow(context: Context, forceIgnoreQuietHours: Boolean = false): Boolean {
        createNotificationChannel(context)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return false
        }

        val prefsStore = PreferencesStore(context)
        val prefs = prefsStore.getCurrent()
        val currentHour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        if (!forceIgnoreQuietHours &&
            isInQuietHours(currentHour, prefs.quietHoursEnabled, prefs.quietHoursStartHour, prefs.quietHoursEndHour)
        ) {
            return false
        }

        val db = FluentPathDatabase.getInstance(context)
        val now = System.currentTimeMillis()
        val allWords = db.vocabDao().getAll()
        if (allWords.isEmpty()) return false
        val dueWords = ReviewQueueLogic.notificationWords(allWords, now, limit = 5)
        val dueCount = ReviewQueueLogic.dueCount(allWords, now)
        val pool = if (dueWords.isNotEmpty()) dueWords else allWords
        val candidate = pool.firstOrNull { it.id != prefs.lastNotifiedWordId } ?: pool.first()
        prefsStore.setLastNotifiedWordId(candidate.id)

        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra("navigate_to", "review")
        }
        val pending = PendingIntent.getActivity(
            context,
            candidate.id.toInt(),
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val bodyText = buildString {
            if (dueCount > 0) {
                append("$dueCount word(s) are ready to practice today.")
                val names = dueWords.joinToString(", ") { it.term }
                if (names.isNotBlank()) append("\nFocus on: $names")
            } else {
                append("No words are due. A quick review keeps them strong.")
            }
            append("\nWord of the moment: ${candidate.term}")
            if (candidate.englishDefinition.isNotBlank()) {
                append("\n${candidate.englishDefinition}")
            }
            if (candidate.arabicTranslation.isNotBlank()) {
                append("\n${candidate.arabicTranslation}")
            }
            append("\nTap to start today's review.")
        }

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification_book)
            .setContentTitle(if (dueCount > 0) "$dueCount words to practice today" else "Daily English Practice")
            .setContentText("${candidate.term} — ${candidate.englishDefinition.ifBlank { "Tap to review now" }}")
            .setStyle(NotificationCompat.BigTextStyle().bigText(bodyText))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .setContentIntent(pending)
            .build()

        runCatching {
            NotificationManagerCompat.from(context).notify(candidate.id.toInt().coerceAtLeast(1001), notification)
        }.onFailure { return false }
        return true
    }
}

class DailyWordReminderWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val scheduleId = inputData.getLong("schedule_id", -1L)
        val hour = inputData.getInt("hour", 9)
        val minute = inputData.getInt("minute", 0)

        val prefs = PreferencesStore(applicationContext).getCurrent()
        if (prefs.notificationsEnabled) {
            NotificationScheduler.sendWordNotificationNow(applicationContext, forceIgnoreQuietHours = false)
            if (scheduleId > 0) {
                NotificationScheduler.scheduleReminder(applicationContext, scheduleId, hour, minute)
            }
        }
        return Result.success()
    }
}
