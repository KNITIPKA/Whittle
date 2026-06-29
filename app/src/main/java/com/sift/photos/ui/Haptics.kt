package com.sift.photos.ui

import android.os.Build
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
        val constant = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            HapticFeedbackConstants.SEGMENT_TICK
        } else {
            HapticFeedbackConstants.CLOCK_TICK
        }
        view.performHapticFeedback(constant)
    }

    /** A single firm press — a delete commit. A clean thunk, not a buzzy "rejection" pattern. */
    fun heavy() {
        if (!enabled) return
        view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
    }
}

@Composable
fun rememberAppHaptics(): AppHaptics {
    val view = LocalView.current
    val enabled = LocalHapticsEnabled.current
    return remember(view, enabled) { AppHaptics(view, enabled) }
}
