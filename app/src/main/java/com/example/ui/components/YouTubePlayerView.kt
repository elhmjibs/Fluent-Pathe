package com.example.ui.components

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.core.NetworkUtils
import com.example.core.SubtitleParser
import com.example.core.YouTubeErrorMapper
import com.example.core.YouTubePlayerState

private const val EMBED_BASE_ORIGIN = "https://com.aistudio.fluentpath.vkmqzr"
private const val LOAD_TIMEOUT_MS = 15_000L

/**
 * Stable controller holding WebView commands across recompositions and popup open/close flows.
 */
class YouTubePlayerController {
    private var webView: WebView? = null
    private var isReady: Boolean = false
    private var pendingSeekMs: Long? = null
    private var pendingSpeed: Float = 1.0f

    var isPlaying: Boolean = false
        internal set
    var wasPlayingBeforePauseForPopup: Boolean = false
    var lastPositionMs: Long = 0L
        internal set

    internal fun attach(view: WebView) {
        webView = view
    }

    internal fun detach(view: WebView) {
        if (webView === view) {
            webView = null
            isReady = false
            isPlaying = false
        }
    }

    internal fun markReady() {
        isReady = true
        pendingSeekMs?.let { ms ->
            pendingSeekMs = null
            seekTo(ms)
        }
        if (pendingSpeed != 1.0f) {
            setPlaybackRate(pendingSpeed)
        }
    }

    fun play() {
        if (isReady) {
            eval("if (window.fpPlayer && fpPlayer.playVideo) fpPlayer.playVideo();")
        }
    }

    fun pause() {
        if (isReady) {
            eval("if (window.fpPlayer && fpPlayer.pauseVideo) fpPlayer.pauseVideo();")
        }
    }

    fun pauseForWordPopup() {
        wasPlayingBeforePauseForPopup = isPlaying
        if (isPlaying) {
            pause()
        }
    }

    fun resumeAfterWordPopup() {
        if (wasPlayingBeforePauseForPopup) {
            wasPlayingBeforePauseForPopup = false
            play()
        }
    }

    fun seekTo(positionMs: Long) {
        val safeMs = positionMs.coerceAtLeast(0L)
        lastPositionMs = safeMs
        if (isReady) {
            val seconds = safeMs / 1000.0
            eval("if (window.fpPlayer && fpPlayer.seekTo) fpPlayer.seekTo($seconds, true);")
        } else {
            pendingSeekMs = safeMs
        }
    }

    fun setPlaybackRate(speed: Float) {
        pendingSpeed = speed
        if (isReady) {
            eval("if (window.fpPlayer && fpPlayer.setPlaybackRate) fpPlayer.setPlaybackRate($speed);")
        }
    }

    internal fun cleanupTimers() {
        eval("if (window.fpCleanup) window.fpCleanup();")
    }

    private fun eval(script: String) {
        webView?.post {
            runCatching { webView?.evaluateJavascript(script, null) }
        }
    }
}

