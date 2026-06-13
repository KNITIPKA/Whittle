# Sift

A polished, Material 3 (Material You) photo‑sorting app for Android. Swipe through
your camera roll like a deck of cards — **swipe right to keep, swipe left to bin** —
then move the whole marked batch to the system trash in one tap, silently.

## Highlights

- **Tinder‑style card stack** built with `Modifier.pointerInput` + spring physics:
  the card follows your finger, tilts, flies away on release, and the cards beneath
  rise into place.
- **Clear visual feedback** — drag right for a green *KEEP* stamp and wash, left for
  a red *DELETE* stamp and wash.
- **Material You dynamic colour** sourced from the user's wallpaper, with full light
  and dark theme support and a hand‑tuned fallback palette.
- **Silent batch deletion** via the `MANAGE_MEDIA` special permission: once granted,
  `MediaStore.createTrashRequest()` runs with no confirmation dialog. Trashed photos
  remain recoverable in Google Photos for 30 days.
- Considered empty states, onboarding, undo, and progress.

## Privacy

Fully offline. The app has **no `INTERNET` permission** and uses no analytics,
Firebase, or Google Play Services. Photos never leave the device.

## Tech stack

- Kotlin + Jetpack Compose, Material 3
- AGP 9.2.1 (built‑in Kotlin 2.2.10) · Gradle 9.4.1 · Gradle Kotlin DSL + version catalog
- `minSdk 33`, `targetSdk 36`, `compileSdk 36`
- [Coil 3](https://github.com/coil-kt/coil) for async image loading (Apache‑2.0)
- Only free/open‑source dependencies

## Permissions

| Permission | Why |
|---|---|
| `READ_MEDIA_IMAGES` | Read photos to display in the deck |
| `MANAGE_MEDIA` | Move marked photos to the trash without a per‑batch dialog |

## Building

```bash
./gradlew :app:assembleDebug
```

Requires JDK 17+ (Android Studio's bundled JBR works) and the Android SDK with
platform 36 and build‑tools 36.x installed.
