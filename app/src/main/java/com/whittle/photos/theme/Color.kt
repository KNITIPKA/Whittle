package com.whittle.photos.theme

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color

// Fixed, vivid accent colors used for swipe feedback. They read well on top of
// arbitrary photos and stay consistent across light/dark and dynamic themes.
//
// Keep / Delete / Favorite are a deliberately balanced trio: a clean emerald, a
// confident (not pink) red, and a warm amber-gold, all at the same perceptual weight
// so no single action shouts louder than the others — the hallmark of a tuned palette.
val KeepGreen = Color(0xFF22C55E)
val DeleteRed = Color(0xFFEF4444)
val FavoriteGold = Color(0xFFF5A623)

// Soft tonal containers for the deck action buttons (Material You style). Each pairs a
// gentle container with a deep on-container that clears WCAG AA contrast, in both themes.
val KeepContainerLight = Color(0xFFCFF5DE)
val KeepOnContainerLight = Color(0xFF0A5132)
val KeepContainerDark = Color(0xFF0E4429)
val KeepOnContainerDark = Color(0xFFB9F4CD)
val DeleteContainerLight = Color(0xFFFEE0DE)
val DeleteOnContainerLight = Color(0xFF8E1414)
val DeleteContainerDark = Color(0xFF5C1715)
val DeleteOnContainerDark = Color(0xFFFFD9D5)

// Favorite (swipe up).
val FavoriteContainerLight = Color(0xFFFDECC4)
val FavoriteOnContainerLight = Color(0xFF6E4200)
val FavoriteContainerDark = Color(0xFF4A3100)
val FavoriteOnContainerDark = Color(0xFFFCE0A0)

// --- Static fallback palette (used only when dynamic color is unavailable) ---

private val Primary = Color(0xFF5A4BE0)
private val OnPrimary = Color(0xFFFFFFFF)
private val PrimaryContainer = Color(0xFFE5DEFF)
private val OnPrimaryContainer = Color(0xFF170964)
private val Secondary = Color(0xFF5D5C72)
private val OnSecondary = Color(0xFFFFFFFF)
private val SecondaryContainer = Color(0xFFE3E0F9)
private val OnSecondaryContainer = Color(0xFF1A1A2C)
private val Tertiary = Color(0xFF79536A)
private val OnTertiary = Color(0xFFFFFFFF)
private val TertiaryContainer = Color(0xFFFFD8EC)
private val OnTertiaryContainer = Color(0xFF2E1124)
private val ErrorLight = Color(0xFFBA1A1A)
private val OnErrorLight = Color(0xFFFFFFFF)
private val ErrorContainerLight = Color(0xFFFFDAD6)
private val OnErrorContainerLight = Color(0xFF410002)
private val BackgroundLight = Color(0xFFFBF8FF)
private val OnBackgroundLight = Color(0xFF1B1B21)
private val SurfaceLight = Color(0xFFFBF8FF)
private val OnSurfaceLight = Color(0xFF1B1B21)
private val SurfaceVariantLight = Color(0xFFE4E1EC)
private val OnSurfaceVariantLight = Color(0xFF47464F)
private val OutlineLight = Color(0xFF787680)
private val OutlineVariantLight = Color(0xFFC8C5D0)
private val SurfaceContainerLowestLight = Color(0xFFFFFFFF)
private val SurfaceContainerLowLight = Color(0xFFF5F2FB)
private val SurfaceContainerLight = Color(0xFFEFEDF5)
private val SurfaceContainerHighLight = Color(0xFFEAE7F0)
private val SurfaceContainerHighestLight = Color(0xFFE4E1EA)

