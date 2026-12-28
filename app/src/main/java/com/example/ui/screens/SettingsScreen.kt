package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.OfflinePin
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.ui.text.input.PasswordVisualTransformation
import com.example.core.ThemeMode
import com.example.core.TranscriptionEngine
import com.example.core.TtsState
import com.example.core.UserSettings
import com.example.data.local.NotificationScheduleEntity
import com.example.ui.theme.MonoFontFamily
import com.example.ui.viewmodel.BackendTestState

@Composable
fun SettingsScreen(
    settings: UserSettings,
    ttsState: TtsState,
    schedules: List<NotificationScheduleEntity>,
    onThemeChange: (ThemeMode) -> Unit,
    onDailyGoalChange: (Int) -> Unit,
    onTtsRateChange: (Float) -> Unit,
    onPreferUsChange: (Boolean) -> Unit,
    onNotificationsEnabledChange: (Boolean) -> Unit,
    onQuietHoursChange: (Boolean, Int, Int) -> Unit,
    onAddSchedule: (label: String, hour: Int, minute: Int) -> Unit,
    onToggleSchedule: (NotificationScheduleEntity, Boolean) -> Unit,
    onDeleteSchedule: (NotificationScheduleEntity) -> Unit,
    onTestNotification: () -> Unit,
    onTestVoice: () -> Unit,
    backendTestState: BackendTestState = BackendTestState.Idle,
    onSaveTranscriptionConfig: (url: String, engineId: String, token: String) -> Unit = { _, _, _ -> },
    onTestTranscriptionBackend: (url: String, token: String) -> Unit = { _, _ -> },
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var showAddReminder by remember { mutableStateOf(false) }

    val notifPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) onTestNotification()
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Column {
                Text("Settings", style = MaterialTheme.typography.displayMedium)
                Text(
                    "Personalize your theme, voice, daily goal, and offline reminders.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // Theme
        item {
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                shape = MaterialTheme.shapes.large,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Appearance", style = MaterialTheme.typography.titleMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ThemeMode.entries.forEach { mode ->
                            FilterChip(
                                selected = settings.themeMode == mode,
                                onClick = { onThemeChange(mode) },
                                label = { Text(mode.label) }
                            )
                        }
                    }
                }
            }
        }

        // Daily Goal & Learning
        item {
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                shape = MaterialTheme.shapes.large,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Daily Review Goal", style = MaterialTheme.typography.titleMedium)
                        Text("${settings.dailyReviewGoal} words", fontFamily = MonoFontFamily, color = MaterialTheme.colorScheme.primary)
                    }
                    Slider(
                        value = settings.dailyReviewGoal.toFloat(),
                        onValueChange = { onDailyGoalChange(it.toInt()) },
                        valueRange = 5f..60f,
                        steps = 10
                    )
                }
            }
        }

        // Voice / TTS Settings
        item {
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                shape = MaterialTheme.shapes.large,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Rounded.RecordVoiceOver, null, tint = MaterialTheme.colorScheme.primary)
                        Text("Speech & Pronunciation (TTS)", style = MaterialTheme.typography.titleMedium)
                    }
                    Text(
                        "${ttsState.activeVoiceName}\n${ttsState.statusMessage}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Prefer American English (en-US)", style = MaterialTheme.typography.bodyMedium)
                        Switch(checked = settings.preferAmericanEnglish, onCheckedChange = onPreferUsChange)
                    }
                    Text("Default speed: %.2fx".format(settings.ttsSpeechRate), style = MaterialTheme.typography.bodySmall)
                    Slider(
                        value = settings.ttsSpeechRate,
                        onValueChange = onTtsRateChange,
                        valueRange = 0.6f..1.5f
                    )
                    OutlinedButton(onClick = onTestVoice) {
                        Text("Test American English Voice")
                    }
                }
            }
        }

        // Smart Local Notifications
        item {
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                shape = MaterialTheme.shapes.large,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Rounded.NotificationsActive, null, tint = MaterialTheme.colorScheme.primary)
                            Text("Smart Offline Reminders", style = MaterialTheme.typography.titleMedium)
                        }
                        Switch(
                            checked = settings.notificationsEnabled,
                            onCheckedChange = onNotificationsEnabledChange
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "Quiet hours (${"%02d".format(settings.quietHoursStartHour)}:00 – ${"%02d".format(settings.quietHoursEndHour)}:00)",
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Switch(
                            checked = settings.quietHoursEnabled,
                            onCheckedChange = { onQuietHoursChange(it, settings.quietHoursStartHour, settings.quietHoursEndHour) }
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { showAddReminder = true },
                            modifier = Modifier.testTag("settings_add_reminder_button")
                        ) {
                            Icon(Icons.Rounded.Add, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Add Time")
                        }
                        OutlinedButton(
                            onClick = {
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                    ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                                ) {
                                    notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                } else {
                                    onTestNotification()
                                }
                            },
                            modifier = Modifier.testTag("settings_test_notification_button")
                        ) {
                            Text("Send Test")
                        }
                    }
                }
            }
        }

        items(schedules, key = { it.id }) { schedule ->
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            "%02d:%02d".format(schedule.hour, schedule.minute),
                            fontFamily = MonoFontFamily,
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(schedule.label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Switch(
                            checked = schedule.isEnabled,
                            onCheckedChange = { onToggleSchedule(schedule, it) }
                        )
                        IconButton(onClick = { onDeleteSchedule(schedule) }) {
                            Icon(Icons.Rounded.Delete, contentDescription = "Delete reminder")
                        }
                    }
                }
            }
        }

        // Optional Self-Hosted Transcription Backend (Whisper / faster-whisper / WhisperX)
        item {
            var backendUrl by remember(settings.transcriptionBackendUrl) { mutableStateOf(settings.transcriptionBackendUrl) }
            var selectedEngine by remember(settings.transcriptionEngine) { mutableStateOf(settings.transcriptionEngine) }
            var bearerToken by remember(settings.transcriptionBearerToken) { mutableStateOf(settings.transcriptionBearerToken) }

            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                shape = MaterialTheme.shapes.large,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Rounded.Subtitles, null, tint = MaterialTheme.colorScheme.primary)
                        Text("Transcription Backend (Optional)", style = MaterialTheme.typography.titleMedium)
                    }
                    Text(
                        if (settings.transcriptionBackendUrl.isBlank()) {
                            "Not configured. FluentPath uses local SRT/VTT subtitle import and pasted transcripts by default. To enable automated audio transcription or WhisperX word-level alignment, connect your own HTTPS backend (see docs/TRANSCRIPTION_BACKEND.md)."
                        } else {
                            "Connected to your configured HTTPS backend. Authorized captions and audio uploads use this endpoint only."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = backendUrl,
                        onValueChange = { backendUrl = it },
                        label = { Text("Backend HTTPS URL") },
                        placeholder = { Text("https://whisper.yourdomain.com") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("settings_transcription_url_input")
                    )
                    OutlinedTextField(
                        value = bearerToken,
                        onValueChange = { bearerToken = it },
                        label = { Text("Optional access token (stored locally)") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("settings_transcription_token_input")
                    )
                    Text("Preferred engine", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        TranscriptionEngine.entries.forEach { eng ->
                            FilterChip(
                                selected = selectedEngine == eng.id,
                                onClick = { selectedEngine = eng.id },
                                label = { Text(eng.id, style = MaterialTheme.typography.labelSmall) }
                            )
                        }
                    }
                    when (backendTestState) {
                        BackendTestState.Idle -> Unit
                        BackendTestState.Checking -> {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                Text("Checking backend health...", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                        is BackendTestState.Online -> {
                            Text(
                                "Online — engine: ${backendTestState.engine} (word alignment: ${if (backendTestState.wordAlignmentAvailable) "available" else "unavailable"})",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.tertiary
                            )
                        }
                        is BackendTestState.Error -> {
                            Text(
                                backendTestState.message,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { onSaveTranscriptionConfig(backendUrl, selectedEngine, bearerToken) },
                            modifier = Modifier.testTag("settings_save_transcription_button")
                        ) {
                            Text("Save")
                        }
                        OutlinedButton(
                            onClick = { onTestTranscriptionBackend(backendUrl, bearerToken) },
                            enabled = backendUrl.isNotBlank(),
                            modifier = Modifier.testTag("settings_test_transcription_button")
                        ) {
                            Text("Test Connection")
                        }
                    }
                }
            }
        }

        // Offline & AI Transparency Card
        item {
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                shape = MaterialTheme.shapes.large,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Rounded.OfflinePin, null, tint = MaterialTheme.colorScheme.tertiary)
                        Text("Offline-First & AI Architecture", style = MaterialTheme.typography.titleMedium)
                    }
                    Text(
                        "All vocabulary, learning materials, subtitles, FSRS review history, analytics, TTS (when US English voice pack is installed), and local reminders operate 100% offline without login.\n\nOptional Gemini AI features use Firebase AI Logic with App Check attestation (no API key hardcoded in this app) and cache valid responses locally.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }

    if (showAddReminder) {
        var label by remember { mutableStateOf("Evening Practice") }
        var hour by remember { mutableIntStateOf(20) }
        var minute by remember { mutableIntStateOf(0) }
        AlertDialog(
            onDismissRequest = { showAddReminder = false },
            title = { Text("New Daily Reminder") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = label,
                        onValueChange = { label = it },
                        label = { Text("Label") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text("Time: %02d:%02d".format(hour, minute), fontFamily = MonoFontFamily)
                    Text("Hour", style = MaterialTheme.typography.labelMedium)
                    Slider(value = hour.toFloat(), onValueChange = { hour = it.toInt() }, valueRange = 0f..23f)
                    Text("Minute", style = MaterialTheme.typography.labelMedium)
                    Slider(value = minute.toFloat(), onValueChange = { minute = it.toInt() }, valueRange = 0f..59f)
                }
            },
            confirmButton = {
                Button(onClick = {
                    onAddSchedule(label, hour, minute)
                    showAddReminder = false
                }) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { showAddReminder = false }) { Text("Cancel") }
            }
        )
    }
}
