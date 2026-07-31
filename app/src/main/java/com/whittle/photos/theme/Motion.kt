package com.whittle.photos.theme

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.spring

/**
 * One coherent motion language for the whole app, tuned for high-refresh (120 Hz) screens.
 *
 * The guiding idea: things should react *instantly* and settle *gently*. We lean on the
 * Material 3 "emphasized" easing, which front-loads the movement — most of the distance is
 * covered in the first third of the animation — so even a 300 ms transition reads as fast and
 * responsive, then eases to a calm stop instead of slamming or floating. Spatial motion
 * (things sliding/springing into place) uses springs so it tracks like a physical object and
 * never looks like a fixed-length clip; flat fades use short tweens.
 *
 * Durations are deliberately on the short side: on a 120 Hz panel a snappy UI is what makes the
 * device feel fast, while the easing keeps it from ever feeling abrupt.
 */
object Motion {
    /** Enters / reveals: quick to start, soft to land. */
    val EmphasizedDecelerate: Easing = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)

    /** Exits / dismissals: gentle to start, quick to leave. */
    val EmphasizedAccelerate: Easing = CubicBezierEasing(0.3f, 0f, 0.8f, 0.15f)

    /** Symmetric in-place changes (colour, size). */
    val Standard: Easing = CubicBezierEasing(0.2f, 0f, 0f, 1f)

    // Screen / large-surface transition durations.
    const val Enter = 340
    const val Exit = 260

    // Small UI changes (fades, colour shifts, label swaps).
    const val Fast = 200
    const val Faster = 140

    /**
     * Smooth, snappy spring for things that move into place (docks, cards settling, sheets).
     * Slightly under-damped so it has a hint of life without a distracting bounce, and stiff
     * enough to arrive quickly. Works for any animated type (Float, Offset, …).
     */
    fun <T> spatial(): SpringSpec<T> = spring(dampingRatio = 0.85f, stiffness = 600f)

    /** A livelier spring with a little overshoot, for celebratory / playful reveals. */
    fun <T> expressive(): SpringSpec<T> =
        spring(dampingRatio = 0.62f, stiffness = Spring.StiffnessMediumLow)
}
