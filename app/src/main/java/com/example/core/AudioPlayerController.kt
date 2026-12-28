package com.example.core

import android.content.Context
import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

import android.view.SurfaceView
import androidx.media3.common.VideoSize

data class AudioPlaybackState(
    val isPlaying: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val speed: Float = 1.0f,
    val videoAspectRatio: Float = 16f / 9f,
    val error: String? = null
)

class AudioPlayerController(context: Context) {
    private val appContext = context.applicationContext
    private var player: ExoPlayer? = null
    private var attachedSurface: SurfaceView? = null

    private val _state = MutableStateFlow(AudioPlaybackState())
    val state: StateFlow<AudioPlaybackState> = _state.asStateFlow()

    fun load(uriString: String) {
        release()
        runCatching {
            val exo = ExoPlayer.Builder(appContext).build().apply {
                addListener(object : Player.Listener {
                    override fun onIsPlayingChanged(isPlaying: Boolean) {
                        _state.value = _state.value.copy(isPlaying = isPlaying)
                    }

                    override fun onPlaybackStateChanged(playbackState: Int) {
                        _state.value = _state.value.copy(
                            durationMs = duration.coerceAtLeast(0L)
                        )
                    }

                    override fun onVideoSizeChanged(videoSize: VideoSize) {
                        if (videoSize.width > 0 && videoSize.height > 0) {
                            val ratio = (videoSize.width.toFloat() * videoSize.pixelWidthHeightRatio) /
                                videoSize.height.toFloat()
                            _state.value = _state.value.copy(
                                videoAspectRatio = ratio.coerceIn(0.5f, 2.5f)
                            )
                        }
                    }

                    override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                        _state.value = _state.value.copy(
                            isPlaying = false,
                            error = "Could not play media file: ${error.localizedMessage ?: "unknown error"}"
                        )
                    }
                })
                attachedSurface?.let { setVideoSurfaceView(it) }
                setMediaItem(MediaItem.fromUri(Uri.parse(uriString)))
                prepare()
            }
            player = exo
            _state.value = AudioPlaybackState(speed = 1.0f)
        }.onFailure { err ->
            _state.value = AudioPlaybackState(error = err.localizedMessage ?: "Unable to open media file.")
        }
    }

    fun attachVideoSurfaceView(surfaceView: SurfaceView?) {
        attachedSurface = surfaceView
        if (surfaceView != null) {
            player?.setVideoSurfaceView(surfaceView)
        } else {
            player?.clearVideoSurface()
        }
    }

    fun play() {
        player?.play()
    }

    fun pause() {
        player?.pause()
    }

    fun seekTo(ms: Long) {
        player?.seekTo(ms.coerceAtLeast(0L))
        _state.value = _state.value.copy(positionMs = ms.coerceAtLeast(0L))
    }

    fun setSpeed(speed: Float) {
        val clamped = speed.coerceIn(0.5f, 2.0f)
        player?.playbackParameters = PlaybackParameters(clamped)
        _state.value = _state.value.copy(speed = clamped)
    }

    fun pollPosition(): Long {
        val pos = player?.currentPosition?.coerceAtLeast(0L) ?: 0L
        val dur = player?.duration?.coerceAtLeast(0L) ?: 0L
        _state.value = _state.value.copy(positionMs = pos, durationMs = dur)
        return pos
    }

    fun release() {
        attachedSurface = null
        player?.release()
        player = null
        _state.value = AudioPlaybackState()
    }
}
