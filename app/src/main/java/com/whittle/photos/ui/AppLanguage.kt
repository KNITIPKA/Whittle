package com.whittle.photos.ui

import android.content.Context
import android.os.LocaleList
import android.app.LocaleManager
import androidx.annotation.StringRes
import com.whittle.photos.R

/**
 * The languages the user can pick in-app. [System] follows the phone's language (so Ukrainian
 * shows automatically only when the phone itself is Ukrainian); the others force that language
 * for this app only.
 *
 * This is backed by the platform per-app language API ([LocaleManager.setApplicationLocales]),
 * so a choice made here also appears under Settings → Apps → Whittle → Language, and vice versa,
 * and the system remembers it.
 *
 * To add a language later: create `values-<tag>/strings.xml`, add the locale to
 * `res/xml/locales_config.xml`, add one entry here, AND add the tag to
 * `androidResources.localeFilters` in `app/build.gradle.kts` (that filter strips every locale
 * not listed, to keep the APK small). The picker is generated from these entries.
 */
enum class AppLanguage(val tag: String, @StringRes val labelRes: Int) {
    System("", R.string.language_system),
    English("en", R.string.language_english),
    Ukrainian("uk", R.string.language_ukrainian),
    German("de", R.string.language_german),
    French("fr", R.string.language_french),
    Spanish("es", R.string.language_spanish),
    Portuguese("pt", R.string.language_portuguese),
    Italian("it", R.string.language_italian),
    Polish("pl", R.string.language_polish),
}

private fun Context.localeManager(): LocaleManager? =
    getSystemService(LocaleManager::class.java)

fun Context.currentAppLanguage(): AppLanguage {
    val locales = localeManager()?.applicationLocales ?: return AppLanguage.System
    if (locales.isEmpty) return AppLanguage.System
    return when (locales[0]?.language) {
        "uk" -> AppLanguage.Ukrainian
        "en" -> AppLanguage.English
        "de" -> AppLanguage.German
        "fr" -> AppLanguage.French
        "es" -> AppLanguage.Spanish
        "pt" -> AppLanguage.Portuguese
        "it" -> AppLanguage.Italian
        "pl" -> AppLanguage.Polish
        else -> AppLanguage.System
    }
}

fun Context.setAppLanguage(language: AppLanguage) {
    val manager = localeManager() ?: return
    manager.applicationLocales = if (language == AppLanguage.System) {
        LocaleList.getEmptyLocaleList()
    } else {
        LocaleList.forLanguageTags(language.tag)
    }
}
