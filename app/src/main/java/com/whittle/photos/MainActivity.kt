package com.whittle.photos

import android.app.Activity
import android.content.Intent
import android.content.pm.ActivityInfo
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.Display
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import android.util.Log
import com.whittle.photos.theme.WhittleTheme
import com.whittle.photos.ui.Route
import com.whittle.photos.ui.LocalHapticsEnabled
import com.whittle.photos.ui.WhittleApp
import com.whittle.photos.ui.WhittleSplash
import com.whittle.photos.ui.hasMediaAccess
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/** Minimum time the splash stack is held, so the cards are visible even on a fast phone. */
private const val MIN_SPLASH_HOLD = 250L
/** Never hold the splash longer than this, even if the library is huge / never finishes loading. */
private const val MAX_SPLASH_WAIT = 4000L
/** Loads faster than this count as a "fast open": the card exit plays compressed. */
private const val FAST_OPEN_MS = 700L
/** How much the splash exit is compressed on a fast open (fraction of the full durations). */
private const val FAST_SPLASH_SPEED = 0.55f

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()   // system splash until the first Compose frame (no white flash)
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setHdrModeEnabled(false)
        requestHighRefreshRate()

        setContent {
            val viewModel: WhittleViewModel = viewModel()
            val settings by viewModel.settings.collectAsStateWithLifecycle()
            WhittleTheme(
                themeMode = settings.themeMode,
                dynamicColor = settings.dynamicColor,
                darkStyle = settings.darkStyle,
            ) {
                CompositionLocalProvider(LocalHapticsEnabled provides settings.hapticsEnabled) {
                    val context = LocalContext.current
                    var showSplash by rememberSaveable { mutableStateOf(true) }
                    var ready by remember { mutableStateOf(false) }
                    var splashSpeed by remember { mutableFloatStateOf(1f) }

                    LaunchedEffect(Unit) {
                        val start = SystemClock.uptimeMillis()
                        // Hold the cards while the first library load runs — so a slow phone (or
                        // huge gallery) waits longer and a fast one leaves almost at once. With no
                        // media access yet (onboarding) there's nothing heavy to wait on.
                        if (context.hasMediaAccess()) {
                            viewModel.loadLibraryIfNeeded()
                            withTimeoutOrNull(MAX_SPLASH_WAIT) { viewModel.state.first { !it.isLoading } }
                        }
                        val elapsed = SystemClock.uptimeMillis() - start
                        // Fast open (small library / warm caches): play the same card exit
                        // compressed, so the splash never makes a fast phone feel slower.
                        splashSpeed = if (elapsed < FAST_OPEN_MS) FAST_SPLASH_SPEED else 1f
                        if (elapsed < MIN_SPLASH_HOLD) delay(MIN_SPLASH_HOLD - elapsed)
                        ready = true
                    }

                    // Bouncy entrance for the first screen once the splash finishes: it springs
                    // up from slightly small + transparent to full size.
                    val appScale by animateFloatAsState(
                        targetValue = if (showSplash) 0.90f else 1f,
                        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessLow),
                        label = "appEnterScale",
                    )
                    val appAlpha by animateFloatAsState(
                        targetValue = if (showSplash) 0f else 1f,
                        animationSpec = tween(220),
                        label = "appEnterAlpha",
                    )
                    Box(Modifier.fillMaxSize()) {
                        Box(
                            Modifier
                                .fillMaxSize()
                                .graphicsLayer {
                                    scaleX = appScale
                                    scaleY = appScale
                                    alpha = appAlpha
                                },
                        ) {
                            WhittleApp(viewModel)
                        }
                        if (showSplash) {
                            WhittleSplash(isReady = ready, onFinished = { showSplash = false }, speed = splashSpeed)
                        }
                    }
                }
            }
        }
    }

    /**
     * Ask the system for the highest refresh rate the screen offers (e.g. 120 Hz on the
     * Pixel 9a). This is a hint, not a forced mode switch: on variable-refresh-rate (LTPO)
     * panels Android still ramps down when nothing moves, so it costs no extra battery at
     * rest but keeps swipes and scrolling buttery when content is animating. Some OEMs
     * otherwise cap apps at 60 Hz unless they opt in like this.
     */
    fun setHdrModeEnabled(enabled: Boolean) {
        if (Build.VERSION.SDK_INT >= 35) {
            if (enabled) {
                window.setColorMode(ActivityInfo.COLOR_MODE_HDR)
                window.setDesiredHdrHeadroom(0.0f)
            } else {
                window.setColorMode(ActivityInfo.COLOR_MODE_DEFAULT)
                window.setDesiredHdrHeadroom(1.0f)
            }
        }
    }

    private fun requestHighRefreshRate() {
        if (Build.VERSION.SDK_INT >= 36) {
            val display = display
            if (display != null && display.hasArrSupport()) {
                // Use reflection for STRATEGY_NORMAL if not resolved
                val strategyNormal = try {
                    Display::class.java.getField("STRATEGY_NORMAL").get(null) as Int
                } catch (e: Exception) {
                    0 // Fallback
                }
                val suggested = display.getSuggestedFrameRate(strategyNormal)
                if (suggested > 0f) {
                    window.attributes = window.attributes.apply { preferredRefreshRate = suggested }
                    return
                }
            }
        }
        val highest = display?.supportedModes?.maxOfOrNull { it.refreshRate } ?: return
        if (highest > 0f) {
            window.attributes = window.attributes.apply { preferredRefreshRate = highest }
        }
    }

}
