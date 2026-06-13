package com.sift.photos.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.VolumeOff
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.sift.photos.SiftViewModel
import com.sift.photos.data.MediaItem
import com.sift.photos.theme.DeleteRed
import com.sift.photos.theme.KeepGreen
import com.sift.photos.theme.StampTextStyle
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

private val CardShape = RoundedCornerShape(30.dp)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SwipeDeckScreen(viewModel: SiftViewModel, onOpenBin: () -> Unit) {
    val ui by viewModel.state.collectAsStateWithLifecycle()
    val haptics = LocalHapticFeedback.current

    val controller = rememberCardController(
        key = ui.currentIndex,
        onKeep = {
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            viewModel.keepTop()
        },
        onDelete = {
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            viewModel.markTop()
        },
    )

    Scaffold(
        topBar = {
            DeckTopBar(
                binCount = ui.markedCount,
                onOpenBin = onOpenBin,
                reviewed = ui.reviewed,
                total = ui.total,
                remaining = ui.remaining,
                canUndo = ui.canUndo,
                onUndo = { viewModel.undo() },
            )
        },
        bottomBar = {
            DeckControls(
                enabled = !ui.isFinished && !ui.isLoading,
                onReject = { controller.flingAway(-1) },
                onAccept = { controller.flingAway(1) },
            )
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.Center,
        ) {
            when {
                ui.isLoading -> LoadingDeck()
                ui.isFinished -> EmptyState(
                    state = ui,
                    onOpenBin = onOpenBin,
                    onRefresh = { viewModel.refresh() },
                )
                else -> CardDeck(
                    media = ui.media,
                    currentIndex = ui.currentIndex,
                    controller = controller,
                    soundEnabled = ui.soundEnabled,
                    onToggleSound = { viewModel.toggleSound() },
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 18.dp, vertical = 10.dp),
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DeckTopBar(
    binCount: Int,
    onOpenBin: () -> Unit,
    reviewed: Int,
    total: Int,
    remaining: Int,
    canUndo: Boolean,
    onUndo: () -> Unit,
) {
    val progress by animateFloatAsState(
        targetValue = if (total == 0) 0f else reviewed.toFloat() / total,
        label = "progress",
    )
    Column(Modifier.background(MaterialTheme.colorScheme.background)) {
        CenterAlignedTopAppBar(
            navigationIcon = {
                BadgedBox(
                    badge = {
                        if (binCount > 0) {
                            Badge(
                                containerColor = DeleteRed,
                                contentColor = Color.White,
                            ) { Text("$binCount") }
                        }
                    },
                    modifier = Modifier.padding(start = 8.dp),
                ) {
                    FilledTonalIconButton(onClick = onOpenBin) {
                        Icon(Icons.Filled.Delete, contentDescription = "Open bin")
                    }
                }
            },
            title = {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = "Sift",
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                    Text(
                        text = if (total == 0) "No media" else "$remaining left",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            actions = {
                IconButton(onClick = onUndo, enabled = canUndo) {
                    Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = "Undo")
                }
            },
            colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                containerColor = Color.Transparent,
            ),
        )
        LinearProgressIndicator(
            progress = { progress },
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp)
                .height(4.dp)
                .clip(RoundedCornerShape(2.dp)),
            color = MaterialTheme.colorScheme.primary,
            trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
        )
        Spacer(Modifier.height(6.dp))
    }
}

@Composable
private fun CardDeck(
    media: List<MediaItem>,
    currentIndex: Int,
    controller: CardController,
    soundEnabled: Boolean,
    onToggleSound: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    Box(
        modifier = modifier.onSizeChanged { controller.size = it },
        contentAlignment = Alignment.Center,
    ) {
        val lastVisible = minOf(currentIndex + 2, media.lastIndex)
        for (i in lastVisible downTo currentIndex) {
            val item = media[i]
            val depth = i - currentIndex
            key(item.id) {
                if (depth == 0) {
                    TopCard(
                        item = item,
                        controller = controller,
                        soundEnabled = soundEnabled,
                        onToggleSound = onToggleSound,
                        dragScope = scope,
                    )
                } else {
                    BackgroundCard(item = item, depth = depth)
                }
            }
        }
    }
}

@Composable
private fun BackgroundCard(item: MediaItem, depth: Int) {
    val scale by animateFloatAsState(
        targetValue = 1f - depth * 0.055f,
        animationSpec = spring(stiffness = Spring.StiffnessLow),
        label = "bgScale",
    )
    val offsetY by animateDpAsState(
        targetValue = (depth * 16).dp,
        animationSpec = spring(stiffness = Spring.StiffnessLow),
        label = "bgOffset",
    )
    MediaCard(
        item = item,
        isTop = false,
        soundEnabled = false,
        onToggleSound = {},
        elevation = 2.dp,
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                translationY = offsetY.toPx()
            },
    )
}

@Composable
private fun TopCard(
    item: MediaItem,
    controller: CardController,
    soundEnabled: Boolean,
    onToggleSound: () -> Unit,
    dragScope: CoroutineScope,
) {
    val appear = remember { Animatable(0.94f) }
    LaunchedEffect(Unit) {
        appear.animateTo(
            1f,
            spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
        )
    }

    val progress = controller.progress

    MediaCard(
        item = item,
        isTop = true,
        soundEnabled = soundEnabled,
        onToggleSound = onToggleSound,
        elevation = 12.dp,
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer {
                val o = controller.offset.value
                val width = controller.size.width.takeIf { it > 0 } ?: 1
                translationX = o.x
                translationY = o.y
                rotationZ = (o.x / width) * 12f
                scaleX = appear.value
                scaleY = appear.value
            }
            .pointerInput(controller) {
                detectDragGestures(
                    onDrag = { change, dragAmount ->
                        change.consume()
                        dragScope.launch { controller.drag(dragAmount) }
                    },
                    onDragEnd = { controller.onDragEnd() },
                    onDragCancel = { controller.onDragEnd() },
                )
            },
    ) {
        val tint = if (progress >= 0f) KeepGreen else DeleteRed
        Box(
            Modifier
                .matchParentSize()
                .background(tint.copy(alpha = 0.30f * abs(progress))),
        )
        SwipeStamp(
            text = "KEEP",
            icon = Icons.Filled.Check,
            color = KeepGreen,
            alpha = progress.coerceAtLeast(0f),
            alignment = Alignment.TopStart,
            rotation = -16f,
        )
        SwipeStamp(
            text = "DELETE",
            icon = Icons.Filled.Delete,
            color = DeleteRed,
            alpha = (-progress).coerceAtLeast(0f),
            alignment = Alignment.TopEnd,
            rotation = 16f,
        )
    }
}

@Composable
private fun MediaCard(
    item: MediaItem,
    isTop: Boolean,
    soundEnabled: Boolean,
    onToggleSound: () -> Unit,
    elevation: Dp,
    modifier: Modifier = Modifier,
    overlay: @Composable BoxScope.() -> Unit = {},
) {
    Surface(
        modifier = modifier,
        shape = CardShape,
        shadowElevation = elevation,
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
    ) {
        Box(Modifier.fillMaxSize()) {
            // Blurred, cropped backdrop fills the card so aspect-ratio letterboxing
            // never shows empty bars.
            AsyncImage(
                model = item.uri,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .matchParentSize()
                    .blur(30.dp),
            )
            Box(Modifier.matchParentSize().background(Color.Black.copy(alpha = 0.20f)))

            // Foreground: the media itself, in its true aspect ratio.
            if (item.isVideo && isTop) {
                VideoPlayer(
                    uri = item.uri,
                    soundEnabled = soundEnabled,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                AsyncImage(
                    model = item.uri,
                    contentDescription = item.displayName,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize(),
                )
            }

            if (isTop) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(170.dp)
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Transparent, Color.Black.copy(alpha = 0.64f)),
                            ),
                        ),
                )
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(18.dp),
                ) {
                    if (item.isVideo) {
                        DurationPill(item.durationMs)
                        Spacer(Modifier.height(8.dp))
                    }
                    Text(
                        text = item.displayName,
                        style = MaterialTheme.typography.titleMedium,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val subtitle = mediaSubtitle(item)
                    if (subtitle.isNotEmpty()) {
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color.White.copy(alpha = 0.82f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (item.isVideo) {
                    SoundButton(
                        soundEnabled = soundEnabled,
                        onToggle = onToggleSound,
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(16.dp),
                    )
                }
            }

            overlay()
        }
    }
}

@Composable
private fun DurationPill(durationMs: Long) {
    Row(
        modifier = Modifier
            .background(Color.Black.copy(alpha = 0.5f), RoundedCornerShape(50))
            .padding(horizontal = 9.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            Icons.Filled.PlayArrow,
            contentDescription = null,
            tint = Color.White,
            modifier = Modifier.size(15.dp),
        )
        Spacer(Modifier.size(4.dp))
        Text(formatDuration(durationMs), color = Color.White, style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
private fun SoundButton(
    soundEnabled: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = onToggle,
        shape = CircleShape,
        color = Color.Black.copy(alpha = 0.5f),
        modifier = modifier.size(46.dp),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = if (soundEnabled) Icons.Filled.VolumeUp else Icons.Filled.VolumeOff,
                contentDescription = if (soundEnabled) "Mute" else "Unmute",
                tint = Color.White,
                modifier = Modifier.size(22.dp),
            )
        }
    }
}

@Composable
private fun BoxScope.SwipeStamp(
    text: String,
    icon: ImageVector,
    color: Color,
    alpha: Float,
    alignment: Alignment,
    rotation: Float,
) {
    if (alpha <= 0.02f) return
    Row(
        modifier = Modifier
            .align(alignment)
            .padding(24.dp)
            .graphicsLayer {
                rotationZ = rotation
                this.alpha = alpha.coerceIn(0f, 1f)
            }
            .border(width = 4.dp, color = color, shape = RoundedCornerShape(14.dp))
            .background(color.copy(alpha = 0.18f), RoundedCornerShape(14.dp))
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(28.dp))
        Text(text, color = color, style = StampTextStyle)
    }
}

