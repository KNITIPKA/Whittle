package com.whittle.photos.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.whittle.photos.R
import kotlin.math.roundToInt
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** The animatable state of one splash card: position, rotation and opacity. */
private class CardAnim(x: Float, y: Float, rot: Float) {
    val x = Animatable(x)
    val y = Animatable(y)
    val rot = Animatable(rot)
    val alpha = Animatable(1f)
}

/**
 * Launch animation: three swipe cards held in a slightly-fanned stack while the app warms up
 * ([isReady] == false). Once ready, each card first squares up to centre, then flies off in its
 * swipe direction (green → right, red → left, yellow → up), and [onFinished] reveals the app.
 *
 * The stack is held for the whole warm-up, so on a slow phone the cards wait longer and on a
 * fast one they leave almost immediately. [speed] scales the exit choreography: 1 = the full
 * ~1 s flourish; smaller values play the exact same motion proportionally quicker — used when
 * the app loaded fast, so a fast phone gets a fast launch instead of waiting on the animation.
 */
@Composable
fun WhittleSplash(isReady: Boolean, onFinished: () -> Unit, speed: Float = 1f) {
    val density = LocalDensity.current
    val cfg = LocalConfiguration.current
    val offX = with(density) { (cfg.screenWidthDp.dp + 200.dp).toPx() }
    val offY = with(density) { (cfg.screenHeightDp.dp + 200.dp).toPx() }

    // Starting "fanned" stack: green square in the centre, red and yellow tucked under at an angle.
    val green = remember { CardAnim(0f, 0f, 0f) }
    val red = remember { CardAnim(with(density) { (-18).dp.toPx() }, with(density) { (-10).dp.toPx() }, -7f) }
    val yellow = remember { CardAnim(with(density) { 10.dp.toPx() }, with(density) { (-26).dp.toPx() }, 8f) }
    val titleAlpha = remember { Animatable(1f) }

    LaunchedEffect(isReady) {
        if (!isReady) return@LaunchedEffect
        val easeOut = FastOutSlowInEasing   // square-up to centre
        val easeIn = FastOutLinearInEasing  // fly off screen
        // Every duration and gap runs through this, so the choreography compresses uniformly.
        fun t(ms: Int): Int = (ms * speed).roundToInt().coerceAtLeast(1)

        // 1) green — straight out to the right
        launch { green.rot.animateTo(24f, tween(t(300), easing = easeIn)) }
        launch { green.alpha.animateTo(0f, tween(t(300), easing = easeIn)) }
        launch { green.x.animateTo(offX, tween(t(300), easing = easeIn)) }

        // 2) while green flies, red squares up to centre, then flies left
        delay(t(130).toLong())
        coroutineScope {
            launch { red.y.animateTo(0f, tween(t(200), easing = easeOut)) }
            launch { red.rot.animateTo(0f, tween(t(200), easing = easeOut)) }
            red.x.animateTo(0f, tween(t(200), easing = easeOut))
        }
        launch { red.rot.animateTo(-26f, tween(t(290), easing = easeIn)) }
        launch { red.alpha.animateTo(0f, tween(t(290), easing = easeIn)) }
        launch { red.x.animateTo(-offX, tween(t(290), easing = easeIn)) }

        // 3) while red flies, yellow squares up, then flies up; then reveal the app
        delay(t(130).toLong())
        coroutineScope {
            launch { yellow.x.animateTo(0f, tween(t(200), easing = easeOut)) }
            launch { yellow.rot.animateTo(0f, tween(t(200), easing = easeOut)) }
            yellow.y.animateTo(0f, tween(t(200), easing = easeOut))
        }
        launch { titleAlpha.animateTo(0f, tween(t(220))) }
        launch { yellow.alpha.animateTo(0f, tween(t(340), easing = easeIn)) }
        yellow.y.animateTo(-offY, tween(t(340), easing = easeIn))

        onFinished()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            // Follows the app theme: white in light, dark in dark, black in OLED.
            .background(MaterialTheme.colorScheme.background)
            // Swallow touches so nothing leaks to the app composing underneath the splash.
            .pointerInput(Unit) {
                awaitPointerEventScope { while (true) { awaitPointerEvent().changes.forEach { it.consume() } } }
            },
        contentAlignment = Alignment.Center,
    ) {
        SplashCard(yellow, Brush.linearGradient(listOf(Color(0xFFF6C95A), Color(0xFFE0A21F))))
        SplashCard(red, Brush.linearGradient(listOf(Color(0xFFEE6760), Color(0xFFD33D35))))
        SplashCard(green, Brush.linearGradient(listOf(Color(0xFF43C488), Color(0xFF23A268))))
        Text(
            text = stringResource(R.string.app_name),
            color = MaterialTheme.colorScheme.onBackground,
            fontSize = 28.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 64.dp)
                .graphicsLayer { alpha = titleAlpha.value },
        )
    }
}

@Composable
private fun SplashCard(a: CardAnim, brush: Brush) {
    Box(
        Modifier
            .graphicsLayer {
                translationX = a.x.value
                translationY = a.y.value
                rotationZ = a.rot.value
                alpha = a.alpha.value
            }
            .size(140.dp, 186.dp)
            .shadow(20.dp, RoundedCornerShape(26.dp))
            .clip(RoundedCornerShape(26.dp))
            .background(brush),
    )
}
