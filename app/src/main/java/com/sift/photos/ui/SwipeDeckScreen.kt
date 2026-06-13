package com.sift.photos.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.sift.photos.SiftUiState
import com.sift.photos.SiftViewModel
import com.sift.photos.data.PhotoItem
import com.sift.photos.theme.DeleteRed
import com.sift.photos.theme.KeepGreen
import com.sift.photos.theme.StampTextStyle
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlinx.coroutines.launch

private val CardShape = RoundedCornerShape(28.dp)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SwipeDeckScreen(viewModel: SiftViewModel) {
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
            viewModel.deleteTop()
        },
    )

    Scaffold(
        topBar = {
            DeckTopBar(
                reviewed = ui.reviewed,
                total = ui.total,
                remaining = ui.remaining,
                canUndo = ui.canUndo,
                onUndo = { viewModel.undo() },
            )
        },
        bottomBar = {
            DeckControls(
                markedCount = ui.markedCount,
                enabled = !ui.isFinished && !ui.isLoading,
                onReject = { controller.flingAway(-1) },
                onAccept = { controller.flingAway(1) },
                onDeleteMarked = { viewModel.requestDeleteMarked() },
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
                    onDeleteMarked = { viewModel.requestDeleteMarked() },
                    onRefresh = { viewModel.refresh() },
                )
                else -> CardDeck(
                    photos = ui.photos,
                    currentIndex = ui.currentIndex,
                    controller = controller,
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
            title = {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = "Sift",
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                    Text(
                        text = if (total == 0) "No photos" else "$remaining left",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            actions = {
                TextButton(onClick = onUndo, enabled = canUndo) {
                    Text("Undo")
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
        Spacer(Modifier.height(4.dp))
    }
}

@Composable
private fun CardDeck(
    photos: List<PhotoItem>,
    currentIndex: Int,
    controller: CardController,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    Box(
        modifier = modifier.onSizeChanged { controller.size = it },
        contentAlignment = Alignment.Center,
    ) {
        val lastVisible = minOf(currentIndex + 2, photos.lastIndex)
        for (i in lastVisible downTo currentIndex) {
            val photo = photos[i]
            val depth = i - currentIndex
            key(photo.id) {
                if (depth == 0) {
                    TopCard(photo = photo, controller = controller, dragScope = scope)
                } else {
                    BackgroundCard(photo = photo, depth = depth)
                }
            }
        }
    }
}

@Composable
private fun BackgroundCard(photo: PhotoItem, depth: Int) {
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
    PhotoCard(
        photo = photo,
        showCaption = false,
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
    photo: PhotoItem,
    controller: CardController,
    dragScope: kotlinx.coroutines.CoroutineScope,
) {
    val appear = remember { Animatable(0.94f) }
    androidx.compose.runtime.LaunchedEffect(Unit) {
        appear.animateTo(
            1f,
            spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
        )
    }

    val progress = controller.progress

    PhotoCard(
        photo = photo,
        showCaption = true,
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
        // Directional colour wash.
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
private fun PhotoCard(
    photo: PhotoItem,
    showCaption: Boolean,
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
            AsyncImage(
                model = ImageRequest.Builder(LocalContext.current)
                    .data(photo.uri)
                    .crossfade(true)
                    .build(),
                contentDescription = photo.displayName,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )

            if (showCaption) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(150.dp)
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Transparent, Color.Black.copy(alpha = 0.60f)),
                            ),
                        ),
                )
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(20.dp),
                ) {
                    Text(
                        text = photo.displayName,
                        style = MaterialTheme.typography.titleMedium,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val subtitle = photoSubtitle(photo)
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
            }

            overlay()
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
    markedCount: Int,
    enabled: Boolean,
    onReject: () -> Unit,
    onAccept: () -> Unit,
    onDeleteMarked: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.background)
            .navigationBarsPadding()
            .padding(horizontal = 24.dp, vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(36.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CircleActionButton(
                icon = Icons.Filled.Delete,
                contentDescription = "Mark for deletion",
                color = DeleteRed,
                size = 64.dp,
                enabled = enabled,
                onClick = onReject,
            )
            CircleActionButton(
                icon = Icons.Filled.Check,
                contentDescription = "Keep",
                color = KeepGreen,
                size = 72.dp,
                enabled = enabled,
                onClick = onAccept,
            )
        }

        AnimatedVisibility(
            visible = markedCount > 0,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut(),
        ) {
            Column {
                Spacer(Modifier.height(16.dp))
                Button(
                    onClick = onDeleteMarked,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(54.dp),
                    shape = RoundedCornerShape(18.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = DeleteRed,
                        contentColor = Color.White,
                    ),
                    contentPadding = PaddingValues(horizontal = 20.dp),
                ) {
                    Icon(Icons.Filled.Delete, contentDescription = null, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.size(10.dp))
                    Text(
                        text = "Move $markedCount ${if (markedCount == 1) "photo" else "photos"} to Bin",
                        style = MaterialTheme.typography.titleMedium,
                    )
                }
            }
        }
    }
}

@Composable
private fun CircleActionButton(
    icon: ImageVector,
    contentDescription: String,
    color: Color,
    size: Dp,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surface,
        shadowElevation = 6.dp,
        border = BorderStroke(1.5.dp, color.copy(alpha = if (enabled) 0.55f else 0.18f)),
        modifier = Modifier.size(size),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = if (enabled) color else color.copy(alpha = 0.35f),
                modifier = Modifier.size(size * 0.42f),
            )
        }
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

private fun photoSubtitle(photo: PhotoItem): String {
    val parts = ArrayList<String>(2)
    photo.bucketName?.takeIf { it.isNotBlank() }?.let { parts += it }
    if (photo.dateAddedSeconds > 0) {
        parts += DateFormatter.format(Date(photo.dateAddedSeconds * 1000))
    }
    return parts.joinToString("   ·   ")
}
