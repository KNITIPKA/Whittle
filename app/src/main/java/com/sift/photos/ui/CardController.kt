package com.sift.photos.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.spring
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** How far (as a fraction of card width) the user must drag to commit a swipe. */
private const val DismissFraction = 0.30f

/**
 * Holds the live drag/animation state for the top card and exposes programmatic
 * fling actions so the on-screen buttons can drive the same animation.
 */
class CardController(private val scope: CoroutineScope) {

    val offset = Animatable(Offset.Zero, Offset.VectorConverter)

    var size by mutableStateOf(IntSize.Zero)
    var onKeep: () -> Unit = {}
    var onDelete: () -> Unit = {}

    var isLeaving by mutableStateOf(false)
        private set

    /** Signed progress toward a commit: +1 fully "keep", -1 fully "delete". */
    val progress: Float
        get() {
            val width = size.width
            if (width <= 0) return 0f
            return (offset.value.x / (width * DismissFraction)).coerceIn(-1f, 1f)
        }

    suspend fun drag(delta: Offset) {
        if (isLeaving) return
        offset.snapTo(offset.value + delta)
    }

    fun onDragEnd() {
        val width = size.width
        if (width <= 0) return
        val x = offset.value.x
        when {
            x > width * DismissFraction -> flingAway(direction = 1)
            x < -width * DismissFraction -> flingAway(direction = -1)
            else -> springBack()
        }
    }

    fun flingAway(direction: Int) {
        if (isLeaving) return
        isLeaving = true
        scope.launch {
            val width = if (size.width > 0) size.width.toFloat() else 1200f
            offset.animateTo(
                targetValue = Offset(direction * width * 1.6f, offset.value.y + 90f),
                animationSpec = spring(
                    dampingRatio = 0.9f,
                    stiffness = Spring.StiffnessMedium,
                ),
            )
            if (direction > 0) onKeep() else onDelete()
        }
    }

    private fun springBack() {
        scope.launch {
            offset.animateTo(
                targetValue = Offset.Zero,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioMediumBouncy,
                    stiffness = Spring.StiffnessLow,
                ),
            )
        }
    }
}

@Composable
fun rememberCardController(
    key: Any?,
    onKeep: () -> Unit,
    onDelete: () -> Unit,
): CardController {
    val scope = rememberCoroutineScope()
    // A new controller (and fresh offset) is created for every new top card.
    return remember(key) { CardController(scope) }.also {
        it.onKeep = onKeep
        it.onDelete = onDelete
    }
}
