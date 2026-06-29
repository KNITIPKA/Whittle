package com.sift.photos

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.sift.photos.theme.SiftTheme
import com.sift.photos.ui.LocalHapticsEnabled
import com.sift.photos.ui.SiftApp

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        requestHighRefreshRate()
        setContent {
            val viewModel: SiftViewModel = viewModel()
            val settings by viewModel.settings.collectAsStateWithLifecycle()
            SiftTheme(
                themeMode = settings.themeMode,
                dynamicColor = settings.dynamicColor,
                darkStyle = settings.darkStyle,
            ) {
                CompositionLocalProvider(LocalHapticsEnabled provides settings.hapticsEnabled) {
                    SiftApp(viewModel)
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
    private fun requestHighRefreshRate() {
        val highest = display?.supportedModes?.maxOfOrNull { it.refreshRate } ?: return
        if (highest > 0f) {
            window.attributes = window.attributes.apply { preferredRefreshRate = highest }
        }
    }
}
