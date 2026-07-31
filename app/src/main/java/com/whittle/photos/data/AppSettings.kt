package com.whittle.photos.data

import androidx.compose.runtime.Immutable

enum class ThemeMode { System, Light, Dark }

enum class DarkStyle { Dim, Oled }

enum class MediaFilter { All, PhotosOnly, VideosOnly }

enum class SortOrder(val label: String) {
    NewestFirst("Newest first"),
    OldestFirst("Oldest first"),
    LargestFirst("Largest first"),
}

@Immutable
data class AppSettings(
    val themeMode: ThemeMode = ThemeMode.System,
    val dynamicColor: Boolean = true,
    val darkStyle: DarkStyle = DarkStyle.Dim,
    val mediaFilter: MediaFilter = MediaFilter.All,
    val sortOrder: SortOrder = SortOrder.NewestFirst,
    /** Show each photo's file size on its grid tile. On by default: the app exists to
     *  reclaim space, so the number that tells you how much is worth reclaiming should
     *  be visible without going hunting for a toggle. */
    val showSizes: Boolean = true,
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
    /**
     * Total size budget of the on-disk JPEG XL preview caches, in megabytes (100 MB – 10 GB).
     *
     * These tiers are now the app's ONLY persistent image cache (Coil's own disk cache is off,
     * since every other source is a local file that needs no second copy), so this number is the
     * whole story for how much space the app can occupy. 256 MB holds thousands of grid thumbnails
     * plus a healthy run of full-screen previews.
     */
    val jxlCacheMb: Int = 256,
)
