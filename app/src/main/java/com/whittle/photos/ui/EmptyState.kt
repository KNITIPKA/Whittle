package com.whittle.photos.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.whittle.photos.R
import com.whittle.photos.WhittleUiState
import com.whittle.photos.theme.Motion

private enum class DoneKind { Empty, Sorted, CaughtUp }

@Composable
fun EmptyState(
    state: WhittleUiState,
    onOpenBin: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val kind = when {
        state.total == 0 -> DoneKind.Empty
        state.markedCount > 0 -> DoneKind.Sorted
        else -> DoneKind.CaughtUp
    }

    // Entrance: the badge springs up from slightly small when the screen appears.
    // (Must start at 0 and animate to 1 — animateFloatAsState with a constant target
    // starts *at* the target, which silently skipped this animation before.)
    val appear = remember { Animatable(0f) }
    LaunchedEffect(Unit) { appear.animateTo(1f, Motion.expressive()) }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        HeroBadge(kind = kind, modifier = Modifier.scale(0.85f + 0.15f * appear.value))

        Spacer(Modifier.height(28.dp))

        Text(
            text = stringResource(
                when (kind) {
                    DoneKind.Empty -> R.string.done_album_empty_title
                    DoneKind.Sorted -> R.string.done_sorted_title
                    DoneKind.CaughtUp -> R.string.done_caught_up_title
                },
            ),
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center,
        )

        Spacer(Modifier.height(10.dp))

        Text(
            text = stringResource(
                when (kind) {
                    DoneKind.Empty -> R.string.done_album_empty_body
                    DoneKind.Sorted -> R.string.done_sorted_body
                    DoneKind.CaughtUp -> R.string.done_caught_up_body
                },
            ),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )

        if (kind != DoneKind.Empty) {
            Spacer(Modifier.height(24.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                StatChip(value = state.reviewed, label = stringResource(R.string.stat_reviewed), modifier = Modifier.weight(1f))
                StatChip(value = state.keptCount, label = stringResource(R.string.stat_kept), modifier = Modifier.weight(1f))
                if (state.markedCount > 0) {
                    StatChip(value = state.markedCount, label = stringResource(R.string.stat_marked), modifier = Modifier.weight(1f))
                } else if (state.trashedTotal > 0) {
                    StatChip(value = state.trashedTotal, label = stringResource(R.string.stat_deleted), modifier = Modifier.weight(1f))
                }
            }
        }

        Spacer(Modifier.height(36.dp))

        when (kind) {
            DoneKind.Sorted -> {
                Button(
                    onClick = onOpenBin,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(56.dp),
                    shape = RoundedCornerShape(18.dp),
                    contentPadding = PaddingValues(horizontal = 20.dp),
                ) {
                    Icon(Icons.Filled.Delete, contentDescription = null, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.size(10.dp))
                    Text(
                        text = stringResource(R.string.done_open_bin, state.markedCount),
                        style = MaterialTheme.typography.titleMedium,
                    )
                }
                Spacer(Modifier.height(4.dp))
                TextButton(onClick = onBack) {
                    Text(stringResource(R.string.done_back_to_albums), style = MaterialTheme.typography.titleMedium)
                }
            }

            DoneKind.CaughtUp, DoneKind.Empty -> {
                Button(
                    onClick = onBack,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(56.dp),
                    shape = RoundedCornerShape(18.dp),
                ) {
                    Text(stringResource(R.string.done_back_to_albums), style = MaterialTheme.typography.titleMedium)
                }
            }
        }
    }
}

@Composable
private fun HeroBadge(kind: DoneKind, modifier: Modifier = Modifier) {
    val positive = kind != DoneKind.Empty
    Box(
        modifier = modifier
            .size(128.dp)
            .background(
                brush = if (positive) {
                    Brush.linearGradient(
                        listOf(
                            MaterialTheme.colorScheme.primary,
                            MaterialTheme.colorScheme.tertiary,
                        ),
                    )
                } else {
                    Brush.linearGradient(
                        listOf(
                            MaterialTheme.colorScheme.surfaceContainerHigh,
                            MaterialTheme.colorScheme.surfaceContainerHighest,
                        ),
                    )
                },
                shape = CircleShape,
            ),
        contentAlignment = Alignment.Center,
    ) {
        if (positive) {
            Icon(
                imageVector = Icons.Filled.Check,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.size(64.dp),
            )
        } else {
            val glyphColor = MaterialTheme.colorScheme.onSurfaceVariant
            Canvas(modifier = Modifier.size(64.dp)) {
                val stroke = Stroke(width = size.minDimension * 0.06f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                val inset = size.minDimension * 0.12f
                // photo frame
                drawRoundRect(
                    color = glyphColor,
                    topLeft = Offset(inset, inset),
                    size = androidx.compose.ui.geometry.Size(size.width - inset * 2, size.height - inset * 2),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(size.minDimension * 0.14f),
                    style = stroke,
                )
                // sun
                drawCircle(
                    color = glyphColor,
                    radius = size.minDimension * 0.08f,
                    center = Offset(size.width * 0.38f, size.height * 0.38f),
                )
                // mountains
                val path = Path().apply {
                    moveTo(size.width * 0.20f, size.height * 0.74f)
                    lineTo(size.width * 0.42f, size.height * 0.48f)
                    lineTo(size.width * 0.56f, size.height * 0.62f)
                    lineTo(size.width * 0.66f, size.height * 0.50f)
                    lineTo(size.width * 0.80f, size.height * 0.74f)
                }
                drawPath(path, color = glyphColor, style = stroke)
            }
        }
    }
}

@Composable
private fun StatChip(value: Int, label: String, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .background(
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                shape = RoundedCornerShape(18.dp),
            )
            .padding(horizontal = 8.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = value.toString(),
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            textAlign = TextAlign.Center,
        )
    }
}
