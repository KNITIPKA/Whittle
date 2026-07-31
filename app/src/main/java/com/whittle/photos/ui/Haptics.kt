package com.whittle.photos.ui

import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalView

/** App-wide haptics master switch, provided from settings near the root. */
val LocalHapticsEnabled = staticCompositionLocalOf { true }

/**
 * Small, tasteful haptics tuned for modern Android. Uses the platform [View] feedback
 * constants (rather than Compose's two-value `HapticFeedbackType`) so we get the crisp
 * tick / confirm / reject effects on devices that support rich haptics — e.g. the
 * Pixel 9a — and gracefully fall back to older constants elsewhere. The plain
 * `performHapticFeedback` call still respects the user's system haptics setting.
 */
class AppHaptics(private val view: View, private val enabled: Boolean) {

    /** A light tick — grabbing a card, a keep/favorite landing, the date scrubber crossing a month. */
    fun tick() {
        if (!enabled) return
        if (Build.VERSION.SDK_INT >= 36) {
            try {
                val vibrator = view.context.getSystemService(Vibrator::class.java)
                if (vibrator != null && vibrator.areEnvelopeEffectsSupported()) {
                    // A very short, crisp, low-intensity click (PWLE envelope)
                    val effect = VibrationEffect.BasicEnvelopeBuilder()
                        .setInitialSharpness(0.9f)
                        .addControlPoint(0.35f, 0.9f, 10)
                        .addControlPoint(0.0f, 0.0f, 15)
                        .build()
                    vibrator.vibrate(effect)
                    return
                }
            } catch (e: Exception) {
                // fall back
            }
        }
        val constant = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            HapticFeedbackConstants.SEGMENT_TICK
        } else {
            HapticFeedbackConstants.CLOCK_TICK
        }
        view.performHapticFeedback(constant)
    }

    /** A single firm thunk — a delete commit. A clean thunk, not a buzzy "rejection" pattern. */
    fun heavy() {
        if (!enabled) return
        if (Build.VERSION.SDK_INT >= 36) {
            try {
                val vibrator = view.context.getSystemService(Vibrator::class.java)
                if (vibrator != null && vibrator.areEnvelopeEffectsSupported()) {
                    // A firm, slightly longer thunk with a clean decay (PWLE envelope)
                    val effect = VibrationEffect.BasicEnvelopeBuilder()
                        .setInitialSharpness(0.5f)
                        .addControlPoint(0.7f, 0.6f, 25)
                        .addControlPoint(0.7f, 0.5f, 15)
                        .addControlPoint(0.0f, 0.0f, 30)
                        .build()
                    vibrator.vibrate(effect)
                    return
                }
            } catch (e: Exception) {
                // fall back
            }
        }
        view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
    }

    /** A special wavy, bouncy haptic for a favorite commit. */
    fun favorite() {
        if (!enabled) return
        if (Build.VERSION.SDK_INT >= 36) {
            try {
                val vibrator = view.context.getSystemService(Vibrator::class.java)
                if (vibrator != null && vibrator.areEnvelopeEffectsSupported()) {
                    // A double tactile pulse (tick-tack) that mimics a sparkling or double-click effect
                    val effect = VibrationEffect.BasicEnvelopeBuilder()
                        .setInitialSharpness(0.8f)
                        .addControlPoint(0.4f, 0.8f, 15)
                        .addControlPoint(0.1f, 0.4f, 20)
                        .addControlPoint(0.5f, 0.8f, 15)
                        .addControlPoint(0.0f, 0.0f, 25)
                        .build()
                    vibrator.vibrate(effect)
                    return
                }
            } catch (e: Exception) {
                // fall back
            }
        }
        view.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
    }

    /** A reverse-feeling haptic for undo / return. */
    fun undo() {
        if (!enabled) return
        if (Build.VERSION.SDK_INT >= 36) {
            try {
                val vibrator = view.context.getSystemService(Vibrator::class.java)
                if (vibrator != null && vibrator.areEnvelopeEffectsSupported()) {
                    // A soft reverse-swell tactile vibration
                    val effect = VibrationEffect.BasicEnvelopeBuilder()
                        .setInitialSharpness(0.2f)
                        .addControlPoint(0.1f, 0.2f, 20)
                        .addControlPoint(0.5f, 0.7f, 25)
                        .addControlPoint(0.0f, 0.0f, 15)
                        .build()
                    vibrator.vibrate(effect)
                    return
                }
            } catch (e: Exception) {
                // fall back
            }
        }
        view.performHapticFeedback(HapticFeedbackConstants.GESTURE_END)
    }
}

@Composable
fun rememberAppHaptics(): AppHaptics {
    val view = LocalView.current
    val enabled = LocalHapticsEnabled.current
    return remember(view, enabled) { AppHaptics(view, enabled) }
}