@Composable
fun rememberYouTubePlayerController(videoId: String): YouTubePlayerController {
    return remember(videoId) { YouTubePlayerController() }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun YouTubeEmbedPlayer(
    videoId: String,
    controller: YouTubePlayerController,
    onTimeUpdateMs: (Long) -> Unit,
    onStateChange: (YouTubePlayerState) -> Unit,
    onPlaybackRateChange: (Float) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val mainHandler = remember { Handler(Looper.getMainLooper()) }

    val safeVideoId = remember(videoId) {
        videoId.trim().takeIf { Regex("^[a-zA-Z0-9_-]{11}$").matches(it) }
    }

    var retryNonce by remember(videoId) { mutableIntStateOf(0) }
    var playerState by remember(videoId, retryNonce) { mutableStateOf<YouTubePlayerState>(YouTubePlayerState.Loading) }
    var fullscreenCustomView by remember { mutableStateOf<View?>(null) }
    var fullscreenCallback by remember { mutableStateOf<WebChromeClient.CustomViewCallback?>(null) }

    fun emitState(next: YouTubePlayerState) {
        playerState = next
        controller.isPlaying = next is YouTubePlayerState.Playing
        onStateChange(next)
    }

    val html = remember(safeVideoId) {
        safeVideoId?.let { buildOfficialYouTubeHtml(it, EMBED_BASE_ORIGIN) }.orEmpty()
    }

    // Check validity and connectivity before spinning up the WebView
    LaunchedEffect(safeVideoId, retryNonce) {
        if (safeVideoId == null) {
            emitState(YouTubePlayerState.Error(YouTubeErrorMapper.fromCode(YouTubeErrorMapper.ERROR_INVALID_ID)))
        } else if (!NetworkUtils.isOnline(context)) {
            emitState(YouTubePlayerState.Error(YouTubeErrorMapper.fromCode(YouTubeErrorMapper.ERROR_OFFLINE)))
        } else {
            emitState(YouTubePlayerState.Loading)
        }
    }

    // Guard against indefinite blank loading
    val timeoutRunnable = remember(safeVideoId, retryNonce) {
        Runnable {
            if (playerState is YouTubePlayerState.Loading) {
                emitState(YouTubePlayerState.Error(YouTubeErrorMapper.fromCode(YouTubeErrorMapper.ERROR_TIMEOUT)))
            }
        }
    }

    LaunchedEffect(playerState, safeVideoId, retryNonce) {
        mainHandler.removeCallbacks(timeoutRunnable)
        if (playerState is YouTubePlayerState.Loading && safeVideoId != null) {
            mainHandler.postDelayed(timeoutRunnable, LOAD_TIMEOUT_MS)
        }
    }

    DisposableEffect(lifecycleOwner, controller) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> controller.pause()
                Lifecycle.Event.ON_DESTROY -> controller.cleanupTimers()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            mainHandler.removeCallbacks(timeoutRunnable)
            lifecycleOwner.lifecycle.removeObserver(observer)
            controller.cleanupTimers()
        }
    }

    Box(modifier = modifier.background(Color.Black)) {
        val currentError = (playerState as? YouTubePlayerState.Error)?.info
        if (safeVideoId != null && currentError == null) {
            AndroidView(
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("youtube_webview"),
                factory = { ctx ->
                    WebView(ctx).apply {
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT
                        )
                        setBackgroundColor(android.graphics.Color.BLACK)
                        settings.apply {
                            javaScriptEnabled = true
                            domStorageEnabled = true
                            mediaPlaybackRequiresUserGesture = false
                            loadWithOverviewMode = true
                            useWideViewPort = true
                            cacheMode = WebSettings.LOAD_DEFAULT
                            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                        }
                        addJavascriptInterface(
                            object {
                                @JavascriptInterface
                                fun onReady() {
                                    post {
                                        controller.markReady()
                                        if (playerState is YouTubePlayerState.Loading) {
                                            emitState(YouTubePlayerState.Ready)
                                        }
                                    }
                                }

                                @JavascriptInterface
                                fun onState(stateCode: Int) {
                                    post {
                                        when (stateCode) {
                                            1 -> emitState(YouTubePlayerState.Playing)
                                            2 -> emitState(YouTubePlayerState.Paused)
                                            3 -> emitState(YouTubePlayerState.Buffering)
                                            0 -> emitState(YouTubePlayerState.Ended)
                                            -1 -> if (playerState is YouTubePlayerState.Loading) {
                                                emitState(YouTubePlayerState.Ready)
                                            }
                                            5 -> emitState(YouTubePlayerState.Paused)
                                        }
                                    }
                                }

                                @JavascriptInterface
                                fun onTime(ms: Long) {
                                    post {
                                        if (ms >= 0L) {
                                            controller.lastPositionMs = ms
                                            onTimeUpdateMs(ms)
                                        }
                                    }
                                }

                                @JavascriptInterface
                                fun onRate(rate: Float) {
                                    post { if (rate > 0f) onPlaybackRateChange(rate) }
                                }

                                @JavascriptInterface
                                fun onError(errorCode: Int) {
                                    post {
                                        emitState(YouTubePlayerState.Error(YouTubeErrorMapper.fromCode(errorCode)))
                                    }
                                }
                            },
                            "AndroidBridge"
                        )
                        webChromeClient = object : WebChromeClient() {
                            override fun onShowCustomView(view: View?, callback: CustomViewCallback?) {
                                fullscreenCustomView = view
                                fullscreenCallback = callback
                            }

                            override fun onHideCustomView() {
                                fullscreenCustomView = null
                                fullscreenCallback?.onCustomViewHidden()
                                fullscreenCallback = null
                            }
                        }
                        webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                                val target = request?.url ?: return false
                                val host = target.host?.lowercase().orEmpty()
                                val isAllowedEmbed = host.endsWith("youtube.com") && target.path.orEmpty().startsWith("/embed/")
                                    || host.endsWith("youtube-nocookie.com") && target.path.orEmpty().startsWith("/embed/")
                                    || host == "com.aistudio.fluentpath.vkmqzr"
                                if (isAllowedEmbed) return false
                                runCatching {
                                    ctx.startActivity(Intent(Intent.ACTION_VIEW, target))
                                }
                                return true
                            }

                            override fun onReceivedError(
                                view: WebView?,
                                request: WebResourceRequest?,
                                error: WebResourceError?
                            ) {
                                if (request?.isForMainFrame == true) {
                                    emitState(YouTubePlayerState.Error(YouTubeErrorMapper.fromCode(YouTubeErrorMapper.ERROR_WEBVIEW_LOAD)))
                                }
                            }

                            override fun onReceivedHttpError(
                                view: WebView?,
                                request: WebResourceRequest?,
                                errorResponse: WebResourceResponse?
                            ) {
                                val status = errorResponse?.statusCode ?: return
                                if (status >= 400 && request?.url?.toString()?.contains("youtube.com/iframe_api") == true) {
                                    emitState(YouTubePlayerState.Error(YouTubeErrorMapper.fromCode(YouTubeErrorMapper.ERROR_WEBVIEW_LOAD)))
                                }
                            }

                            override fun onRenderProcessGone(view: WebView?, detail: RenderProcessGoneDetail?): Boolean {
                                emitState(YouTubePlayerState.Error(YouTubeErrorMapper.fromCode(YouTubeErrorMapper.ERROR_RENDER_PROCESS_GONE)))
                                return true
                            }
                        }
                        controller.attach(this)
                        tag = "$safeVideoId|$retryNonce"
                        loadDataWithBaseURL(EMBED_BASE_ORIGIN, html, "text/html", "UTF-8", null)
                    }
                },
                update = { view ->
                    val expectedTag = "$safeVideoId|$retryNonce"
                    if (view.tag != expectedTag) {
                        controller.cleanupTimers()
                        view.tag = expectedTag
                        view.loadDataWithBaseURL(EMBED_BASE_ORIGIN, html, "text/html", "UTF-8", null)
                    }
                },
                onRelease = { view ->
                    controller.cleanupTimers()
                    controller.detach(view)
                    runCatching {
                        view.stopLoading()
                        view.removeJavascriptInterface("AndroidBridge")
                        view.webChromeClient = null
                        view.destroy()
                    }
                }
            )
        }

        // Loading / Buffering overlay
        if (playerState is YouTubePlayerState.Loading || playerState is YouTubePlayerState.Buffering) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.45f)),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(color = Color.White, strokeWidth = 2.5.dp)
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = if (playerState is YouTubePlayerState.Buffering) "Buffering video..." else "Loading YouTube player...",
                        color = Color.White.copy(alpha = 0.9f),
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        }

        // Honest error overlay with recovery actions
        if (currentError != null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xFF10242B))
                    .padding(16.dp)
                    .testTag("youtube_error_overlay"),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = if (currentError.code == YouTubeErrorMapper.ERROR_OFFLINE) {
                            Icons.Rounded.CloudOff
                        } else {
                            Icons.Rounded.ErrorOutline
                        },
                        contentDescription = null,
                        tint = Color(0xFFF3B85D),
                        modifier = Modifier.size(30.dp)
                    )
                    Text(
                        text = currentError.title,
                        color = Color.White,
                        style = MaterialTheme.typography.titleMedium,
                        textAlign = TextAlign.Center
                    )
                    Text(
                        text = currentError.message,
                        color = Color.White.copy(alpha = 0.84f),
                        style = MaterialTheme.typography.bodySmall,
                        textAlign = TextAlign.Center
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(top = 4.dp)
                    ) {
                        if (currentError.canRetry) {
                            Button(
                                onClick = {
                                    controller.lastPositionMs.takeIf { it > 0L }?.let { controller.seekTo(it) }
                                    retryNonce++
                                },
                                modifier = Modifier.testTag("youtube_retry_button")
                            ) {
                                Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Retry")
                            }
                        }
                        if (currentError.canOpenExternally && safeVideoId != null) {
                            OutlinedButton(
                                onClick = {
                                    val url = Uri.parse(SubtitleParser.normalizeYouTubeWatchUrl(safeVideoId))
                                    runCatching {
                                        context.startActivity(Intent(Intent.ACTION_VIEW, url))
                                    }
                                },
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White),
                                modifier = Modifier.testTag("youtube_open_external_button")
                            ) {
                                Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Open in YouTube")
                            }
                        }
                    }
                }
            }
        }
    }

    // Fullscreen video dialog when YouTube triggers WebChromeClient.onShowCustomView
    fullscreenCustomView?.let { customView ->
        Dialog(
            onDismissRequest = {
                fullscreenCustomView = null
                fullscreenCallback?.onCustomViewHidden()
                fullscreenCallback = null
            },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            AndroidView(
                modifier = Modifier
                    .fillMaxWidth()
                    .fillMaxSize()
                    .background(Color.Black),
                factory = { customView }
            )
        }
    }
}

