package com.whittle.photos.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

private val Default = Typography()

val WhittleTypography = Typography(
    displaySmall = Default.displaySmall.copy(
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.5).sp,
    ),
    headlineMedium = Default.headlineMedium.copy(
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.25).sp,
    ),
    headlineSmall = Default.headlineSmall.copy(
        fontWeight = FontWeight.SemiBold,
    ),
    titleLarge = Default.titleLarge.copy(
        fontWeight = FontWeight.Bold,
    ),
    titleMedium = Default.titleMedium.copy(
        fontWeight = FontWeight.SemiBold,
    ),
    labelLarge = Default.labelLarge.copy(
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.1.sp,
    ),
    bodyLarge = Default.bodyLarge.copy(
        lineHeight = 24.sp,
    ),
)

// A heavy, slightly condensed style for the swipe "stamps" (KEEP / DELETE / FAVORITE).
val StampTextStyle: TextStyle = TextStyle(
    fontWeight = FontWeight.Black,
    fontSize = 28.sp,
    letterSpacing = 1.5.sp,
)
