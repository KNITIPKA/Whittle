package com.whittle.photos.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp

/**
 * Theme-aware accent containers for the semantic Keep / Delete / Favorite actions.
 * These pick a light or dark variant based on the active scheme, so the colours
 * stay consistent everywhere in the app.
 */
@Composable
@ReadOnlyComposable
private fun isDarkScheme(): Boolean = MaterialTheme.colorScheme.background.luminance() < 0.5f

@Composable @ReadOnlyComposable fun keepContainer(): Color = if (isDarkScheme()) KeepContainerDark else KeepContainerLight
@Composable @ReadOnlyComposable fun keepOnContainer(): Color = if (isDarkScheme()) KeepOnContainerDark else KeepOnContainerLight
@Composable @ReadOnlyComposable fun deleteContainer(): Color = if (isDarkScheme()) DeleteContainerDark else DeleteContainerLight
@Composable @ReadOnlyComposable fun deleteOnContainer(): Color = if (isDarkScheme()) DeleteOnContainerDark else DeleteOnContainerLight
@Composable @ReadOnlyComposable fun favoriteContainer(): Color = if (isDarkScheme()) FavoriteContainerDark else FavoriteContainerLight
@Composable @ReadOnlyComposable fun favoriteOnContainer(): Color = if (isDarkScheme()) FavoriteOnContainerDark else FavoriteOnContainerLight

/**
 * One coherent shape scale used across the app so corner radii are intentional
 * rather than all identical: roomy cards, medium buttons, tighter icon buttons.
 */
object WhittleShapeScale {
    val Card: Shape = RoundedCornerShape(28.dp)
    val Button: Shape = RoundedCornerShape(20.dp)
    val IconButton: Shape = RoundedCornerShape(16.dp)
    val Chip: Shape = RoundedCornerShape(12.dp)
}
