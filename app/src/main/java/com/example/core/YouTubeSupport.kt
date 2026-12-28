package com.example.core

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities

data class YouTubeErrorInfo(
    val code: Int,
    val title: String,
    val message: String,
    val canRetry: Boolean = true,
    val canOpenExternally: Boolean = true
)

sealed interface YouTubePlayerState {
    data object Idle : YouTubePlayerState
    data object Loading : YouTubePlayerState
    data object Ready : YouTubePlayerState
    data object Playing : YouTubePlayerState
    data object Paused : YouTubePlayerState
    data object Buffering : YouTubePlayerState
    data object Ended : YouTubePlayerState
    data class Error(val info: YouTubeErrorInfo) : YouTubePlayerState
}

object YouTubeErrorMapper {
    const val ERROR_OFFLINE = -1
    const val ERROR_WEBVIEW_LOAD = -2
    const val ERROR_RENDER_PROCESS_GONE = -3
    const val ERROR_INVALID_ID = -4
    const val ERROR_TIMEOUT = -5

    fun fromCode(code: Int): YouTubeErrorInfo = when (code) {
        2 -> YouTubeErrorInfo(
            code = 2,
            title = "Invalid Video ID",
            message = "This YouTube link contains an invalid or malformed video ID. Check the URL and try again.",
            canRetry = false,
            canOpenExternally = true
        )
        5 -> YouTubeErrorInfo(
            code = 5,
            title = "Playback Error",
            message = "The embedded HTML5 player could not play this video on your device. Try retrying or open it in the YouTube app.",
            canRetry = true,
            canOpenExternally = true
        )
        100 -> YouTubeErrorInfo(
            code = 100,
            title = "Video Unavailable",
            message = "This video was removed, deleted, or marked private by its owner.",
            canRetry = false,
            canOpenExternally = true
        )
        101, 150 -> YouTubeErrorInfo(
            code = code,
            title = "Embedding Disabled",
            message = "The video owner disabled playback inside embedded players. You can open it in YouTube and study its transcript here.",
            canRetry = false,
            canOpenExternally = true
        )
        152, 153 -> YouTubeErrorInfo(
            code = code,
            title = "Player Configuration Rejected",
            message = "YouTube rejected the embedded player referrer or configuration (Error $code). Update Android System WebView, retry, or open directly in YouTube.",
            canRetry = true,
            canOpenExternally = true
        )
        ERROR_OFFLINE -> YouTubeErrorInfo(
            code = code,
            title = "No Internet Connection",
            message = "You appear to be offline. Connect to the internet to stream the video, or continue studying your attached transcript offline.",
            canRetry = true,
            canOpenExternally = false
        )
        ERROR_WEBVIEW_LOAD -> YouTubeErrorInfo(
            code = code,
            title = "Player Failed to Load",
            message = "Could not load the official YouTube embedded player. Check your connection or open the video in YouTube.",
            canRetry = true,
            canOpenExternally = true
        )
        ERROR_RENDER_PROCESS_GONE -> YouTubeErrorInfo(
            code = code,
            title = "Player Restart Required",
            message = "The embedded video view stopped unexpectedly to free memory. Tap Retry to reload the player.",
            canRetry = true,
            canOpenExternally = true
        )
        ERROR_INVALID_ID -> YouTubeErrorInfo(
            code = code,
            title = "Invalid YouTube URL",
            message = "Could not extract a valid 11-character YouTube video ID from this link.",
            canRetry = false,
            canOpenExternally = false
        )
        ERROR_TIMEOUT -> YouTubeErrorInfo(
            code = code,
            title = "Connection Timed Out",
            message = "The YouTube player took too long to respond. Retry on a stable connection or open the video in YouTube.",
            canRetry = true,
            canOpenExternally = true
        )
        else -> YouTubeErrorInfo(
            code = code,
            title = "Video Could Not Play",
            message = "YouTube reported an unexpected playback error (code $code). Try retrying or open it in the YouTube app.",
            canRetry = true,
            canOpenExternally = true
        )
    }
}

object NetworkUtils {
    fun isOnline(context: Context): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return false
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }
}
