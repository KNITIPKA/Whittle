package com.whittle.photos.data

import android.content.Context

/** Persists [AppSettings] in SharedPreferences. */
class SettingsStore(context: Context) {

    private val prefs = context.getSharedPreferences("whittle_settings", Context.MODE_PRIVATE)

    fun load(): AppSettings = AppSettings(
        themeMode = prefs.getString(KEY_THEME, null).toEnum(ThemeMode.System),
        dynamicColor = prefs.getBoolean(KEY_DYNAMIC, true),
        darkStyle = prefs.getString(KEY_DARK_STYLE, null).toEnum(DarkStyle.Dim),
        mediaFilter = prefs.getString(KEY_FILTER, null).toEnum(MediaFilter.All),
        sortOrder = prefs.getString(KEY_SORT, null).toEnum(SortOrder.NewestFirst),
        showSizes = prefs.getBoolean(KEY_SHOW_SIZES, true),
        blurInDeck = prefs.getBoolean(KEY_BLUR, true),
        hapticsEnabled = prefs.getBoolean(KEY_HAPTICS, true),
        showIndicators = prefs.getBoolean(KEY_SHOW_INDICATORS, true),
        onboardingComplete = prefs.getBoolean(KEY_ONBOARDING_DONE, false),
        jxlEnabled = prefs.getBoolean(KEY_JXL_ENABLED, false),
        jxlCacheMb = prefs.getInt(KEY_JXL_CACHE_MB, 512),
    )

    fun save(settings: AppSettings) {
        prefs.edit()
            .putString(KEY_THEME, settings.themeMode.name)
            .putBoolean(KEY_DYNAMIC, settings.dynamicColor)
            .putString(KEY_DARK_STYLE, settings.darkStyle.name)
            .putString(KEY_FILTER, settings.mediaFilter.name)
            .putString(KEY_SORT, settings.sortOrder.name)
            .putBoolean(KEY_SHOW_SIZES, settings.showSizes)
            .putBoolean(KEY_BLUR, settings.blurInDeck)
            .putBoolean(KEY_HAPTICS, settings.hapticsEnabled)
            .putBoolean(KEY_SHOW_INDICATORS, settings.showIndicators)
            .putBoolean(KEY_ONBOARDING_DONE, settings.onboardingComplete)
            .putBoolean(KEY_JXL_ENABLED, settings.jxlEnabled)
            .putInt(KEY_JXL_CACHE_MB, settings.jxlCacheMb)
            .apply()
    }

    /** IDs of media the user has marked for deletion (the bin), persisted so the bin survives
     *  closing the app — the actual files are only ever removed via the system delete dialog. */
    fun loadMarkedIds(): Set<Long> =
        prefs.getStringSet(KEY_MARKED, emptySet())
            ?.mapNotNullTo(HashSet()) { it.toLongOrNull() }
            ?: emptySet()

    fun saveMarkedIds(ids: Set<Long>) {
        // getStringSet's set must not be mutated, so always store a fresh copy.
        prefs.edit().putStringSet(KEY_MARKED, ids.mapTo(HashSet()) { it.toString() }).apply()
    }

    /** IDs marked "keep" (green) in the gallery / by a right-swipe, persisted across restarts. */
    fun loadKeptIds(): Set<Long> =
        prefs.getStringSet(KEY_KEPT, emptySet())?.mapNotNullTo(HashSet()) { it.toLongOrNull() } ?: emptySet()

    fun saveKeptIds(ids: Set<Long>) {
        prefs.edit().putStringSet(KEY_KEPT, ids.mapTo(HashSet()) { it.toString() }).apply()
    }

    /** IDs marked "favourite" (yellow), persisted across restarts. */
    fun loadFavoritedIds(): Set<Long> =
        prefs.getStringSet(KEY_FAVORITED, emptySet())?.mapNotNullTo(HashSet()) { it.toLongOrNull() } ?: emptySet()

    fun saveFavoritedIds(ids: Set<Long>) {
        prefs.edit().putStringSet(KEY_FAVORITED, ids.mapTo(HashSet()) { it.toString() }).apply()
    }

    /** Bucket IDs of albums the user pinned to the top of the home screen. */
    fun loadPinnedAlbumIds(): Set<Long> =
        prefs.getStringSet(KEY_PINNED, emptySet())
            ?.mapNotNullTo(HashSet()) { it.toLongOrNull() }
            ?: emptySet()

    fun savePinnedAlbumIds(ids: Set<Long>) {
        prefs.edit().putStringSet(KEY_PINNED, ids.mapTo(HashSet()) { it.toString() }).apply()
    }

    private inline fun <reified T : Enum<T>> String?.toEnum(default: T): T =
        this?.let { runCatching { enumValueOf<T>(it) }.getOrNull() } ?: default

    private companion object {
        const val KEY_THEME = "theme_mode"
        const val KEY_DYNAMIC = "dynamic_color"
        const val KEY_DARK_STYLE = "dark_style"
        const val KEY_FILTER = "media_filter"
        const val KEY_SORT = "sort_order"
        const val KEY_SHOW_SIZES = "show_sizes"
        const val KEY_BLUR = "blur_in_deck"
        const val KEY_HAPTICS = "haptics_enabled"
        const val KEY_SHOW_INDICATORS = "show_indicators"
        const val KEY_ONBOARDING_DONE = "onboarding_complete"
        const val KEY_JXL_ENABLED = "jxl_enabled"
        const val KEY_JXL_CACHE_MB = "jxl_cache_mb"
        const val KEY_MARKED = "marked_ids"
        const val KEY_KEPT = "kept_ids"
        const val KEY_FAVORITED = "favorited_ids"
        const val KEY_PINNED = "pinned_albums"
    }
}
