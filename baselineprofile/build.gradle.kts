plugins {
    // AGP is already on the classpath via the app module, so request it without a version.
    id("com.android.test")
    alias(libs.plugins.baselineprofile)
}

/**
 * Generates the app's baseline profile: a list of the exact methods worth AOT-compiling at install
 * time. Without one, every Compose composition/layout path, every lazy-grid measure and every Coil
 * decode is interpreted and then JIT-compiled on the first runs — which is a large part of why a
 * Compose gallery feels torn on its first few scrolls even when the code is correct.
 *
 * This module is a test harness only. It is never part of the shipped app; its output is a text
 * file that the app module bakes into the APK.
 */
android {
    namespace = "com.whittle.photos.baselineprofile"
    compileSdk = 37

    defaultConfig {
        // Baseline profiles need API 28+ to generate; the app itself is minSdk 33.
        minSdk = 33
        targetSdk = 37
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    targetProjectPath = ":app"

    // The app ships two editions from one codebase; profile the "full" one (the edition actually
    // used, and the one whose deck does the system trash/favourite work).
    defaultConfig {
        missingDimensionStrategy("edition", "full")
    }
}

baselineProfile {
    // Run the generator on a real attached device rather than a managed emulator: the profile
    // should reflect the hardware the app is actually used on.
    useConnectedDevices = true
}

dependencies {
    implementation(libs.androidx.test.ext.junit)
    implementation(libs.androidx.test.uiautomator)
    implementation(libs.androidx.benchmark.macro.junit4)
}
