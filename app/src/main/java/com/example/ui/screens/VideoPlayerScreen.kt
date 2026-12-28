package com.example.ui.screens

import android.annotation.SuppressLint
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.core.AudioPlaybackState
import com.example.core.AudioPlayerController
import com.example.core.SubtitleParser
import com.example.data.local.LearningMaterialEntity
import com.example.data.local.SubtitleCueEntity
import com.example.ui.components.ClickableSentenceText
import com.example.ui.theme.MonoFontFamily
import kotlinx.coroutines.delay

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VideoPlayerScreen(
    material: LearningMaterialEntity?,
    cues: List<SubtitleCueEntity>,
    savedWords: Set<String>,
    audioPlayer: AudioPlayerController,
    audioState: AudioPlaybackState,
    onWordClick: (word: String, sentence: String) -> Unit,
    onImportSubtitleUri: (android.net.Uri) -> Unit,
    onAttachManualTranscript: (String) -> Unit,
    onSaveProgress: (sentenceIndex: Int, total: Int, positionMs: Long) -> Unit,
    onBack: () -> Unit
) {
    val isAudioMode = material?.contentType?.equals("AUDIO", ignoreCase = true) == true
    val videoId = material?.youtubeVideoId

    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var currentPosMs by remember { mutableLongStateOf(0L) }
    var playbackSpeed by remember { mutableFloatStateOf(1.0f) }
    var transcriptQuery by remember { mutableStateOf("") }
    var showManualDialog by remember { mutableStateOf(false) }

    val subtitlePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) onImportSubtitleUri(uri)
    }

    val listState = rememberLazyListState()

    // Load local audio if contentType is AUDIO
    LaunchedEffect(material?.id, isAudioMode) {
        if (isAudioMode && !material?.sourceRef.isNullOrBlank()) {
            audioPlayer.load(material!!.sourceRef)
        }
    }

    // Poll audio position for timestamp-synchronized subtitles
    LaunchedEffect(isAudioMode, audioState.isPlaying) {
        while (isAudioMode && audioState.isPlaying) {
            currentPosMs = audioPlayer.pollPosition()
            delay(250L)
        }
    }

    // Active cue index from timestamp
    val activeCueIndex = remember(cues, currentPosMs) {
        if (cues.isEmpty()) -1
        else cues.indexOfFirst { currentPosMs in it.startMs..it.endMs }
            .takeIf { it >= 0 }
            ?: cues.indexOfLast { it.startMs <= currentPosMs }
    }

    // Approximate word highlight inside active cue when timing spans a cue
    val activeWordIndex = remember(cues, activeCueIndex, currentPosMs) {
        val cue = cues.getOrNull(activeCueIndex) ?: return@remember -1
        val tokens = SubtitleParser.tokenizeWords(cue.text)
        if (tokens.isEmpty() || cue.endMs <= cue.startMs) -1
        else {
            val ratio = ((currentPosMs - cue.startMs).toFloat() / (cue.endMs - cue.startMs)).coerceIn(0f, 0.999f)
            (ratio * tokens.size).toInt()
        }
    }

    LaunchedEffect(activeCueIndex) {
        if (activeCueIndex >= 0 && transcriptQuery.isBlank()) {
            listState.animateScrollToItem(activeCueIndex)
            onSaveProgress(activeCueIndex, cues.size, currentPosMs)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            if (isAudioMode) audioPlayer.pause()
            webViewRef?.evaluateJavascript("if (window.fpPlayer) fpPlayer.pauseVideo();", null)
        }
    }

    fun pauseMedia() {
        if (isAudioMode) audioPlayer.pause()
        else webViewRef?.evaluateJavascript("if (window.fpPlayer) fpPlayer.pauseVideo();", null)
    }

    fun seekMedia(ms: Long) {
        currentPosMs = ms
        if (isAudioMode) audioPlayer.seekTo(ms)
        else webViewRef?.evaluateJavascript("if (window.fpPlayer) fpPlayer.seekTo(${ms / 1000.0}, true);", null)
    }

    fun setMediaSpeed(speed: Float) {
        playbackSpeed = speed
        if (isAudioMode) audioPlayer.setSpeed(speed)
        else webViewRef?.evaluateJavascript("if (window.fpPlayer) fpPlayer.setPlaybackRate($speed);", null)
    }

    val filteredCues = remember(cues, transcriptQuery) {
        if (transcriptQuery.isBlank()) cues
        else cues.filter { it.text.contains(transcriptQuery, ignoreCase = true) }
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
                        Text(
                            "${material?.contentType ?: "MEDIA"} · ${SubtitleParser.formatTimestamp(currentPosMs)}",
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = MonoFontFamily,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = {
                        subtitlePicker.launch(arrayOf("text/plain", "text/vtt", "application/x-subrip", "*/*"))
                    }) {
                        Icon(Icons.Rounded.UploadFile, contentDescription = "Import SRT or VTT subtitles")
                    }
                    IconButton(onClick = { showManualDialog = true }) {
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
                                    text = material?.title ?: "Audio Lesson",
                                    style = MaterialTheme.typography.titleMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Button(onClick = {
                                    if (audioState.isPlaying) audioPlayer.pause() else audioPlayer.play()
                                }) {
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
                        onTimeUpdateMs = { ms -> currentPosMs = ms },
                        onWebViewCreated = { webViewRef = it },
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(16f / 9f)
                    )
                }
                else -> {
                    Surface(
                        color = Color(0xFF0E2932),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(140.dp)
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
                                    text = "Share a YouTube URL to watch alongside synced subtitles.",
                                    color = Color.White.copy(alpha = 0.78f),
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                        }
                    }
                }
            }

            // Playback Speed Bar + Transcript Search
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceContainerLow)
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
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
                OutlinedTextField(
                    value = transcriptQuery,
                    onValueChange = { transcriptQuery = it },
                    placeholder = { Text("Search transcript...") },
                    leadingIcon = { Icon(Icons.Rounded.Search, null, modifier = Modifier.size(18.dp)) },
                    trailingIcon = {
                        if (transcriptQuery.isNotEmpty()) {
                            IconButton(onClick = { transcriptQuery = "" }) {
                                Icon(Icons.Rounded.Close, contentDescription = "Clear")
                            }
                        }
                    },
                    singleLine = true,
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            // Synchronized Transcript List OR Honest Missing Captions Guidance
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
                        style = MaterialTheme.typography.titleLarge
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = material?.statusNote?.ifBlank {
                            "Automatic YouTube caption extraction is not available directly inside the app to comply with platform policies. Import an SRT/VTT subtitle file or paste the transcript text to enable synchronized word lookup."
                        } ?: "Import an SRT/VTT subtitle file or paste the transcript text below.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(16.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(onClick = {
                            subtitlePicker.launch(arrayOf("text/plain", "text/vtt", "application/x-subrip", "*/*"))
                        }) {
                            Icon(Icons.Rounded.UploadFile, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Import SRT/VTT")
                        }
                        OutlinedButton(onClick = { showManualDialog = true }) {
                            Text("Paste Text")
                        }
                    }
                }
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    itemsIndexed(filteredCues) { idx, cue ->
                        val isCurrent = transcriptQuery.isBlank() && idx == activeCueIndex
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
                                .clickable { seekMedia(cue.startMs) }
                        ) {
                            Column(modifier = Modifier.padding(14.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = SubtitleParser.formatTimestamp(cue.startMs),
                                        fontFamily = MonoFontFamily,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (isCurrent) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    if (isCurrent) {
                                        Text(
                                            text = "Now playing",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.primary,
                                            fontWeight = FontWeight.SemiBold
                                        )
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
                                        pauseMedia()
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
                OutlinedTextField(
                    value = rawText,
                    onValueChange = { rawText = it },
                    label = { Text("Paste SRT, VTT, or plain text") },
                    minLines = 6,
                    maxLines = 12,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(onClick = {
                    onAttachManualTranscript(rawText)
                    showManualDialog = false
                }) { Text("Attach") }
            },
            dismissButton = {
                TextButton(onClick = { showManualDialog = false }) { Text("Cancel") }
            }
        )
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun YouTubeEmbedPlayer(
    videoId: String,
    onTimeUpdateMs: (Long) -> Unit,
    onWebViewCreated: (WebView) -> Unit,
    modifier: Modifier = Modifier
) {
    val safeVideoId = remember(videoId) { videoId.filter { it.isLetterOrDigit() || it == '_' || it == '-' }.take(11) }
    val html = remember(safeVideoId) {
        """
        <!DOCTYPE html>
        <html>
        <head>
          <meta name="viewport" content="width=device-width, initial-scale=1.0, maximum-scale=1.0">
          <style>
            html, body { margin: 0; padding: 0; background: #000; width: 100%; height: 100%; overflow: hidden; }
            #player { width: 100%; height: 100%; }
          </style>
        </head>
        <body>
          <div id="player"></div>
          <script>
            var tag = document.createElement('script');
            tag.src = "https://www.youtube.com/iframe_api";
            var firstScriptTag = document.getElementsByTagName('script')[0];
            firstScriptTag.parentNode.insertBefore(tag, firstScriptTag);
            var fpPlayer;
            function onYouTubeIframeAPIReady() {
              fpPlayer = new YT.Player('player', {
                videoId: '$safeVideoId',
                playerVars: { playsinline: 1, rel: 0, modestbranding: 1 },
                events: {
                  onReady: function() {
                    setInterval(function() {
                      if (fpPlayer && fpPlayer.getCurrentTime) {
                        var ms = Math.floor(fpPlayer.getCurrentTime() * 1000);
                        if (window.AndroidBridge && window.AndroidBridge.onTime) {
                          window.AndroidBridge.onTime(ms);
                        }
                      }
                    }, 350);
                  }
                }
              });
            }
          </script>
        </body>
        </html>
        """.trimIndent()
    }

    AndroidView(
        modifier = modifier.background(Color.Black),
        factory = { ctx ->
            WebView(ctx).apply {
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.mediaPlaybackRequiresUserGesture = false
                webChromeClient = WebChromeClient()
                webViewClient = WebViewClient()
                addJavascriptInterface(
                    object {
                        @JavascriptInterface
                        fun onTime(ms: Long) {
                            post { onTimeUpdateMs(ms) }
                        }
                    },
                    "AndroidBridge"
                )
                loadDataWithBaseURL("https://www.youtube-nocookie.com", html, "text/html", "UTF-8", null)
                onWebViewCreated(this)
            }
        }
    )
}
