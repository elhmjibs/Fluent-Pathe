package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import android.view.SurfaceView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.runtime.snapshotFlow
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.viewinterop.AndroidView
import com.example.core.AudioPlaybackState
import com.example.core.AudioPlayerController
import com.example.core.SubtitleParser
import com.example.core.TimingSource
import com.example.core.PositionInterpolator
import com.example.core.TranscriptSyncEngine
import com.example.core.TranscriptTiming
import com.example.core.YouTubePlayerState
import com.example.core.transcription.ModelRegistry
import com.example.core.transcription.ModelState
import com.example.core.transcription.ModelStatusInfo
import com.example.core.transcription.TimingProvenance
import com.example.core.transcription.TranscriptionProgress
import com.example.core.transcription.TranscriptionStage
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
    selectedModelId: String,
    modelStatus: ModelStatusInfo?,
    transcriptionProgress: TranscriptionProgress?,
    onWordClick: (word: String, sentence: String) -> Unit,
    onRegisterResumeCallback: (() -> Unit) -> Unit,
    onImportSubtitleUri: (Uri) -> Unit,
    onAttachManualTranscript: (String) -> Unit,
    onFetchYouTubeTranscript: () -> Unit = {},
    onStartLocalTranscription: (LearningMaterialEntity) -> Unit,
    onCancelLocalTranscription: (Long) -> Unit,
    onDismissTranscriptionProgress: (Long) -> Unit,
    onDownloadSelectedModel: (String) -> Unit,
    onClearTranscriptStatus: () -> Unit,
    onOpenSettings: () -> Unit,
    syncOffsetMs: Int = 0,
    onSyncOffsetChange: (Int) -> Unit = {},
    onSaveProgress: (sentenceIndex: Int, total: Int, positionMs: Long) -> Unit,
    onBack: () -> Unit,
    onSaveSentence: (com.example.data.local.SubtitleCueEntity) -> Unit = {}
) {
    val context = LocalContext.current
    val isAudioMode = material?.contentType?.equals("AUDIO", ignoreCase = true) == true
    val isLocalVideoMode = material?.contentType?.equals("VIDEO", ignoreCase = true) == true
    val isLocalMediaMode = isAudioMode || isLocalVideoMode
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

    var playbackSpeed by remember { mutableFloatStateOf(1.0f) }
    var currentPosMs by remember(material?.id) { mutableLongStateOf(0L) }
    // Smooth position between player polls (YouTube reports ~every 100 ms,
    // local player is polled): interpolate with wall clock x playback rate.
    val interpolator = remember(material?.id) { PositionInterpolator() }
    var displayPosMs by remember(material?.id) { mutableLongStateOf(0L) }
    var autoFollow by remember(material?.id) { mutableStateOf(true) }
    fun anchorPosition(ms: Long, playing: Boolean) {
        currentPosMs = ms
        interpolator.anchor(ms, System.currentTimeMillis(), playing, playbackSpeed)
        displayPosMs = ms
    }
    var transcriptQuery by remember { mutableStateOf("") }
    var showManualDialog by remember { mutableStateOf(false) }
    var showModelDownloadDialog by remember { mutableStateOf(false) }

    val selectedSpec = remember(selectedModelId) {
        ModelRegistry.findById(selectedModelId) ?: ModelRegistry.defaultModel()
    }
    val isModelInstalled = modelStatus?.isUsable == true
    val isTranscribing = transcriptionProgress?.isActive == true

    val subtitlePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) onImportSubtitleUri(uri)
    }

    val listState = rememberLazyListState()
    val provenance = remember(cues) { TranscriptSyncEngine.summarizeProvenance(cues) }

    // Load local audio or video via Media3 ExoPlayer
    LaunchedEffect(material?.id, isLocalMediaMode) {
        val sourceRef = material?.sourceRef
        if (isLocalMediaMode && !sourceRef.isNullOrBlank()) {
            audioPlayer.load(sourceRef)
        }
    }

    // Poll local player position for timestamp-synchronized subtitles
    LaunchedEffect(isLocalMediaMode, audioState.isPlaying) {
        if (isLocalMediaMode) {
            interpolator.setPlaying(audioState.isPlaying, System.currentTimeMillis())
            while (audioState.isPlaying) {
                anchorPosition(audioPlayer.pollPosition(), playing = true)
                delay(100L)
            }
            anchorPosition(audioPlayer.pollPosition(), playing = false)
        }
    }

    // Ticker: advance the displayed position smoothly while playing.
    val isPlayingNow = if (isLocalMediaMode) audioState.isPlaying
        else ytState is YouTubePlayerState.Playing
    LaunchedEffect(isPlayingNow) {
        interpolator.setPlaying(isPlayingNow, System.currentTimeMillis())
        while (isPlayingNow) {
            displayPosMs = interpolator.positionAt(System.currentTimeMillis())
            delay(50L)
        }
        displayPosMs = interpolator.positionAt(System.currentTimeMillis())
    }

    // Register resume handler so closing WordPopupSheet genuinely resumes from the paused position
    DisposableEffect(isLocalMediaMode, ytController, audioPlayer) {
        onRegisterResumeCallback {
            if (isLocalMediaMode) {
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
            if (isLocalMediaMode) {
                audioPlayer.attachVideoSurfaceView(null)
                audioPlayer.pause()
            }
            onClearTranscriptStatus()
        }
    }

    fun pauseForWordPopup() {
        if (isLocalMediaMode) {
            audioWasPlayingBeforePopup = audioState.isPlaying
            if (audioState.isPlaying) audioPlayer.pause()
        } else {
            ytController.pauseForWordPopup()
        }
    }

    fun seekMedia(ms: Long) {
        if (ms < 0L) return
        anchorPosition(ms, playing = isPlayingNow)
        if (isLocalMediaMode) audioPlayer.seekTo(ms)
        else ytController.seekTo(ms)
    }

    fun setMediaSpeed(speed: Float) {
        playbackSpeed = speed
        interpolator.setRate(speed, System.currentTimeMillis())
        if (isLocalMediaMode) audioPlayer.setSpeed(speed)
        else ytController.setPlaybackRate(speed)
    }

    fun triggerExtractTranscript() {
        if (material == null || !isLocalMediaMode) return
        if (!isModelInstalled) {
            showModelDownloadDialog = true
        } else {
            onStartLocalTranscription(material)
        }
    }

    val effectivePosMs = TranscriptTiming.effectivePositionMs(displayPosMs, syncOffsetMs)
    val activeCueIndex = remember(cues, effectivePosMs) {
        TranscriptSyncEngine.findActiveCueIndex(cues, effectivePosMs)
    }
    // Genuine word timing when the track provides it; otherwise an honestly
    // labeled estimate distributed across the sentence (see caption below).
    val activeWordIndex = remember(cues, activeCueIndex, effectivePosMs) {
        TranscriptSyncEngine.findActiveOrEstimatedWordIndex(cues.getOrNull(activeCueIndex), effectivePosMs)
    }

    val indexedFilteredCues = remember(cues, transcriptQuery) {
        val all = cues.mapIndexed { idx, item -> idx to item }
        if (transcriptQuery.isBlank()) all
        else all.filter { (_, item) -> item.cue.text.contains(transcriptQuery, ignoreCase = true) }
    }

    // Manual scroll pauses auto-follow (resume with the Follow chip).
    LaunchedEffect(listState) {
        snapshotFlow { listState.isScrollInProgress }.collect { scrolling ->
            if (scrolling) autoFollow = false
        }
    }
    LaunchedEffect(activeCueIndex, transcriptQuery, autoFollow) {
        if (activeCueIndex >= 0 && transcriptQuery.isBlank() && activeCueIndex < cues.size) {
            if (autoFollow && !listState.isScrollInProgress) {
                // Negative offset keeps the previous lines visible as context.
                listState.animateScrollToItem(activeCueIndex, scrollOffset = -160)
            }
            material?.id?.let { onSaveProgress(activeCueIndex, cues.size, displayPosMs) }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            material?.title ?: "Media & Transcript",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.titleMedium
                        )
                        val modeLabel = if (cues.isEmpty()) "No transcript" else provenance.badgeText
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
                    if (isLocalMediaMode && material != null && !isTranscribing) {
                        IconButton(
                            onClick = { triggerExtractTranscript() },
                            modifier = Modifier.testTag("video_extract_whisper_action")
                        ) {
                            Icon(Icons.Rounded.AutoAwesome, contentDescription = "Extract transcript offline with Whisper")
                        }
                    }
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
            // Top Player Surface (Unchanged YouTube IFrame Embed OR Media3 Local Video / Audio)
            when {
                isLocalVideoMode -> {
                    Surface(
                        color = Color.Black,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .aspectRatio(audioState.videoAspectRatio.coerceIn(1.2f, 2.2f))
                                    .background(Color.Black),
                                contentAlignment = Alignment.Center
                            ) {
                                AndroidView(
                                    factory = { ctx ->
                                        SurfaceView(ctx).also { sv ->
                                            audioPlayer.attachVideoSurfaceView(sv)
                                        }
                                    },
                                    update = { sv -> audioPlayer.attachVideoSurfaceView(sv) },
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                            LocalMediaControlsBar(
                                isPlaying = audioState.isPlaying,
                                currentPosMs = currentPosMs,
                                durationMs = audioState.durationMs,
                                error = audioState.error,
                                onTogglePlay = {
                                    if (audioState.isPlaying) audioPlayer.pause() else audioPlayer.play()
                                },
                                onSeek = ::seekMedia
                            )
                        }
                    }
                }
                isAudioMode -> {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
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
                        onTimeUpdateMs = { ms ->
                            anchorPosition(ms, playing = ytState is YouTubePlayerState.Playing)
                        },
                        onStateChange = { state -> ytState = state },
                        onPlaybackRateChange = { rate ->
                            playbackSpeed = rate
                            interpolator.setRate(rate, System.currentTimeMillis())
                        },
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
                            .height(124.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(20.dp)) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Icon(Icons.Rounded.Subtitles, null, tint = Color(0xFFF3B85D), modifier = Modifier.size(30.dp))
                                Spacer(Modifier.height(6.dp))
                                Text("Transcript Study Mode", color = Color.White, style = MaterialTheme.typography.titleMedium)
                                Text(
                                    "Import local audio/video for offline Whisper, or attach SRT/VTT subtitles.",
                                    color = Color.White.copy(alpha = 0.78f),
                                    style = MaterialTheme.typography.bodySmall,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    }
                }
            }

            // Live On-Device Whisper Transcription Progress Card
            if (transcriptionProgress != null && transcriptionProgress.stage != TranscriptionStage.IDLE) {
                LocalTranscriptionProgressBanner(
                    progress = transcriptionProgress,
                    onCancel = { material?.id?.let(onCancelLocalTranscription) },
                    onDismiss = { material?.id?.let(onDismissTranscriptionProgress) },
                    onOpenSettings = onOpenSettings
                )
            }

            // Live Model Download Banner (when downloading from this screen)
            if (modelStatus != null &&
                (modelStatus.state == ModelState.DOWNLOADING || modelStatus.state == ModelState.VERIFYING)
            ) {
                Surface(
                    color = MaterialTheme.colorScheme.tertiaryContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = if (modelStatus.state == ModelState.VERIFYING) {
                                "Verifying ${modelStatus.spec.displayName} SHA-256..."
                            } else {
                                "Downloading ${modelStatus.spec.displayName} (${modelStatus.progressPercent}%)"
                            },
                            style = MaterialTheme.typography.labelLarge
                        )
                        LinearProgressIndicator(
                            progress = { modelStatus.progressPercent / 100f },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }

            // Inline transcript import / validation status banner
            TranscriptStatusBanner(
                status = transcriptStatus,
                onDismiss = onClearTranscriptStatus,
                onOpenSettings = onOpenSettings
            )

            // Speed Bar + Honest Timing Provenance Caption + Transcript Search
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceContainerLow)
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth()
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

                if (cues.isNotEmpty()) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Sync", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        OutlinedButton(
                            onClick = { onSyncOffsetChange((syncOffsetMs - 100).coerceIn(-2000, 2000)) },
                            modifier = Modifier.testTag("sync_offset_minus")
                        ) { Text("−0.1s") }
                        Text(
                            "%+.1fs".format(syncOffsetMs / 1000f),
                            style = MaterialTheme.typography.labelMedium,
                            fontFamily = MonoFontFamily
                        )
                        OutlinedButton(
                            onClick = { onSyncOffsetChange((syncOffsetMs + 100).coerceIn(-2000, 2000)) },
                            modifier = Modifier.testTag("sync_offset_plus")
                        ) { Text("+0.1s") }
                        Spacer(Modifier.weight(1f))
                        if (!autoFollow) {
                            FilterChip(
                                selected = true,
                                onClick = { autoFollow = true },
                                label = { Text("Follow transcript", style = MaterialTheme.typography.labelMedium) },
                                modifier = Modifier.testTag("transcript_follow_chip")
                            )
                        }
                    }
                    val timingCaption = when (provenance) {
                        TimingProvenance.ENGINE_TOKEN_DERIVED ->
                            "Word timing (Whisper tokens) — derived locally from whisper.cpp token timestamps."
                        TimingProvenance.FORCED_ALIGNMENT ->
                            "Word timing (aligned) — genuine per-word subtitle timestamps active."
                        TimingProvenance.CAPTION_TRACK_WORDS ->
                            "Word timing (YouTube captions) — per-word offsets from the caption track."
                        TimingProvenance.SENTENCE_ONLY ->
                            "Word highlight is estimated from sentence timing (this caption track has no per-word times). Use − / + below if it feels early or late."
                        TimingProvenance.UNTIMED ->
                            "Untimed text — playback auto-sync requires SRT/VTT or offline Whisper transcription."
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

            // Synchronized Transcript List OR Honest Empty State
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
                        if (isLocalMediaMode) "Ready for Offline Transcription" else "No Captions Attached Yet",
                        style = MaterialTheme.typography.titleLarge,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = when {
                            isLocalMediaMode ->
                                "Transcribe this local file 100% offline on your device using Whisper (${selectedSpec.displayName}). No audio is uploaded."
                            else ->
                                "Fetch this video's captions automatically, then tap any word while it plays. If the video has no captions, import SRT/VTT or paste text below."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(16.dp))

                    if (!isLocalMediaMode && videoId != null) {
                        Button(
                            onClick = onFetchYouTubeTranscript,
                            modifier = Modifier.testTag("empty_fetch_youtube_transcript_button")
                        ) {
                            Icon(
                                Icons.Rounded.Subtitles,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text("Fetch YouTube Transcript")
                        }
                        Spacer(Modifier.height(10.dp))
                    }

                    if (isLocalMediaMode && material != null) {
                        Button(
                            onClick = { triggerExtractTranscript() },
                            enabled = !isTranscribing,
                            modifier = Modifier.testTag("empty_extract_transcript_button")
                        ) {
                            Icon(
                                if (isModelInstalled) Icons.Rounded.AutoAwesome else Icons.Rounded.Download,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                when {
                                    isTranscribing -> "Transcribing..."
                                    isModelInstalled -> "Extract Transcript (Offline)"
                                    else -> "Download Model & Extract"
                                }
                            )
                        }
                        Spacer(Modifier.height(10.dp))
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedButton(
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

                    if (isLocalMediaMode) {
                        Spacer(Modifier.height(8.dp))
                        TextButton(
                            onClick = onOpenSettings,
                            modifier = Modifier.testTag("empty_manage_models_button")
                        ) {
                            Text(
                                if (isModelInstalled) "Model: ${selectedSpec.displayName} (Ready)"
                                else "Manage Whisper Models"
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
                    contentPadding = PaddingValues(horizontal = 18.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    items(
                        indexedFilteredCues,
                        key = { (_, item) -> item.cue.id.takeIf { it != 0L } ?: item.cue.orderIndex.toLong() }
                    ) { (origIdx, cueWithWords) ->
                        val cue = cueWithWords.cue
                        val isTimed = cue.timingSource != TimingSource.UNTIMED.name && cue.startMs >= 0L
                        val isCurrent = isTimed && origIdx == activeCueIndex
                        val cueHasRealWords = cue.timingSource == TimingSource.WORD.name && cueWithWords.words.isNotEmpty()
                        val cueProvenance = TimingProvenance.fromString(cue.timingProvenance)

                        // Flowing transcript: paragraphs of complete text, not
                        // chopped sentence cards. Active paragraph gets a soft
                        // tint; the spoken word itself is highlighted strongly.
                        Surface(
                            color = if (isCurrent) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                            else Color.Transparent,
                            shape = MaterialTheme.shapes.large,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(MaterialTheme.shapes.medium)
                                .then(
                                    if (isTimed) Modifier.clickable { seekMedia(cue.startMs) }
                                    else Modifier
                                )
                                .testTag("transcript_cue_${origIdx}")
                        ) {
                            Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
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
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        IconButton(onClick = { onSaveSentence(cue) }) {
                                            Icon(
                                                Icons.Rounded.BookmarkAdd,
                                                contentDescription = "Save this sentence for practice"
                                            )
                                        }
                                        if (isCurrent && !cueHasRealWords && isTimed) {
                                            Text(
                                                text = "Estimated word timing",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        if (cueHasRealWords) {
                                            Text(
                                                text = when (cueProvenance) {
                                                    TimingProvenance.ENGINE_TOKEN_DERIVED -> "Whisper tokens"
                                                    TimingProvenance.CAPTION_TRACK_WORDS -> "Caption words"
                                                    else -> "Aligned words"
                                                },
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.tertiary
                                            )
                                        }
                                        if (isCurrent) {
                                            Text(
                                                text = if (ytState is YouTubePlayerState.Paused || (isLocalMediaMode && !audioState.isPlaying)) {
                                                    "Paused"
                                                } else {
                                                    "Now playing"
                                                },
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
                                    activeWordIndex = if (isCurrent) activeWordIndex else -1,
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

    if (showModelDownloadDialog) {
        AlertDialog(
            onDismissRequest = { showModelDownloadDialog = false },
            title = { Text("Download On-Device Model") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "${selectedSpec.displayName} (${"%.1f".format(selectedSpec.sizeMb)} MB) is required before transcribing offline. Once downloaded, transcription works with no internet connection.",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Text(
                        "Source: Official ggerganov/whisper.cpp repository (SHA-256 verified).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showModelDownloadDialog = false
                        onDownloadSelectedModel(selectedSpec.id)
                    },
                    modifier = Modifier.testTag("confirm_download_model_button")
                ) {
                    Text("Download Now")
                }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = {
                        showModelDownloadDialog = false
                        onOpenSettings()
                    }) { Text("Choose Other") }
                    TextButton(onClick = { showModelDownloadDialog = false }) { Text("Cancel") }
                }
            }
        )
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
private fun LocalMediaControlsBar(
    isPlaying: Boolean,
    currentPosMs: Long,
    durationMs: Long,
    error: String?,
    onTogglePlay: () -> Unit,
    onSeek: (Long) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color(0xFF12181B))
            .padding(horizontal = 10.dp, vertical = 6.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            IconButton(
                onClick = onTogglePlay,
                modifier = Modifier.testTag("local_video_play_pause_button")
            ) {
                Icon(
                    if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    contentDescription = if (isPlaying) "Pause video" else "Play video",
                    tint = Color.White
                )
            }
            Text(
                SubtitleParser.formatTimestamp(currentPosMs),
                fontFamily = MonoFontFamily,
                style = MaterialTheme.typography.labelSmall,
                color = Color.White
            )
            if (durationMs > 0L) {
                Slider(
                    value = currentPosMs.toFloat().coerceIn(0f, durationMs.toFloat()),
                    onValueChange = { onSeek(it.toLong()) },
                    valueRange = 0f..durationMs.toFloat(),
                    modifier = Modifier.weight(1f)
                )
                Text(
                    SubtitleParser.formatTimestamp(durationMs),
                    fontFamily = MonoFontFamily,
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White.copy(alpha = 0.78f)
                )
            }
        }
        error?.let {
            Text(
                it,
                color = Color(0xFFFFB4AB),
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
            )
        }
    }
}

@Composable
private fun LocalTranscriptionProgressBanner(
    progress: TranscriptionProgress,
    onCancel: () -> Unit,
    onDismiss: () -> Unit,
    onOpenSettings: () -> Unit
) {
    val bgColor = when (progress.stage) {
        TranscriptionStage.COMPLETED -> MaterialTheme.colorScheme.tertiaryContainer
        TranscriptionStage.FAILED -> MaterialTheme.colorScheme.errorContainer
        TranscriptionStage.CANCELLED -> MaterialTheme.colorScheme.surfaceContainerHigh
        else -> MaterialTheme.colorScheme.secondaryContainer
    }

    Surface(
        color = bgColor,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("transcription_progress_banner")
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                when (progress.stage) {
                    TranscriptionStage.COMPLETED ->
                        Icon(Icons.Rounded.CheckCircle, null, tint = MaterialTheme.colorScheme.tertiary, modifier = Modifier.size(18.dp))
                    TranscriptionStage.FAILED ->
                        Icon(Icons.Rounded.ErrorOutline, null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(18.dp))
                    TranscriptionStage.CANCELLED ->
                        Icon(Icons.Rounded.Cancel, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
                    else ->
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (progress.isActive) {
                            "${progress.stage.label} (${progress.progressPercent}%)"
                        } else {
                            progress.stage.label
                        },
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                    if (progress.message.isNotBlank()) {
                        Text(
                            text = progress.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                if (progress.isActive) {
                    TextButton(
                        onClick = onCancel,
                        modifier = Modifier.testTag("cancel_transcription_button")
                    ) { Text("Cancel") }
                } else {
                    if (progress.stage == TranscriptionStage.FAILED &&
                        progress.errorCode in setOf("MODEL_NOT_INSTALLED", "MODEL_CORRUPTED", "INSUFFICIENT_MEMORY")
                    ) {
                        TextButton(onClick = onOpenSettings) { Text("Models") }
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Rounded.Close, contentDescription = "Dismiss status", modifier = Modifier.size(18.dp))
                    }
                }
            }
            if (progress.isActive) {
                LinearProgressIndicator(
                    progress = { progress.progressPercent.coerceIn(0, 100) / 100f },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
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
                            ) { Text("Manage Models") }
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
