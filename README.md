<div align="center">

# Whittle

**Swipe through your camera roll like a deck of cards — keep what matters, bin the rest.**

A polished, fully offline Material You photo sorter for Android.

[![Release](https://img.shields.io/github/v/release/KNITIPKA/Whittle?include_prereleases&label=release)](https://github.com/KNITIPKA/Whittle/releases/latest)
[![License](https://img.shields.io/badge/license-GPL--3.0-blue)](LICENSE)
[![Platform](https://img.shields.io/badge/Android-13%2B-3DDC84?logo=android&logoColor=white)](#requirements)
[![CI](https://github.com/KNITIPKA/Whittle/actions/workflows/ci.yml/badge.svg)](https://github.com/KNITIPKA/Whittle/actions/workflows/ci.yml)

</div>

> **Pre-release 0.80.** Whittle is complete and in daily use, but it has not had a 1.0 audit yet.
> Expect the occasional rough edge, and read the note under [Editions](#editions) before
> installing the Full edition.

---

## What it does

Cleaning up a camera roll is boring because gallery apps make you tap, select, confirm, repeat.
Whittle turns it into one gesture per photo:

| Gesture | Action |
|---|---|
| Swipe **right** | Keep |
| Swipe **left** | Bin |
| Swipe **up** | Favourite *(Full edition only)* |
| Swipe **down** | Undo the last decision |

Photos you bin are only *marked* — nothing is destroyed until you tap Delete on the bin and
confirm once for the whole batch.

## Highlights

- **A card stack that feels right.** Built on `Modifier.pointerInput` with spring physics: the
  card follows your finger, tilts, and flies away on release while the cards beneath rise into
  place. A quick flick commits even on a short drag.
- **Unambiguous feedback.** Green *KEEP*, red *DELETE* and gold *FAVORITE* stamps and washes,
  with tuned haptics — exactly one per decision, a light tick to keep and a firm thunk to bin.
- **One floating dock that morphs in place** — Bin + Sort on the gallery, Delete + Keep in the
  deck, a single Delete in the bin.
- **Batch deletion.** One system confirmation for the whole batch instead of one per photo.
  Individual items can be restored right up until then.
- **JPEG XL support.** Android still ships no system JXL decoder, so Whittle bundles libjxl —
  static and animated JXL, with a fast persistent thumbnail cache and a settings screen of its
  own.
- **Video too**, with an ExoPlayer-backed preview and a smooth scrubber.
- **Material You** dynamic colour from your wallpaper, full light/dark themes, an OLED black
  style, an optional blurred deck backdrop, and a hand-tuned fallback palette.
- **A draggable date fast-scroller**, considered empty states, onboarding, and undo everywhere.
- **Eight languages**: English, Ukrainian, German, French, Spanish, Portuguese, Italian, Polish.

## Editions

Whittle ships as two editions built from one codebase. They differ only in how far they are
allowed to reach into your gallery.

| | **Whittle Safe** | **Whittle Full** |
|---|---|---|
| Intended for | Google Play (planned) | Sideloading |
| Permissions | `READ_MEDIA_IMAGES`, `READ_MEDIA_VIDEO`, `READ_MEDIA_VISUAL_USER_SELECTED` | the same **+ `MANAGE_MEDIA`** |
| Binning a photo | marks it in an **in-app bin**; nothing leaves your gallery until you confirm | moves it straight to the **system trash**, silently |
| Favourites | not available | swipe up stars the photo in your system gallery, silently |
| Confirmation dialogs | Android's own dialog, once per batch | none — actions apply immediately |
| Recovering a photo | restore from the in-app bin before deleting | from your gallery's own trash (30 days) |

**Which one should you install?** Start with **Safe**. It is the cautious edition: everything is
reversible, and Android itself asks before anything is deleted. Choose **Full** only if you sort
large volumes and find the confirmation dialogs get in the way — it acts on your real gallery
immediately, with no prompt, and `MANAGE_MEDIA` is a powerful grant.

Both editions install side by side (`com.whittle.photos.safe` / `com.whittle.photos.full`).

## Install

Download an APK from the [latest release](https://github.com/KNITIPKA/Whittle/releases/latest):

- `Whittle-Safe-0.80.apk` — the cautious edition
- `Whittle-Full-0.80.apk` — the direct-action edition

Verify the download against the published `SHA256SUMS.txt` if you like:

```bash
shasum -a 256 -c SHA256SUMS.txt
```

Whittle is not on Google Play yet; the Safe edition exists to make that possible later.

### Requirements

Android 13 (API 33) or newer, on `arm64-v8a` — the ABI every current phone uses.

## Privacy

Whittle is **fully offline**. It has **no `INTERNET` permission** at all, which means the promise
is enforced by the operating system rather than by a policy document: the app is structurally
incapable of sending your photos anywhere. There is no analytics, no crash reporting, no
Firebase, no Google Play Services, and cloud Auto Backup is switched off so even the settings
file stays on the device.

If you inspect the APK you will see one network-adjacent permission, `ACCESS_NETWORK_STATE`. It
is merged in by ExoPlayer, which uses it to notice connection changes during streaming — Whittle
only ever plays local files. It grants the ability to *read* whether a network exists, not to use
one, and without `INTERNET` no data can leave the app regardless.

## Building

```bash
./gradlew :app:assembleSafeDebug
```

Requires JDK 17+ (Android Studio's bundled JBR works) and the Android SDK with platform 37 and
build-tools 37.x. Other useful variants: `assembleFullDebug`, `assembleSafeRelease`,
`assembleFullRelease`.

To build *installable* release APKs, copy [`keystore.properties.example`](keystore.properties.example)
to `keystore.properties` and fill in your signing key. Without it the release build is left
unsigned, so the project still builds for anyone who clones it.

### Tech stack

- Kotlin + Jetpack Compose, Material 3
- AGP 9.3.1 (Kotlin 2.2.10 built in) · Gradle 9.6.1 · Kotlin DSL + version catalog
- `minSdk 33` · `targetSdk 37` · `compileSdk 37`
- [Coil 3](https://github.com/coil-kt/coil) for image loading, [jxl-coder](https://github.com/awxkee/jxl-coder)
  for JPEG XL, [Media3/ExoPlayer](https://github.com/androidx/media) for video
- A baseline profile module, so ART AOT-compiles the hot scroll and decode paths at install time
- Only free and open-source dependencies

## Contributing

Bug reports and pull requests are welcome — see [CONTRIBUTING.md](CONTRIBUTING.md) for the branch
and commit conventions, and [CHANGELOG.md](CHANGELOG.md) for what changed when.

## Third-party code

The grid scrollbar under `app/src/main/java/com/whittle/photos/ui/scrollbar/` is vendored from
the [ReFra gallery](https://github.com/IacobIonut01/Gallery) by IacobIacob01, under the Apache
License 2.0, with its copyright notice retained. Apache-2.0 is compatible with this project's
GPL-3.0 licence.

## Author

**KNITIPKA** — [Telegram](https://t.me/knitipka) ·
[Signal](https://signal.me/#eu/gXfCfTAgdX8qNuAaZ-L3ozxFAJ0qb1ObkD9t2TNTVr6iPYYMhVVOSrXw-5pjdEjb) ·
knitipka@proton.me

## License

Free and open-source software, released under the
[GNU General Public License v3.0](LICENSE).
