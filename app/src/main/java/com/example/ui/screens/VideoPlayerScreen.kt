package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.AudioPlaybackState
import com.example.core.AudioPlayerController
import com.example.core.SubtitleParser
import com.example.core.TimingSource
import com.example.core.TranscriptSyncEngine
import com.example.core.YouTubePlayerState
import com.example.data.local.LearningMaterialEntity
import com.example.data.local.SubtitleCueWithWords
import com.example.ui.components.ClickableSentenceText
import com.example.ui.components.YouTubeEmbedPlayer
import com.example.ui.components.rememberYouTubePlayerController
import com.example.ui.theme.MonoFontFamily
import com.example.ui.viewmodel.TranscriptStatusState
import kotlinx.coroutines.delay

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VideoPlayerScreen(
    material: LearningMaterialEntity?,
    cues: List<SubtitleCueWithWords>,
    savedWords: Set<String>,
    audioPlayer: AudioPlayerController,
    audioState: AudioPlaybackState,
    transcriptStatus: TranscriptStatusState,
    backendConfigured: Boolean,
    onWordClick: (word: String, sentence: String) -> Unit,
    onRegisterResumeCallback: (() -> Unit) -> Unit,
    onImportSubtitleUri: (Uri) -> Unit,
    onAttachManualTranscript: (String) -> Unit,
    onRequestBackendTranscript: (LearningMaterialEntity) -> Unit,
    onClearTranscriptStatus: () -> Unit,
    onOpenSettings: () -> Unit,
    onSaveProgress: (sentenceIndex: Int, total: Int, positionMs: Long) -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val isAudioMode = material?.contentType?.equals("AUDIO", ignoreCase = true) == true
    val rawVideoId = material?.youtubeVideoId
    val fallbackVideoId = remember(material?.sourceRef) {
        material?.sourceRef?.let { SubtitleParser.extractYouTubeVideoId(it) }
    }
    val videoId = rawVideoId?.takeIf { it.isNotBlank() } ?: fallbackVideoId
    val hasInvalidYouTubeUrl = material?.contentType.equals("YOUTUBE", ignoreCase = true) &&
        videoId == null && !material?.sourceRef.isNullOrBlank()

    val ytController = rememberYouTubePlayerController(videoId.orEmpty())
    var ytState by remember(videoId) { mutableStateOf<YouTubePlayerState>(YouTubePlayerState.Idle) }
    var audioWasPlayingBeforePopup by remember { mutableStateOf(false) }

    var currentPosMs by remember(material?.id) { mutableLongStateOf(0L) }
    var playbackSpeed by remember { mutableFloatStateOf(1.0f) }
    var transcriptQuery by remember { mutableStateOf("") }
    var showManualDialog by remember { mutableStateOf(false) }

    val subtitlePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) onImportSubtitleUri(uri)
    }

    val listState = rememberLazyListState()

    val timingMode = remember(cues) { TranscriptSyncEngine.summarizeTimingMode(cues) }

    // Load local audio if contentType is AUDIO
    LaunchedEffect(material?.id, isAudioMode) {
        val sourceRef = material?.sourceRef
        if (isAudioMode && !sourceRef.isNullOrBlank()) {
            audioPlayer.load(sourceRef)
        }
    }

    // Poll audio position for timestamp-synchronized subtitles
    LaunchedEffect(isAudioMode, audioState.isPlaying) {
        while (isAudioMode && audioState.isPlaying) {
            currentPosMs = audioPlayer.pollPosition()
            delay(250L)
        }
    }

    // Register resume handler so closing WordPopupSheet genuinely resumes from the paused position
    DisposableEffect(isAudioMode, ytController, audioPlayer) {
        onRegisterResumeCallback {
            if (isAudioMode) {
                if (audioWasPlayingBeforePopup) {
                    audioWasPlayingBeforePopup = false
                    audioPlayer.play()
                }
            } else {
                ytController.resumeAfterWordPopup()
            }
        }
        onDispose {
            onRegisterResumeCallback {}
            if (isAudioMode) audioPlayer.pause()
            onClearTranscriptStatus()
        }
    }

    fun pauseForWordPopup() {
        if (isAudioMode) {
            audioWasPlayingBeforePopup = audioState.isPlaying
            if (audioState.isPlaying) audioPlayer.pause()
        } else {
            ytController.pauseForWordPopup()
        }
    }

    fun seekMedia(ms: Long) {
        if (ms < 0L) return
        currentPosMs = ms
        if (isAudioMode) audioPlayer.seekTo(ms)
        else ytController.seekTo(ms)
    }

    fun setMediaSpeed(speed: Float) {
        playbackSpeed = speed
        if (isAudioMode) audioPlayer.setSpeed(speed)
        else ytController.setPlaybackRate(speed)
    }

    // Genuine cue-level and word-level synchronization (NO fake word estimation)
    val activeCueIndex = remember(cues, currentPosMs) {
        TranscriptSyncEngine.findActiveCueIndex(cues, currentPosMs)
    }

    val activeWordIndex = remember(cues, activeCueIndex, currentPosMs) {
        TranscriptSyncEngine.findActiveWordIndex(cues.getOrNull(activeCueIndex), currentPosMs)
    }

    val indexedFilteredCues = remember(cues, transcriptQuery) {
        val all = cues.mapIndexed { idx, item -> idx to item }
        if (transcriptQuery.isBlank()) all
        else all.filter { (_, item) -> item.cue.text.contains(transcriptQuery, ignoreCase = true) }
    }

    LaunchedEffect(activeCueIndex, transcriptQuery) {
        if (activeCueIndex >= 0 && transcriptQuery.isBlank() && activeCueIndex < cues.size) {
            listState.animateScrollToItem(activeCueIndex)
            material?.id?.let { id ->
                onSaveProgress(activeCueIndex, cues.size, currentPosMs)
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            material?.title ?: "Video & Transcript",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.titleMedium
                        )
                        val modeLabel = when {
                            cues.isEmpty() -> "No transcript"
                            timingMode == TimingSource.WORD -> "Word sync"
                            timingMode == TimingSource.SENTENCE -> "Sentence sync"
                            else -> "Untimed text"
                        }
                        Text(
                            "${material?.contentType ?: "MEDIA"} · ${SubtitleParser.formatTimestamp(currentPosMs)} · $modeLabel",
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = MonoFontFamily,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    if (!videoId.isNullOrBlank()) {
                        IconButton(
                            onClick = {
                                val url = Uri.parse(SubtitleParser.normalizeYouTubeWatchUrl(videoId))
                                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, url)) }
                            },
                            modifier = Modifier.testTag("video_open_youtube_action")
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = "Open in YouTube")
                        }
                    }
                    IconButton(
                        onClick = {
                            subtitlePicker.launch(arrayOf("text/plain", "text/vtt", "application/x-subrip", "*/*"))
                        },
                        modifier = Modifier.testTag("video_import_subtitles_action")
                    ) {
                        Icon(Icons.Rounded.UploadFile, contentDescription = "Import SRT or VTT subtitles")
                    }
                    IconButton(
                        onClick = { showManualDialog = true },
                        modifier = Modifier.testTag("video_paste_transcript_action")
                    ) {
                        Icon(Icons.Rounded.EditNote, contentDescription = "Paste transcript manually")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface)
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .padding(padding)
        ) {
            // Top Player Surface (Official YouTube IFrame Embed OR Media3 Local Audio Player)
            when {
                isAudioMode -> {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(Icons.Rounded.AudioFile, null, tint = MaterialTheme.colorScheme.primary)
                                Text(
                                    text = material.title,
                                    style = MaterialTheme.typography.titleMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Button(
                                    onClick = {
                                        if (audioState.isPlaying) audioPlayer.pause() else audioPlayer.play()
                                    },
                                    modifier = Modifier.testTag("audio_play_pause_button")
                                ) {
                                    Icon(
                                        if (audioState.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                        contentDescription = if (audioState.isPlaying) "Pause audio" else "Play audio"
                                    )
                                }
                            }
                            if (audioState.durationMs > 0) {
                                Slider(
                                    value = currentPosMs.toFloat().coerceIn(0f, audioState.durationMs.toFloat()),
                                    onValueChange = { seekMedia(it.toLong()) },
                                    valueRange = 0f..audioState.durationMs.toFloat()
                                )
                            }
                            audioState.error?.let {
                                Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
                !videoId.isNullOrBlank() -> {
                    YouTubeEmbedPlayer(
                        videoId = videoId,
                        controller = ytController,
                        onTimeUpdateMs = { ms -> currentPosMs = ms },
                        onStateChange = { state -> ytState = state },
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(16f / 9f)
                    )
                }
                hasInvalidYouTubeUrl -> {
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(18.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(Icons.Rounded.ErrorOutline, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                            Text("Invalid YouTube URL", style = MaterialTheme.typography.titleMedium)
                            Text(
                                "This item does not contain a valid YouTube video ID. Add a valid watch, youtu.be, shorts, embed, or live link from Library.",
                                style = MaterialTheme.typography.bodySmall,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }
                else -> {
                    Surface(
                        color = Color(0xFF0E2932),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(132.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(20.dp)) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Icon(Icons.Rounded.Subtitles, null, tint = Color(0xFFF3B85D), modifier = Modifier.size(30.dp))
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    text = "Transcript Study Mode",
                                    color = Color.White,
                                    style = MaterialTheme.typography.titleMedium
                                )
                                Text(
                                    text = "Share or add a YouTube URL to play alongside synced subtitles.",
                                    color = Color.White.copy(alpha = 0.78f),
                                    style = MaterialTheme.typography.bodySmall,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    }
                }
            }

            // Inline transcript import / transcription status banner
            TranscriptStatusBanner(
                status = transcriptStatus,
                onDismiss = onClearTranscriptStatus,
                onOpenSettings = onOpenSettings
            )

            // Playback Speed Bar + Timing Accuracy Notice + Transcript Search
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceContainerLow)
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text("Speed", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        listOf(0.75f, 1.0f, 1.25f, 1.5f).forEach { spd ->
                            FilterChip(
                                selected = kotlin.math.abs(playbackSpeed - spd) < 0.05f,
                                onClick = { setMediaSpeed(spd) },
                                label = { Text("${spd}x", style = MaterialTheme.typography.labelMedium) }
                            )
                        }
                    }
                }

                if (cues.isNotEmpty()) {
                    val timingCaption = when (timingMode) {
                        TimingSource.WORD -> "Word-level timestamps active — current sentence and spoken word highlight automatically."
                        TimingSource.SENTENCE -> "Sentence-level timestamps only — active sentence highlights without simulated word timing."
                        TimingSource.UNTIMED -> "Untimed text — import SRT/VTT or run WhisperX alignment for playback synchronization."
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Info,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(15.dp)
                        )
                        Text(
                            text = timingCaption,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                OutlinedTextField(
                    value = transcriptQuery,
                    onValueChange = { transcriptQuery = it },
                    placeholder = { Text("Search transcript...") },
                    leadingIcon = { Icon(Icons.Rounded.Search, null, modifier = Modifier.size(18.dp)) },
                    trailingIcon = {
                        if (transcriptQuery.isNotEmpty()) {
                            IconButton(onClick = { transcriptQuery = "" }) {
                                Icon(Icons.Rounded.Close, contentDescription = "Clear search")
                            }
                        }
                    },
                    singleLine = true,
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("transcript_search_input")
                )
            }

            // Synchronized Transcript List OR Honest Missing Captions Guidance + Recovery Actions
            if (cues.isEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(20.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(
                        Icons.Rounded.Subtitles,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(40.dp)
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "No Captions Attached Yet",
                        style = MaterialTheme.typography.titleLarge,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = material?.statusNote?.ifBlank {
                            "Arbitrary YouTube captions cannot be scraped inside the app. Import an SRT/VTT file, paste the transcript, or connect your own Whisper/WhisperX backend in Settings."
                        } ?: "Import an SRT/VTT subtitle file or paste the transcript text below.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(16.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(
                            onClick = {
                                subtitlePicker.launch(arrayOf("text/plain", "text/vtt", "application/x-subrip", "*/*"))
                            },
                            modifier = Modifier.testTag("empty_import_srt_button")
                        ) {
                            Icon(Icons.Rounded.UploadFile, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Import SRT/VTT")
                        }
                        OutlinedButton(
                            onClick = { showManualDialog = true },
                            modifier = Modifier.testTag("empty_paste_transcript_button")
                        ) {
                            Text("Paste Text")
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    if (material != null) {
                        OutlinedButton(
                            onClick = {
                                if (backendConfigured) onRequestBackendTranscript(material)
                                else onOpenSettings()
                            },
                            modifier = Modifier.testTag("empty_transcribe_backend_button")
                        ) {
                            Icon(
                                if (backendConfigured) Icons.Rounded.AutoAwesome else Icons.Rounded.Settings,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                if (backendConfigured) "Transcribe via Backend"
                                else "Configure Transcription Backend"
                            )
                        }
                    }
                }
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("transcript_list"),
                    contentPadding = PaddingValues(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(indexedFilteredCues, key = { (_, item) -> item.cue.id.takeIf { it != 0L } ?: item.cue.orderIndex.toLong() }) { (origIdx, cueWithWords) ->
                        val cue = cueWithWords.cue
                        val isTimed = cue.timingSource != TimingSource.UNTIMED.name && cue.startMs >= 0L
                        val isCurrent = isTimed && origIdx == activeCueIndex
                        val cueHasRealWords = cue.timingSource == TimingSource.WORD.name && cueWithWords.words.isNotEmpty()
                        Surface(
                            color = if (isCurrent) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
                            else MaterialTheme.colorScheme.surfaceContainerLowest,
                            shape = MaterialTheme.shapes.medium,
                            border = BorderStroke(
                                width = if (isCurrent) 1.5.dp else 1.dp,
                                color = if (isCurrent) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.outlineVariant
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(MaterialTheme.shapes.medium)
                                .then(
                                    if (isTimed) Modifier.clickable { seekMedia(cue.startMs) }
                                    else Modifier
                                )
                                .testTag("transcript_cue_${origIdx}")
                        ) {
                            Column(modifier = Modifier.padding(14.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = if (isTimed) SubtitleParser.formatTimestamp(cue.startMs) else "Untimed",
                                        fontFamily = MonoFontFamily,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (isCurrent) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        if (cueHasRealWords) {
                                            Text(
                                                text = "Word timing",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.tertiary
                                            )
                                        }
                                        if (isCurrent) {
                                            Text(
                                                text = if (ytState is YouTubePlayerState.Paused) "Paused" else "Now playing",
                                                style = MaterialTheme.typography.labelMedium,
                                                color = MaterialTheme.colorScheme.primary,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                        }
                                    }
                                }
                                Spacer(Modifier.height(6.dp))
                                ClickableSentenceText(
                                    sentence = cue.text,
                                    fontSizeSp = 16.5f,
                                    savedWords = savedWords,
                                    highlightActive = isCurrent,
                                    // Strictly -1 when cue has no genuine word-level timestamps!
                                    activeWordIndex = if (isCurrent && cueHasRealWords) activeWordIndex else -1,
                                    onWordClick = { rawWord ->
                                        pauseForWordPopup()
                                        onWordClick(rawWord, cue.text)
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showManualDialog) {
        var rawText by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showManualDialog = false },
            title = { Text("Attach Transcript or Subtitles") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "SRT and WebVTT provide timestamp sync. WebVTT inline word tags enable word-level highlighting. Plain text is saved honestly as untimed text.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = rawText,
                        onValueChange = { rawText = it },
                        label = { Text("Paste SRT, VTT, or plain text") },
                        minLines = 6,
                        maxLines = 12,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("manual_transcript_input")
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onAttachManualTranscript(rawText)
                        showManualDialog = false
                    },
                    modifier = Modifier.testTag("manual_transcript_attach_button")
                ) { Text("Attach") }
            },
            dismissButton = {
                TextButton(onClick = { showManualDialog = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun TranscriptStatusBanner(
    status: TranscriptStatusState,
    onDismiss: () -> Unit,
    onOpenSettings: () -> Unit
) {
    when (status) {
        TranscriptStatusState.Idle -> Unit
        is TranscriptStatusState.Loading -> {
            Surface(
                color = MaterialTheme.colorScheme.secondaryContainer,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    Text(status.message, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        is TranscriptStatusState.Info -> {
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(start = 14.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(status.message, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
                        status.warnings.forEach { warn ->
                            Text(warn, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Rounded.Close, contentDescription = "Dismiss message", modifier = Modifier.size(18.dp))
                    }
                }
            }
        }
        is TranscriptStatusState.Error -> {
            Surface(
                color = MaterialTheme.colorScheme.errorContainer,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("transcript_error_banner")
            ) {
                Row(
                    modifier = Modifier.padding(start = 14.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Rounded.ErrorOutline, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(status.message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onErrorContainer)
                        if (status.showSettingsAction) {
                            TextButton(
                                onClick = onOpenSettings,
                                contentPadding = PaddingValues(0.dp)
                            ) {
                                Text("Open Settings")
                            }
                        }
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Rounded.Close, contentDescription = "Dismiss error", modifier = Modifier.size(18.dp))
                    }
                }
            }
        }
    }
}