private fun buildOfficialYouTubeHtml(videoId: String, originUrl: String): String {
    return """
        <!DOCTYPE html>
        <html lang="en">
        <head>
          <meta charset="UTF-8">
          <meta name="viewport" content="width=device-width, initial-scale=1.0, maximum-scale=1.0">
          <meta name="referrer" content="strict-origin-when-cross-origin">
          <style>
            html, body { margin: 0; padding: 0; background: #000; width: 100%; height: 100%; overflow: hidden; }
            #player { width: 100%; height: 100%; }
          </style>
        </head>
        <body>
          <div id="player"></div>
          <script>
            var fpPlayer = null;
            var fpTimer = null;
            window.fpCleanup = function() {
              if (fpTimer) {
                clearInterval(fpTimer);
                fpTimer = null;
              }
            };
            function startTimer() {
              window.fpCleanup();
              fpTimer = setInterval(function() {
                try {
                  if (fpPlayer && typeof fpPlayer.getCurrentTime === 'function') {
                    var ms = Math.floor(fpPlayer.getCurrentTime() * 1000);
                    if (window.AndroidBridge && window.AndroidBridge.onTime && !isNaN(ms)) {
                      window.AndroidBridge.onTime(ms);
                    }
                  }
                } catch (e) {}
              }, 100);
            }
            function onYouTubeIframeAPIReady() {
              fpPlayer = new YT.Player('player', {
                height: '100%',
                width: '100%',
                videoId: '$videoId',
                host: 'https://www.youtube.com',
                playerVars: {
                  enablejsapi: 1,
                  playsinline: 1,
                  rel: 0,
                  controls: 1,
                  fs: 1,
                  origin: '$originUrl'
                },
                events: {
                  onReady: function(ev) {
                    try {
                      var iframe = ev.target.getIframe();
                      if (iframe) {
                        iframe.setAttribute('referrerpolicy', 'strict-origin-when-cross-origin');
                      }
                    } catch (e) {}
                    if (window.AndroidBridge && window.AndroidBridge.onReady) {
                      window.AndroidBridge.onReady();
                    }
                  },
                  onStateChange: function(ev) {
                    if (window.AndroidBridge && window.AndroidBridge.onState) {
                      window.AndroidBridge.onState(ev.data);
                    }
                    if (ev.data === 1) {
                      startTimer();
                    } else if (ev.data === 2 || ev.data === 0) {
                      try {
                        if (fpPlayer && typeof fpPlayer.getCurrentTime === 'function' && window.AndroidBridge && window.AndroidBridge.onTime) {
                          window.AndroidBridge.onTime(Math.floor(fpPlayer.getCurrentTime() * 1000));
                        }
                      } catch (e) {}
                      window.fpCleanup();
                    }
                  },
                  onPlaybackRateChange: function(ev) {
                    if (window.AndroidBridge && window.AndroidBridge.onRate) {
                      window.AndroidBridge.onRate(ev.data);
                    }
                  },
                  onError: function(ev) {
                    window.fpCleanup();
                    if (window.AndroidBridge && window.AndroidBridge.onError) {
                      window.AndroidBridge.onError(ev.data);
                    }
                  }
                }
              });
            }
            var tag = document.createElement('script');
            tag.src = 'https://www.youtube.com/iframe_api';
            tag.onerror = function() {
              if (window.AndroidBridge && window.AndroidBridge.onError) {
                window.AndroidBridge.onError(-2);
              }
            };
            var firstScriptTag = document.getElementsByTagName('script')[0];
            firstScriptTag.parentNode.insertBefore(tag, firstScriptTag);
          </script>
        </body>
        </html>
    """.trimIndent()
}
