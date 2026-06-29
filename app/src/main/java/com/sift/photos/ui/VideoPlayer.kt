package com.sift.photos.ui

import android.net.Uri
import android.view.LayoutInflater
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.VolumeOff
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.sift.photos.R
import kotlinx.coroutines.delay

/** Holds an [ExoPlayer] and observable playback position for scrubbing. */
@OptIn(UnstableApi::class)
class VideoPlaybackState(val player: ExoPlayer) {
    var positionMs by mutableLongStateOf(0L)
    var durationMs by mutableLongStateOf(0L)
    var isPlaying by mutableStateOf(true)
    var scrubbing by mutableStateOf(false)
    var firstFrameRendered by mutableStateOf(false)

    fun seekTo(ms: Long) {
        val clamped = ms.coerceIn(0L, durationMs.coerceAtLeast(0L))
        positionMs = clamped
        player.seekTo(clamped)
    }

    fun togglePlay() {
        if (player.isPlaying) player.pause() else player.play()
        isPlaying = player.isPlaying
    }
}

/**
 * Creates a looped, muted-by-default player for [uri] and keeps [VideoPlaybackState]
 * updated so the UI can show a scrubber and time.
 */
@OptIn(UnstableApi::class)
@Composable
fun rememberVideoPlaybackState(uri: Uri, soundEnabled: Boolean): VideoPlaybackState {
    val context = LocalContext.current
    val state = remember(uri) {
        val player = ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(uri))
            repeatMode = Player.REPEAT_MODE_ONE
            volume = if (soundEnabled) 1f else 0f
            playWhenReady = true
            prepare()
        }
        val created = VideoPlaybackState(player)
        player.addListener(object : Player.Listener {
            override fun onRenderedFirstFrame() {
                created.firstFrameRendered = true
            }
        })
        created
    }

    LaunchedEffect(soundEnabled) {
        state.player.volume = if (soundEnabled) 1f else 0f
    }

    LaunchedEffect(state) {
        while (true) {
            val duration = state.player.duration
            state.durationMs = if (duration > 0) duration else 0L
            if (!state.scrubbing) {
                state.positionMs = state.player.currentPosition
                state.isPlaying = state.player.isPlaying
            }
            delay(160)
        }
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, state) {
        // Capture whether the video was actually playing at the moment we background, *before*
        // pausing — the 160 ms poll loop above flips state.isPlaying to false right after the
        // pause, so reading it on ON_START would never resume a video that had been playing.
        var resumeOnStart = false
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP -> {
                    resumeOnStart = state.player.isPlaying
                    state.player.pause()
                }
                Lifecycle.Event.ON_START -> if (resumeOnStart) state.player.play()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            state.player.release()
        }
    }

    return state
}

@OptIn(UnstableApi::class)
@Composable
fun VideoSurface(state: VideoPlaybackState, modifier: Modifier = Modifier) {
    // Stay invisible until the first frame is actually drawn (at the correct
    // aspect ratio), then fade in — avoids a stretched first frame.
    val alpha by animateFloatAsState(
        targetValue = if (state.firstFrameRendered) 1f else 0f,
        animationSpec = tween(durationMillis = 160),
        label = "videoAlpha",
    )
    AndroidView(
        factory = { ctx ->
            (LayoutInflater.from(ctx).inflate(R.layout.view_video, null) as PlayerView).apply {
                player = state.player
            }
        },
        update = { it.player = state.player },
        // A plain tap anywhere on the video toggles play/pause. A drag isn't a tap, so the deck's
        // swipe still works; the on-screen controls sit on top and handle their own taps.
        modifier = modifier
            .pointerInput(state) { detectTapGestures { state.togglePlay() } }
            .graphicsLayer { this.alpha = alpha },
    )
}

/** Play/pause, a scrubber with elapsed/total time, and a mute toggle. Shared by the
 *  swipe deck and the bin's full-screen viewer so video controls look and feel identical. */
@Composable
fun VideoControls(
    playback: VideoPlaybackState,
    soundEnabled: Boolean,
    onToggleSound: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color = Color.White,
) {
    val duration = playback.durationMs.coerceAtLeast(1L)
    val position = playback.positionMs.coerceIn(0L, duration)
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = { playback.togglePlay() }) {
            Icon(
                imageVector = if (playback.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                contentDescription = stringResource(if (playback.isPlaying) R.string.cd_pause else R.string.cd_play),
                tint = tint,
            )
        }
        Text(
            text = formatDuration(position),
            style = MaterialTheme.typography.labelMedium,
            color = tint,
        )
        Slider(
            value = position.toFloat(),
            onValueChange = {
                playback.scrubbing = true
                playback.positionMs = it.toLong()
            },
            onValueChangeFinished = {
                playback.seekTo(playback.positionMs)
                playback.scrubbing = false
            },
            valueRange = 0f..duration.toFloat(),
            colors = SliderDefaults.colors(
                thumbColor = tint,
                activeTrackColor = tint,
                inactiveTrackColor = tint.copy(alpha = 0.35f),
            ),
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 8.dp),
        )
        Text(
            text = formatDuration(duration),
            style = MaterialTheme.typography.labelMedium,
            color = tint,
        )
        IconButton(onClick = onToggleSound) {
            Icon(
                imageVector = if (soundEnabled) Icons.Filled.VolumeUp else Icons.Filled.VolumeOff,
                contentDescription = stringResource(if (soundEnabled) R.string.cd_mute else R.string.cd_unmute),
                tint = tint,
            )
        }
    }
}
