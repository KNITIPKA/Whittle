plugins {
    alias(libs.plugins.android.application)
    // No Kotlin Android plugin needed: AGP 9 ships built-in Kotlin support.
    // The Compose Compiler plugin is still required once Compose is enabled.
    alias(libs.plugins.compose.compiler)
}

android {
    namespace = "com.sift.photos"
    compileSdk = 36
    buildToolsVersion = "36.1.0"

    defaultConfig {
        applicationId = "com.sift.photos"
        minSdk = 33
        targetSdk = 36
        versionCode = 3
        versionName = "1.0"

        ndk {
            // The only native code is androidx.graphics.path's tiny .so. Ship it for
            // arm64 phones (the Pixel 9a target) and the x86_64 emulator only; drop the
            // legacy 32-bit ABIs that no current device needs.
            abiFilters += listOf("arm64-v8a", "x86_64")
        }
    }

    // Two editions from one codebase:
    //  - full: uses MANAGE_MEDIA (declared in src/full/AndroidManifest.xml). Swipes act directly
    //          on the system trash/favourites; no in-app bin. Sideload only.
    //  - safe: no MANAGE_MEDIA, the in-app-bin model with system confirmation dialogs. For Play.
    // BuildConfig.IS_FULL switches behaviour; src/full overrides the manifest + app label.
    flavorDimensions += "edition"
    productFlavors {
        create("full") {
            dimension = "edition"
            applicationIdSuffix = ".full"
            manifestPlaceholders["appLabel"] = "Whittle Full"
            buildConfigField("boolean", "IS_FULL", "true")
        }
        create("safe") {
            dimension = "edition"
            applicationIdSuffix = ".safe"
            manifestPlaceholders["appLabel"] = "Whittle Safe"
            buildConfigField("boolean", "IS_FULL", "false")
        }
    }

    androidResources {
        // The app ships these locales only. AndroidX/Compose libraries bundle ~80 other
        // translation sets (content descriptions etc.) that just bloat resources.arsc —
        // strip everything except the locales we actually ship. Keep this list in sync with
        // res/xml/locales_config.xml and the AppLanguage enum when adding a language.
        localeFilters += listOf("en", "uk", "de", "fr", "es", "pt", "it", "pl")
    }

    packaging {
        resources {
            // Strip metadata files that ship inside dependency JARs but are never needed
            // at runtime: license texts, build-version stamps, Kotlin module headers and
            // the coroutines debug-agent blob.
            excludes += listOf(
                "/META-INF/androidx/**",
                "/META-INF/*.version",
                "/META-INF/*.kotlin_module",
                "/META-INF/com.android.tools/**",
                "/META-INF/{AL2.0,LGPL2.1}",
                "DebugProbesKt.bin",
                "/kotlin-tooling-metadata.json",
            )
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            isDebuggable = true
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.core.splashscreen)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.material.icons.extended)

    implementation(libs.coil.compose)
    implementation(libs.coil.video)
    // JPEG XL support: Android has no system JXL decoder, so this bundles libjxl and
    // plugs it into Coil (static + animated JXL, with scaled decoding). The core artifact
    // is declared too because we call JxlCoder directly for the JXL thumbnail cache.
    implementation(libs.jxl.coder)
    implementation(libs.jxl.coder.coil)

    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.ui)

    debugImplementation(libs.androidx.ui.tooling)
}