val LightColorScheme = lightColorScheme(
    primary = Primary,
    onPrimary = OnPrimary,
    primaryContainer = PrimaryContainer,
    onPrimaryContainer = OnPrimaryContainer,
    secondary = Secondary,
    onSecondary = OnSecondary,
    secondaryContainer = SecondaryContainer,
    onSecondaryContainer = OnSecondaryContainer,
    tertiary = Tertiary,
    onTertiary = OnTertiary,
    tertiaryContainer = TertiaryContainer,
    onTertiaryContainer = OnTertiaryContainer,
    error = ErrorLight,
    onError = OnErrorLight,
    errorContainer = ErrorContainerLight,
    onErrorContainer = OnErrorContainerLight,
    background = BackgroundLight,
    onBackground = OnBackgroundLight,
    surface = SurfaceLight,
    onSurface = OnSurfaceLight,
    surfaceVariant = SurfaceVariantLight,
    onSurfaceVariant = OnSurfaceVariantLight,
    outline = OutlineLight,
    outlineVariant = OutlineVariantLight,
    surfaceContainerLowest = SurfaceContainerLowestLight,
    surfaceContainerLow = SurfaceContainerLowLight,
    surfaceContainer = SurfaceContainerLight,
    surfaceContainerHigh = SurfaceContainerHighLight,
    surfaceContainerHighest = SurfaceContainerHighestLight,
)

private val PrimaryDark = Color(0xFFC8BFFF)
private val OnPrimaryDark = Color(0xFF2B1A91)
private val PrimaryContainerDark = Color(0xFF4232C7)
private val OnPrimaryContainerDark = Color(0xFFE5DEFF)
private val SecondaryDark = Color(0xFFC7C4DD)
private val OnSecondaryDark = Color(0xFF2F2F42)
private val SecondaryContainerDark = Color(0xFF454559)
private val OnSecondaryContainerDark = Color(0xFFE3E0F9)
private val TertiaryDark = Color(0xFFEAB9D1)
private val OnTertiaryDark = Color(0xFF472639)
private val TertiaryContainerDark = Color(0xFF5F3B50)
private val OnTertiaryContainerDark = Color(0xFFFFD8EC)
private val ErrorDark = Color(0xFFFFB4AB)
private val OnErrorDark = Color(0xFF690005)
private val ErrorContainerDark = Color(0xFF93000A)
private val OnErrorContainerDark = Color(0xFFFFDAD6)
private val BackgroundDark = Color(0xFF121318)
private val OnBackgroundDark = Color(0xFFE4E1E9)
private val SurfaceDark = Color(0xFF121318)
private val OnSurfaceDark = Color(0xFFE4E1E9)
private val SurfaceVariantDark = Color(0xFF47464F)
private val OnSurfaceVariantDark = Color(0xFFC8C5D0)
private val OutlineDark = Color(0xFF928F9A)
private val OutlineVariantDark = Color(0xFF47464F)
private val SurfaceContainerLowestDark = Color(0xFF0D0E13)
private val SurfaceContainerLowDark = Color(0xFF1B1B21)
private val SurfaceContainerDark = Color(0xFF1F1F25)
private val SurfaceContainerHighDark = Color(0xFF292930)
private val SurfaceContainerHighestDark = Color(0xFF34343B)

val DarkColorScheme = darkColorScheme(
    primary = PrimaryDark,
    onPrimary = OnPrimaryDark,
    primaryContainer = PrimaryContainerDark,
    onPrimaryContainer = OnPrimaryContainerDark,
    secondary = SecondaryDark,
    onSecondary = OnSecondaryDark,
    secondaryContainer = SecondaryContainerDark,
    onSecondaryContainer = OnSecondaryContainerDark,
    tertiary = TertiaryDark,
    onTertiary = OnTertiaryDark,
    tertiaryContainer = TertiaryContainerDark,
    onTertiaryContainer = OnTertiaryContainerDark,
    error = ErrorDark,
    onError = OnErrorDark,
    errorContainer = ErrorContainerDark,
    onErrorContainer = OnErrorContainerDark,
    background = BackgroundDark,
    onBackground = OnBackgroundDark,
    surface = SurfaceDark,
    onSurface = OnSurfaceDark,
    surfaceVariant = SurfaceVariantDark,
    onSurfaceVariant = OnSurfaceVariantDark,
    outline = OutlineDark,
    outlineVariant = OutlineVariantDark,
    surfaceContainerLowest = SurfaceContainerLowestDark,
    surfaceContainerLow = SurfaceContainerLowDark,
    surfaceContainer = SurfaceContainerDark,
    surfaceContainerHigh = SurfaceContainerHighDark,
    surfaceContainerHighest = SurfaceContainerHighestDark,
)
