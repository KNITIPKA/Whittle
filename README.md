# Whittle

A polished, Material 3 (Material You) photo‑sorting app for Android. Swipe through
your camera roll like a deck of cards — **swipe right to keep, swipe left to bin,
swipe up to favourite** — then permanently delete the whole marked batch in one tap.

## Highlights

- **Tinder‑style card stack** built with `Modifier.pointerInput` + spring physics:
  the card follows your finger, tilts, and flies away on release while the cards
  beneath rise into place. A quick flick commits even on a short drag.
- **Clear feedback** — green *KEEP* / red *DELETE* / gold *FAVORITE* stamps and washes,
  plus tuned haptics — exactly one per decision (a light tick to keep, a firm thunk to bin).
- **One floating action dock** that morphs in place: Bin + Sort on the gallery,
  Delete + Keep in the deck, and a single Delete button in the bin.
- **Batch deletion** — left‑swipes only *mark* items into an in‑app bin; the bin's
  Delete button permanently removes the whole batch with a single system
  confirmation. Individual items can be restored before then.
- **Material You dynamic colour** from the wallpaper, full light/dark themes, an OLED
  black style, an optional blurred deck backdrop, and a hand‑tuned fallback palette.
- A draggable **date fast‑scroller**, considered empty states, onboarding, and undo.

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
| `READ_MEDIA_VIDEO` | Read videos to display in the deck |
| `READ_MEDIA_VISUAL_USER_SELECTED` | Android 14+: work even when only a subset of media is granted |

Deletion itself needs no special permission — `MediaStore.createDeleteRequest()`
asks the user to confirm each batch.

## Building

```bash
./gradlew :app:assembleDebug
```

Requires JDK 17+ (Android Studio's bundled JBR works) and the Android SDK with
platform 36 and build‑tools 36.x installed.

## Author

Made by **KNITIPKA** — [Telegram](https://t.me/knitipka) ·
[Signal](https://signal.me/#eu/jkhGRxSo46Puvn5-NKcv2PMGYr7jyw3S2GFia0nt6bxTcyvHYOlLj4_O3ZvWphYk) ·
knitipka@proton.me

## License

Free and open‑source software, released under the **GNU General Public License v3.0**.
