// Top-level build file. With AGP 9 the Kotlin Android plugin is built in,
// so only the Android Application plugin needs to be declared here.
plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.compose.compiler) apply false
}
