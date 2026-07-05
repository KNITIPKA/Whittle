package com.sift.photos.data

enum class ThemeMode { System, Light, Dark }

enum class DarkStyle { Dim, Oled }

enum class MediaFilter { All, PhotosOnly, VideosOnly }

enum class SortOrder(val label: String) {
    NewestFirst("Newest first"),
    OldestFirst("Oldest first"),
    LargestFirst("Largest first"),
}

data class AppSettings(
    val themeMode: ThemeMode = ThemeMode.System,
    val dynamicColor: Boolean = true,
    val darkStyle: DarkStyle = DarkStyle.Dim,
    val mediaFilter: MediaFilter = MediaFilter.All,
    val sortOrder: SortOrder = SortOrder.NewestFirst,
    val showSizes: Boolean = false,
    /** Blurred "lightbox" backdrop behind each photo/video in the swipe deck. */
    val blurInDeck: Boolean = true,
    /** Master switch for all in-app haptic feedback. */
    val hapticsEnabled: Boolean = true,
    /** Whether to show colored marks/indicators on thumbnails in the gallery. */
    val showIndicators: Boolean = true,
    /** True once the first-run onboarding (intro + permission steps) has been completed. */
    val onboardingComplete: Boolean = false,
    /** JPEG XL support (decoder + caches + background warmer). Off by default: decoding JXL
     *  is CPU-heavy and can slow the app on large converted libraries. */
    val jxlEnabled: Boolean = false,
    /** Total size budget of the on-disk JPEG XL preview caches, in megabytes (100 MB – 10 GB). */
    val jxlCacheMb: Int = 512,
)
