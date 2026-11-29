package com.whittle.photos.ui

import android.net.Uri
import android.view.LayoutInflater
import androidx.annotation.OptIn
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameMillis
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
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.ui.PlayerView
import com.whittle.photos.R
import kotlinx.coroutines.flow.collectLatest

/** Holds an [ExoPlayer] and observable playback position for scrubbing. */
@Stable
@OptIn(markerClass = [UnstableApi::class])
class VideoPlaybackState(
    val player: ExoPlayer,
) {
    var positionMs by mutableLongStateOf(0L)
    var durationMs by mutableLongStateOf(0L)
        private set
    var isPlaying by mutableStateOf(false)
        private set
    var playWhenReady by mutableStateOf(true)
        private set
    var scrubbing by mutableStateOf(false)
    var firstFrameRendered by mutableStateOf(false)

    internal fun updatePlayback() {
        durationMs = player.duration.coerceAtLeast(0L)
        isPlaying = player.isPlaying
        playWhenReady = player.playWhenReady
        if (!scrubbing) positionMs = player.currentPosition
    }

    fun seekTo(ms: Long) {
        val clamped = ms.coerceIn(0L, durationMs.coerceAtLeast(0L))
        positionMs = clamped
        player.seekTo(clamped)
    }

    fun togglePlay() {
        if (player.playWhenReady) player.pause() else player.play()
    }
}

private val LocalSharedExoPlayer = staticCompositionLocalOf<Lazy<ExoPlayer>?> { null }

/**
 * Creates (or borrows) a looped, muted-by-default player for [uri] and keeps [VideoPlaybackState]
 * updated so the UI can show a scrubber and time.
 */
@OptIn(markerClass = [UnstableApi::class])
@Composable
fun rememberVideoPlaybackState(uri: Uri, soundEnabled: Boolean): VideoPlaybackState? {
    val context = LocalContext.current
    val shared = LocalSharedExoPlayer.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var state by remember(uri, shared, lifecycle) { mutableStateOf<VideoPlaybackState?>(null) }

    // The previous card must release its media before the next card binds to the shared player.
    // DisposableEffect setup runs after the old effects are disposed when Compose applies changes.
    DisposableEffect(uri, shared, lifecycle) {
        val player = shared?.value ?: ExoPlayer.Builder(context).build()
        val playback = VideoPlaybackState(player)
        val listener = object : Player.Listener {
            override fun onRenderedFirstFrame() {
                playback.firstFrameRendered = true
            }
            override fun onEvents(player: Player, events: Player.Events) {
                playback.updatePlayback()
            }
        }
        player.addListener(listener)
        player.apply {
            // Keyframe seeks avoid decoding forward through a long GOP on every scrub.
            setSeekParameters(SeekParameters.CLOSEST_SYNC)
            setMediaItem(MediaItem.fromUri(uri))
            repeatMode = Player.REPEAT_MODE_ONE
            volume = if (soundEnabled) 1f else 0f
            playWhenReady = lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
            prepare()
        }
        playback.updatePlayback()
        state = playback

        // Preserve the user's play intent even if the player was buffering at the time.
        var resumeOnStart = true
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP -> {
                    resumeOnStart = player.playWhenReady
                    player.pause()
                }
                Lifecycle.Event.ON_START -> if (resumeOnStart) player.play()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            player.removeListener(listener)
            if (shared == null) {
                player.release()
            } else {
                player.pause()
                player.clearMediaItems()
            }
        }
    }

    val playback = state
    LaunchedEffect(playback, soundEnabled) {
        playback?.player?.volume = if (soundEnabled) 1f else 0f
    }
    LaunchedEffect(playback) {
        if (playback == null) return@LaunchedEffect
        // Keep the scrubber smooth without waking the frame clock while paused or buffering.
        snapshotFlow { playback.isPlaying && !playback.scrubbing }.collectLatest { trackPosition ->
            if (trackPosition) {
                while (true) {
                    withFrameMillis {
                        if (!playback.scrubbing) playback.positionMs = playback.player.currentPosition
                    }
                }
            }
        }
    }
    return playback
}

/**
 * Remembers one [ExoPlayer] for a whole screen and provides it to every [rememberVideoPlaybackState]
 * beneath [content]. Released when the screen leaves composition.
 */
@OptIn(markerClass = [UnstableApi::class])
@Composable
internal fun WithSharedExoPlayer(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val player = remember(context) {
        lazy(LazyThreadSafetyMode.NONE) { ExoPlayer.Builder(context).build() }
    }
    DisposableEffect(player) {
        onDispose { if (player.isInitialized()) player.value.release() }
    }
    CompositionLocalProvider(LocalSharedExoPlayer provides player, content = content)
}

@OptIn(markerClass = [UnstableApi::class])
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
        factory = { ctx -> LayoutInflater.from(ctx).inflate(R.layout.view_video, null) as PlayerView },
        update = { it.player = state.player },
        onRelease = { it.player = null },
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
    val elapsedText = remember(position / 1000) { formatDuration(position) }
    val durationText = remember(duration) { formatDuration(duration) }
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = { playback.togglePlay() }) {
            Icon(
                imageVector = if (playback.playWhenReady) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                contentDescription = stringResource(if (playback.playWhenReady) R.string.cd_pause else R.string.cd_play),
                tint = tint,
            )
        }
        Text(
            text = elapsedText,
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
            text = durationText,
            style = MaterialTheme.typography.labelMedium,
            color = tint,
        )
        IconButton(onClick = onToggleSound) {
            Icon(
                imageVector = if (soundEnabled) Icons.AutoMirrored.Filled.VolumeUp else Icons.AutoMirrored.Filled.VolumeOff,
                contentDescription = stringResource(if (soundEnabled) R.string.cd_mute else R.string.cd_unmute),
                tint = tint,
            )
        }
    }
}
