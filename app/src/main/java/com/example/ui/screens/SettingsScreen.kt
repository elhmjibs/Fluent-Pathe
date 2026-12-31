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
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.OfflinePin
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.core.ThemeMode
import com.example.core.TtsState
import com.example.core.UserSettings
import com.example.core.transcription.ModelRegistry
import com.example.core.transcription.ModelState
import com.example.core.transcription.ModelStatusInfo
import com.example.core.transcription.SupportedLanguages
import com.example.data.local.NotificationScheduleEntity
import com.example.ui.theme.MonoFontFamily

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    settings: UserSettings,
    ttsState: TtsState,
    schedules: List<NotificationScheduleEntity>,
    modelStatuses: Map<String, ModelStatusInfo>,
    availableStorageBytes: Long,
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
    onSelectModel: (String) -> Unit,
    onDownloadModel: (String) -> Unit,
    onCancelModelDownload: (String) -> Unit,
    onDeleteModel: (String) -> Unit,
    onVerifyModel: (String) -> Unit,
    onLanguageChange: (code: String, autoDetect: Boolean) -> Unit,
    onThreadsChange: (Int) -> Unit,
    onBalancedModeChange: (Boolean) -> Unit,
    onAllowMobileDataChange: (Boolean) -> Unit,
    onGeminiKeyChange: (String) -> Unit = {},
    onNewWordsPerDayChange: (Int) -> Unit = {},
    onNotificationTimeChange: (Int, Int) -> Unit = { _, _ -> },
    onArticleTopicsChange: (String) -> Unit = {},
    onEnglishLevelChange: (String) -> Unit = {},
    onTtsPitchChange: (Float) -> Unit = {},
    onTtsVoiceChange: (String) -> Unit = {},
    onAiVoiceEnabledChange: (Boolean) -> Unit = {},
    onAiVoiceNameChange: (String) -> Unit = {},
    onTranscriptSyncOffsetChange: (Int) -> Unit = {},
    onOpenMemory: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var showAddReminder by remember { mutableStateOf(false) }
    var deleteConfirmModelId by remember { mutableStateOf<String?>(null) }

    val selectedSpec = remember(settings.selectedModelId) {
        ModelRegistry.findById(settings.selectedModelId) ?: ModelRegistry.defaultModel()
    }
    val installedTotalMb = remember(modelStatuses) {
        modelStatuses.values
            .filter { it.state == ModelState.INSTALLED }
            .sumOf { it.spec.expectedSizeBytes } / (1024.0 * 1024.0)
    }
    val freeStorageGb = availableStorageBytes / (1024.0 * 1024.0 * 1024.0)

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
                    "Your vocabulary system: daily article, review, reminders, and AI.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // Vocabulary-first: Gemini key, daily article, reminder choices
        item {
            var keyDraft by remember(settings.geminiApiKey) { mutableStateOf(settings.geminiApiKey) }
            var topicsDraft by remember(settings.articleTopics) { mutableStateOf(settings.articleTopics) }
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                shape = MaterialTheme.shapes.large,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Daily article & AI speaking", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Paste a free Gemini API key from aistudio.google.com. It stays on this " +
                            "device and powers your daily article and speaking chat. " +
                            "Without a key, FluentPath uses offline articles.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = keyDraft,
                        onValueChange = { keyDraft = it },
                        label = { Text("Gemini API key (free)") },
                        placeholder = { Text("AIza…") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { onGeminiKeyChange(keyDraft) }) { Text("Save key") }
                        if (settings.geminiApiKey.isNotBlank()) {
                            OutlinedButton(onClick = { keyDraft = ""; onGeminiKeyChange("") }) {
                                Text("Remove key")
                            }
                        }
                    }
                    Text("English level", style = MaterialTheme.typography.titleSmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("Beginner", "Intermediate", "Advanced").forEach { level ->
                            FilterChip(
                                selected = settings.englishLevel == level,
                                onClick = { onEnglishLevelChange(level) },
                                label = { Text(level) }
                            )
                        }
                    }
                    OutlinedTextField(
                        value = topicsDraft,
                        onValueChange = { topicsDraft = it },
                        label = { Text("Article topics (comma separated)") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedButton(onClick = { onArticleTopicsChange(topicsDraft) }) {
                        Text("Save topics")
                    }
                    Text(
                        "New words per day: ${settings.newWordsPerDay}",
                        style = MaterialTheme.typography.titleSmall
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(5, 10, 15, 20).forEach { count ->
                            FilterChip(
                                selected = settings.newWordsPerDay == count,
                                onClick = { onNewWordsPerDayChange(count) },
                                label = { Text("$count") }
                            )
                        }
                    }
                    Text(
                        "Daily vocabulary reminder: %02d:%02d".format(
                            settings.notificationHour, settings.notificationMinute
                        ),
                        style = MaterialTheme.typography.titleSmall
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(7, 9, 12, 18, 20).forEach { hour ->
                            FilterChip(
                                selected = settings.notificationHour == hour &&
                                    settings.notificationMinute == 0,
                                onClick = { onNotificationTimeChange(hour, 0) },
                                label = { Text("%02d:00".format(hour)) }
                            )
                        }
                    }
                    Text(
                        "The reminder lists the words you most need to practice that day.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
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

        // On-Device AI Transcription (whisper.cpp v1.9.6)
        item {
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                shape = MaterialTheme.shapes.large,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Rounded.Memory, null, tint = MaterialTheme.colorScheme.primary)
                        Column(modifier = Modifier.weight(1f)) {
                            Text("On-Device Whisper Transcription", style = MaterialTheme.typography.titleMedium)
                            Text(
                                "whisper.cpp v1.9.6 CPU · 100% local after model download",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column {
                                Text("Models installed", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text("%.1f MB used".format(installedTotalMb), fontFamily = MonoFontFamily, style = MaterialTheme.typography.bodyMedium)
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text("Free storage", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(
                                    if (availableStorageBytes > 0L) "%.2f GB".format(freeStorageGb) else "Checking...",
                                    fontFamily = MonoFontFamily,
                                    style = MaterialTheme.typography.bodyMedium
                                )
                            }
                        }
                    }

                    // Individual model cards
                    ModelRegistry.MODELS.forEach { spec ->
                        val status = modelStatuses[spec.id] ?: ModelStatusInfo(spec, ModelState.NOT_DOWNLOADED)
                        val isSelected = settings.selectedModelId == spec.id
                        ModelCard(
                            status = status,
                            isSelected = isSelected,
                            onSelect = { onSelectModel(spec.id) },
                            onDownload = { onDownloadModel(spec.id) },
                            onCancel = { onCancelModelDownload(spec.id) },
                            onVerify = { onVerifyModel(spec.id) },
                            onRequestDelete = { deleteConfirmModelId = spec.id }
                        )
                    }

                    // Language & Auto-detect
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Transcription Language", style = MaterialTheme.typography.labelLarge)
                        if (!selectedSpec.isMultilingual) {
                            Text(
                                "${selectedSpec.displayName} is English-only. Select Base Multilingual to transcribe Arabic or other languages.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("Auto-detect spoken language", style = MaterialTheme.typography.bodyMedium)
                                Switch(
                                    checked = settings.transcriptionAutoDetect,
                                    onCheckedChange = { onLanguageChange(settings.transcriptionLanguage, it) }
                                )
                            }
                            if (!settings.transcriptionAutoDetect) {
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    SupportedLanguages.ALL.forEach { lang ->
                                        FilterChip(
                                            selected = settings.transcriptionLanguage == lang.code,
                                            onClick = { onLanguageChange(lang.code, false) },
                                            label = { Text(lang.label, style = MaterialTheme.typography.labelSmall) }
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Performance & Download options
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Balanced mode", style = MaterialTheme.typography.bodyMedium)
                            Text(
                                "Recommended CPU thread count for speed without overheating.",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = settings.balancedMode,
                            onCheckedChange = onBalancedModeChange
                        )
                    }
                    if (!settings.balancedMode) {
                        Column {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("CPU threads", style = MaterialTheme.typography.bodyMedium)
                                Text("${settings.transcriptionThreads}", fontFamily = MonoFontFamily)
                            }
                            Slider(
                                value = settings.transcriptionThreads.toFloat(),
                                onValueChange = { onThreadsChange(it.toInt()) },
                                valueRange = 1f..8f,
                                steps = 6
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Allow mobile data for model downloads", style = MaterialTheme.typography.bodyMedium)
                            Text(
                                "Off by default (Wi-Fi only). Does not affect offline transcription.",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = settings.allowMobileDataModelDownloads,
                            onCheckedChange = onAllowMobileDataChange
                        )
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

        // Transcript sync calibration
        item {
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                shape = MaterialTheme.shapes.large,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Video transcript sync", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "If the highlighted word is late, move left (earlier). If it is early, move right (later). You can also adjust with − / + in the video player.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        "Offset: %+.1f s".format(settings.transcriptSyncOffsetMs / 1000f),
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = MonoFontFamily,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Slider(
                        value = settings.transcriptSyncOffsetMs.toFloat(),
                        onValueChange = { onTranscriptSyncOffsetChange((it / 100).toInt() * 100) },
                        valueRange = -2000f..2000f,
                        steps = 39
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { onTranscriptSyncOffsetChange(0) }) { Text("Reset to 0") }
                    }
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
                    Text("Speed: %.2fx".format(settings.ttsSpeechRate), style = MaterialTheme.typography.bodySmall)
                    Slider(
                        value = settings.ttsSpeechRate,
                        onValueChange = onTtsRateChange,
                        valueRange = 0.6f..1.5f
                    )
                    Text("Pitch: %.2f".format(settings.ttsPitch), style = MaterialTheme.typography.bodySmall)
                    Slider(
                        value = settings.ttsPitch,
                        onValueChange = onTtsPitchChange,
                        valueRange = 0.7f..1.4f
                    )
                    if (ttsState.availableVoices.isNotEmpty()) {
                        Text(
                            "Device voice (best first). Tap to choose; Auto picks the most natural installed voice.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(
                                selected = settings.ttsVoiceName.isBlank(),
                                onClick = { onTtsVoiceChange("") },
                                label = { Text("Auto (best)") }
                            )
                            ttsState.availableVoices.take(6).forEach { voiceName ->
                                FilterChip(
                                    selected = settings.ttsVoiceName == voiceName,
                                    onClick = { onTtsVoiceChange(voiceName) },
                                    label = { Text(voiceName.substringAfterLast('-').ifBlank { voiceName }) }
                                )
                            }
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Natural AI voice (Gemini)", style = MaterialTheme.typography.bodyMedium)
                            Text(
                                "Much more human. Uses your free Gemini key above; each sentence is cached after first play. Falls back to the device voice offline or over quota.",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(checked = settings.aiVoiceEnabled, onCheckedChange = onAiVoiceEnabledChange)
                    }
                    if (settings.aiVoiceEnabled) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            com.example.core.GeminiClient.AI_VOICES.forEach { voiceName ->
                                FilterChip(
                                    selected = settings.aiVoiceName == voiceName,
                                    onClick = { onAiVoiceNameChange(voiceName) },
                                    label = { Text(voiceName) }
                                )
                            }
                        }
                    }
                    OutlinedButton(onClick = onTestVoice) {
                        Text("Test Voice")
                    }
                    Text(
                        "Still robotic? Install better voice data: Android Settings → Accessibility → Text-to-speech output → Google Speech Services → Install voice data → English (US). Or turn on the AI voice above.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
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

        // Companion memory (Stage 3): inspect/correct/delete what the app remembers
        item {
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                shape = MaterialTheme.shapes.large,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Learning companion memory", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "See, correct, or delete what FluentPath remembers about your learning. " +
                            "It only remembers your settings, your real practice, and what you tell it.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Button(onClick = onOpenMemory, modifier = Modifier.fillMaxWidth()) {
                        Text("What FluentPath remembers")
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
                        Text("Offline-First & Privacy", style = MaterialTheme.typography.titleMedium)
                    }
                    Text(
                        "Personal audio and video files never leave your device for transcription. Once a Whisper model is downloaded from the official Hugging Face repository and SHA-256 verified, speech recognition works 100% offline.\n\nVocabulary, materials, subtitles, FSRS reviews, analytics, TTS, and reminders all work locally without login. Optional Gemini features (word fetch, daily articles, speaking chat, AI voice) use the free Gemini API with your own key from Settings. No Firebase, no account.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }

    deleteConfirmModelId?.let { id ->
        val spec = ModelRegistry.findById(id)
        AlertDialog(
            onDismissRequest = { deleteConfirmModelId = null },
            title = { Text("Delete Whisper Model?") },
            text = {
                Text("Remove ${spec?.displayName ?: id} (${"%.1f".format(spec?.sizeMb ?: 0.0)} MB) from device storage? Existing transcripts and vocabulary are unaffected.")
            },
            confirmButton = {
                Button(onClick = {
                    onDeleteModel(id)
                    deleteConfirmModelId = null
                }) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { deleteConfirmModelId = null }) { Text("Cancel") }
            }
        )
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

@Composable
private fun ModelCard(
    status: ModelStatusInfo,
    isSelected: Boolean,
    onSelect: () -> Unit,
    onDownload: () -> Unit,
    onCancel: () -> Unit,
    onVerify: () -> Unit,
    onRequestDelete: () -> Unit
) {
    val spec = status.spec
    Surface(
        color = if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.25f)
        else MaterialTheme.colorScheme.surfaceContainerLow,
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(
            width = if (isSelected) 1.5.dp else 1.dp,
            color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("model_card_${spec.id}")
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(spec.displayName, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        if (spec.isDefault) {
                            Text(
                                "Default",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                    Text(
                        "${spec.profile.label} · ${spec.languageSupport} · ${"%.1f".format(spec.sizeMb)} MB · ~${spec.recommendedRamMb} MB RAM",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                when (status.state) {
                    ModelState.INSTALLED ->
                        Icon(Icons.Rounded.CheckCircle, contentDescription = "Installed", tint = MaterialTheme.colorScheme.tertiary, modifier = Modifier.size(20.dp))
                    ModelState.DOWNLOADING, ModelState.VERIFYING ->
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    else -> Unit
                }
            }

            Text(
                spec.recommendedFor,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            if (status.state == ModelState.DOWNLOADING || status.state == ModelState.VERIFYING) {
                LinearProgressIndicator(
                    progress = { status.progressPercent.coerceIn(0, 100) / 100f },
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    if (status.state == ModelState.VERIFYING) "Verifying SHA-256 checksum..."
                    else "Downloading ${status.progressPercent}% (${"%.1f".format(status.downloadedBytes / (1024.0 * 1024.0))} / ${"%.1f".format(spec.sizeMb)} MB)",
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = MonoFontFamily
                )
            }

            status.lastError?.let { err ->
                Text(
                    err,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (status.state == ModelState.ERROR || status.state == ModelState.CORRUPTED) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                when (status.state) {
                    ModelState.INSTALLED -> {
                        FilterChip(
                            selected = isSelected,
                            onClick = onSelect,
                            label = { Text(if (isSelected) "Active" else "Use Model") },
                            modifier = Modifier.testTag("select_model_${spec.id}")
                        )
                        IconButton(
                            onClick = onVerify,
                            modifier = Modifier.testTag("verify_model_${spec.id}")
                        ) {
                            Icon(Icons.Rounded.VerifiedUser, contentDescription = "Verify model checksum")
                        }
                        IconButton(
                            onClick = onRequestDelete,
                            enabled = !status.isInUse,
                            modifier = Modifier.testTag("delete_model_${spec.id}")
                        ) {
                            Icon(Icons.Rounded.Delete, contentDescription = "Delete model")
                        }
                    }
                    ModelState.DOWNLOADING, ModelState.VERIFYING -> {
                        OutlinedButton(
                            onClick = onCancel,
                            modifier = Modifier.testTag("cancel_download_${spec.id}")
                        ) { Text("Pause") }
                    }
                    ModelState.CORRUPTED -> {
                        Button(onClick = onDownload) {
                            Icon(Icons.Rounded.Download, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Re-download")
                        }
                        IconButton(onClick = onRequestDelete) {
                            Icon(Icons.Rounded.Delete, contentDescription = "Delete corrupted model")
                        }
                    }
                    else -> {
                        Button(
                            onClick = onDownload,
                            modifier = Modifier.testTag("download_model_${spec.id}")
                        ) {
                            Icon(Icons.Rounded.Download, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(if (status.downloadedBytes > 0L) "Resume" else "Download")
                        }
                        if (!isSelected) {
                            TextButton(onClick = onSelect) { Text("Set Active") }
                        }
                    }
                }
            }
        }
    }
}