@Composable
private fun DeckControls(
    enabled: Boolean,
    onReject: () -> Unit,
    onAccept: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.background)
            .navigationBarsPadding()
            .padding(start = 24.dp, end = 24.dp, top = 10.dp, bottom = 18.dp),
        horizontalArrangement = Arrangement.spacedBy(40.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CircleActionButton(
            icon = Icons.Filled.Delete,
            contentDescription = "Mark for deletion",
            accent = DeleteRed,
            size = 66.dp,
            enabled = enabled,
            onClick = onReject,
        )
        CircleActionButton(
            icon = Icons.Filled.Check,
            contentDescription = "Keep",
            accent = KeepGreen,
            size = 74.dp,
            enabled = enabled,
            onClick = onAccept,
        )
    }
}

@Composable
private fun CircleActionButton(
    icon: ImageVector,
    contentDescription: String,
    accent: Color,
    size: Dp,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    FilledTonalIconButton(
        onClick = onClick,
        enabled = enabled,
        shape = CircleShape,
        colors = IconButtonDefaults.filledTonalIconButtonColors(
            containerColor = accent.copy(alpha = 0.18f),
            contentColor = accent,
        ),
        modifier = Modifier.size(size),
    ) {
        Icon(icon, contentDescription = contentDescription, modifier = Modifier.size(size * 0.42f))
    }
}

@Composable
private fun LoadingDeck() {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(18.dp),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            shape = CardShape,
            color = MaterialTheme.colorScheme.surfaceContainerHighest,
            shadowElevation = 6.dp,
        ) {
            Box(contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
            }
        }
    }
}

private val DateFormatter = SimpleDateFormat("d MMM yyyy", Locale.getDefault())

private fun mediaSubtitle(item: MediaItem): String {
    val parts = ArrayList<String>(2)
    item.bucketName?.takeIf { it.isNotBlank() }?.let { parts += it }
    if (item.dateAddedSeconds > 0) {
        parts += DateFormatter.format(Date(item.dateAddedSeconds * 1000))
    }
    return parts.joinToString("   ·   ")
}

private fun formatDuration(durationMs: Long): String {
    val totalSeconds = durationMs / 1000
    val minutes = totalSeconds / 60
    val seconds = totalSeconds % 60
    return "%d:%02d".format(minutes, seconds)
}
