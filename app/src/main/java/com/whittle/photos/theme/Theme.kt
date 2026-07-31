package com.whittle.photos.theme

import android.app.Activity
import android.os.Build
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import com.whittle.photos.data.DarkStyle
import com.whittle.photos.data.ThemeMode

val WhittleShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp),
)

@Composable
fun WhittleTheme(
    themeMode: ThemeMode = ThemeMode.System,
    dynamicColor: Boolean = true,
    darkStyle: DarkStyle = DarkStyle.Dim,
    content: @Composable () -> Unit,
) {
    val darkTheme = when (themeMode) {
        ThemeMode.System -> isSystemInDarkTheme()
        ThemeMode.Light -> false
        ThemeMode.Dark -> true
    }
    val context = LocalContext.current
    var colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)

        darkTheme -> DarkColorScheme
        else -> LightColorScheme
    }
    if (darkTheme && darkStyle == DarkStyle.Oled) {
        colorScheme = colorScheme.toOled()
    }

    // Cross-fade every colour at once when the scheme changes (light/dark, accent, dynamic,
    // OLED). Without this each surface snaps to its new colour on whatever frame it happens to
    // recompose, so the screen visibly repaints in patches; animating the whole scheme together
    // makes the switch read as one smooth transition. The first composition jumps straight to the
    // target (no animation), so launch and screen changes aren't tinted.
    val animatedScheme = colorScheme.animated()

    // Make the status/navigation bar icons contrast with our theme (not the system's).
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as Activity).window
            val controller = WindowCompat.getInsetsController(window, view)
            controller.isAppearanceLightStatusBars = !darkTheme
            controller.isAppearanceLightNavigationBars = !darkTheme
        }
    }

    MaterialTheme(
        colorScheme = animatedScheme,
        typography = WhittleTypography,
        shapes = WhittleShapes,
        content = content,
    )
}

/**
 * Returns a copy of this [ColorScheme] in which every colour is driven by [animateColorAsState],
 * so a theme change animates as a single smooth cross-fade instead of each surface snapping
 * independently. The number of animations is fixed (one per role), as Compose requires.
 */
@Composable
private fun ColorScheme.animated(): ColorScheme {
    val spec = tween<Color>(durationMillis = 420, easing = Motion.Standard)

    @Composable
    fun Color.anim(label: String): Color = animateColorAsState(this, spec, label = label).value

    return copy(
        primary = primary.anim("primary"),
        onPrimary = onPrimary.anim("onPrimary"),
        primaryContainer = primaryContainer.anim("primaryContainer"),
        onPrimaryContainer = onPrimaryContainer.anim("onPrimaryContainer"),
        inversePrimary = inversePrimary.anim("inversePrimary"),
        secondary = secondary.anim("secondary"),
        onSecondary = onSecondary.anim("onSecondary"),
        secondaryContainer = secondaryContainer.anim("secondaryContainer"),
        onSecondaryContainer = onSecondaryContainer.anim("onSecondaryContainer"),
        tertiary = tertiary.anim("tertiary"),
        onTertiary = onTertiary.anim("onTertiary"),
        tertiaryContainer = tertiaryContainer.anim("tertiaryContainer"),
        onTertiaryContainer = onTertiaryContainer.anim("onTertiaryContainer"),
        background = background.anim("background"),
        onBackground = onBackground.anim("onBackground"),
        surface = surface.anim("surface"),
        onSurface = onSurface.anim("onSurface"),
        surfaceVariant = surfaceVariant.anim("surfaceVariant"),
        onSurfaceVariant = onSurfaceVariant.anim("onSurfaceVariant"),
        surfaceTint = surfaceTint.anim("surfaceTint"),
        inverseSurface = inverseSurface.anim("inverseSurface"),
        inverseOnSurface = inverseOnSurface.anim("inverseOnSurface"),
        error = error.anim("error"),
        onError = onError.anim("onError"),
        errorContainer = errorContainer.anim("errorContainer"),
        onErrorContainer = onErrorContainer.anim("onErrorContainer"),
        outline = outline.anim("outline"),
        outlineVariant = outlineVariant.anim("outlineVariant"),
        scrim = scrim.anim("scrim"),
        surfaceBright = surfaceBright.anim("surfaceBright"),
        surfaceDim = surfaceDim.anim("surfaceDim"),
        surfaceContainerLowest = surfaceContainerLowest.anim("surfaceContainerLowest"),
        surfaceContainerLow = surfaceContainerLow.anim("surfaceContainerLow"),
        surfaceContainer = surfaceContainer.anim("surfaceContainer"),
        surfaceContainerHigh = surfaceContainerHigh.anim("surfaceContainerHigh"),
        surfaceContainerHighest = surfaceContainerHighest.anim("surfaceContainerHighest"),
    )
}

private fun ColorScheme.toOled(): ColorScheme = copy(
    background = Color.Black,
    surface = Color.Black,
    surfaceContainerLowest = Color.Black,
    surfaceContainerLow = Color(0xFF0A0A0A),
    surfaceContainer = Color(0xFF101010),
    surfaceContainerHigh = Color(0xFF171717),
    surfaceContainerHighest = Color(0xFF1F1F1F),
    surfaceDim = Color.Black,
    scrim = Color.Black,
)
