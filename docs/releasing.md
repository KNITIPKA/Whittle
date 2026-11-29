# Whittle release builds

Build from a clean checkout of the release tag using JDK 25, Android SDK platform 37 and Build Tools 37.0.0. The Gradle wrapper pins the Gradle distribution and its checksum. The release variants run R8 and shrink resources.

## Direct APKs

Copy [`keystore.properties.example`](../keystore.properties.example) to `keystore.properties` and fill in the two release signing entries. Store the keystores and their passwords in protected local storage and keep an encrypted backup. The credentials file and private keys belong outside version control.

```bash
./gradlew --no-configuration-cache -PwhittleSigning=release \
  :app:assembleFullRelease :app:assembleSafeRelease
```

The APKs appear under `app/build/outputs/apk/<edition>/release/`. Verify each one with `apksigner verify --verbose --print-certs` and check alignment with `zipalign -c -P 16 4`. Full uses `com.whittle.photos.full` and Safe uses `com.whittle.photos.safe`.

For upgrades from Full 0.80, sign the unsigned Full APK with the maintained certificate lineage using `apksigner sign`, the legacy signer followed by the current Full signer, and `--lineage`. The lineage grants the legacy certificate continuity for installed app data on Android 13 and newer. Keep the lineage with the signing backups. The Safe distribution starts with the new Safe certificate at 0.81, so users moving from Safe 0.80 need to reinstall. [Android APK signing and key rotation](https://developer.android.com/tools/apksigner)

## F-Droid

Submit Safe from a tagged source revision. The store description is under `fastlane/metadata/android/en-US/`. A local source-build check uses the same Safe release variant with signing disabled.

```bash
./gradlew -PwhittleSigning=unsigned :app:assembleSafeRelease
```

The [fdroiddata recipe draft](fdroid/com.whittle.photos.safe.yml) targets an upstream-signed reproducible build. It uses the Safe release certificate and expects the published artifact `Whittle-Safe-v0.81.apk` at tag `v0.81`. In the submission, set `commit` to the full object ID from `git rev-parse 'v0.81^{commit}'`. F-Droid has to reproduce the APK on its builders before it can distribute that artifact. F-Droid-managed signing is also available and establishes its own update path. [F-Droid reproducible builds](https://f-droid.org/docs/Reproducible_Builds/)

## Google Play

Create a gitignored `play-upload.properties` with `storeFile`, `storePassword`, `keyAlias` and `keyPassword` for the dedicated upload key. Build the Safe bundle using that key.

```bash
./gradlew --no-configuration-cache -PwhittleSigning=play-upload :app:bundleSafeRelease
```

The bundle is `app/build/outputs/bundle/safeRelease/app-safe-release.aab`. To keep the same installed signature as the direct Safe APK, import the Safe app-signing key into Play App Signing and register the separate upload certificate. The Play submission also requires its media-access declaration for the gallery's photo and video permissions. [Play App Signing](https://developer.android.com/studio/publish/app-signing), [Google Play photo and video permissions](https://support.google.com/googleplay/android-developer/answer/16935362)
