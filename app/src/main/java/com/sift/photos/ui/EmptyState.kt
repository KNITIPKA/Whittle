package com.sift.photos.ui

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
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
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.sift.photos.SiftUiState
import com.sift.photos.theme.DeleteRed

private enum class DoneKind { Empty, Sorted, CaughtUp }

@Composable
fun EmptyState(
    state: SiftUiState,
    onDeleteMarked: () -> Unit,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val kind = when {
        state.total == 0 -> DoneKind.Empty
        state.markedCount > 0 -> DoneKind.Sorted
        else -> DoneKind.CaughtUp
    }

    val appear by animateFloatAsState(
        targetValue = 1f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioLowBouncy, stiffness = Spring.StiffnessLow),
        label = "doneAppear",
    )

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        HeroBadge(kind = kind, modifier = Modifier.scale(0.85f + 0.15f * appear))

        Spacer(Modifier.height(28.dp))

        Text(
            text = when (kind) {
                DoneKind.Empty -> "No photos yet"
                DoneKind.Sorted -> "All sorted!"
                DoneKind.CaughtUp -> "All caught up"
            },
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center,
        )

        Spacer(Modifier.height(10.dp))

        Text(
            text = when (kind) {
                DoneKind.Empty -> "When you add photos to this device, they'll appear here ready to sort."
                DoneKind.Sorted -> "You've reviewed every photo. Send the marked ones to the bin whenever you're ready."
                DoneKind.CaughtUp -> "Nothing left to review. New photos will show up here automatically."
            },
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )

        if (kind != DoneKind.Empty) {
            Spacer(Modifier.height(24.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                StatChip(value = state.reviewed, label = "Reviewed")
                StatChip(value = state.keptCount, label = "Kept")
                if (state.markedCount > 0) {
                    StatChip(value = state.markedCount, label = "Marked")
                } else if (state.trashedTotal > 0) {
                    StatChip(value = state.trashedTotal, label = "Binned")
                }
            }
        }

        Spacer(Modifier.height(36.dp))

        when (kind) {
            DoneKind.Sorted -> {
                Button(
                    onClick = onDeleteMarked,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(56.dp),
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
                        text = "Move ${state.markedCount} ${if (state.markedCount == 1) "photo" else "photos"} to Bin",
                        style = MaterialTheme.typography.titleMedium,
                    )
                }
                Spacer(Modifier.height(4.dp))
                TextButton(onClick = onRefresh) {
                    Text("Review again", style = MaterialTheme.typography.titleMedium)
                }
            }

            DoneKind.CaughtUp, DoneKind.Empty -> {
                OutlinedButton(
                    onClick = onRefresh,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(56.dp),
                    shape = RoundedCornerShape(18.dp),
                ) {
                    Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.size(10.dp))
                    Text("Refresh", style = MaterialTheme.typography.titleMedium)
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
private fun StatChip(value: Int, label: String) {
    Column(
        modifier = Modifier
            .background(
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                shape = RoundedCornerShape(18.dp),
            )
            .padding(horizontal = 20.dp, vertical = 12.dp),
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
        )
    }
}
