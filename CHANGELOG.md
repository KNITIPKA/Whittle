# Changelog

All notable changes to Whittle are documented here. The format follows
[Keep a Changelog](https://keepachangelog.com/en/1.1.0/).

## [1.0] – 2026-11-30

### Changed

- Reviewed the eight in-app languages and updated onboarding and trash text to reflect when Full applies swipe decisions.
- Dates, decimal separators and file-size units follow the selected app language.
- Settings shows the stable version number.

## 0.84 – 2026-11-30

### Fixed

- Keep the card's blurred backdrop in place when a video starts and when cards move forward in the stack.

## 0.83 – 2026-11-30

### Fixed

- Cover the video surface with its poster until the texture receives the first decoded frame.

## 0.82 – 2026-11-30

### Fixed

- Keep the Sort button stable while an album grid loads.
- Preserve the displayed image when a card moves to the front, leaves, or is restored. Downward undo requires its own gesture direction.
- Keep video posters visible until playback can display the first frame.
- Apply Full's queued swipe actions when leaving the deck or opening the system trash, so Android's progress panel stays out of active sorting.
- Keep the window's color mode stable across navigation.

## 0.81 – 2026-11-29

### Fixed

- Album selection and sorting now use the files shown in the grid.
- Consecutive video cards retain playback, and undo followed by a quick swipe keeps one exit animation.
- MediaStore operations run in order and split large selections into supported batches. Failed trash requests reconcile with the library.
- Limited media access preserves planning marks for photos outside the current selection.

### Changed

- Reduced duplicate image loads during swiping and moved album and library preparation off the UI thread.
- Introduced separate Full and Safe release certificates and a separate Safe upload certificate for Google Play.

## [0.80] – 2026-08-01

First public pre-release. Everything below describes the state of the app as published, not a
diff against an earlier public version — there wasn't one.

### Added

- **Swipe deck.** Card stack with spring physics: swipe right to keep, left to bin, down to undo,
  and (Full edition) up to favourite. Colour washes, KEEP/DELETE/FAVORITE stamps and one tuned
  haptic per decision.
- **Two editions from one codebase.** *Safe* holds only the ordinary media permissions and marks
  binned photos in an in-app bin, deleting the batch behind Android's own confirmation. *Full*
  additionally holds `MANAGE_MEDIA` and acts on the system trash and favourites immediately.
- **Gallery, albums and bin** with a draggable date fast-scroller, sort options, batch restore
  and per-item detail views.
- **JPEG XL support** via bundled libjxl — static and animated, with a persistent thumbnail cache
  and its own settings screen.
- **Video support**, ExoPlayer-backed, with an inline scrubber.
- **Material You** dynamic colour, light/dark/OLED themes, an optional blurred deck backdrop and
  a hand-tuned fallback palette.
- **Eight languages**: English, Ukrainian, German, French, Spanish, Portuguese, Italian, Polish.
- **Baseline profile** module so ART AOT-compiles the hot scroll and decode paths at install time.
- Release signing driven by a gitignored `keystore.properties`, so signed APKs can be published.

### Changed

- Version reads `0.80 · Pre-release` in Settings; `versionCode` is derived from the marketing
  string (80).
- The grid scrollbar is now the one vendored from the ReFra gallery (Apache-2.0), which measures
  in rows against real laid-out geometry instead of estimating from item indices.

### Removed

- **Favourites are gone from the Safe edition.** That edition never declares `MANAGE_MEDIA`, so
  the grant its onboarding step and Settings row asked for could never be given: the system
  screen does not list the app, and swipe-up then failed silently. Favourites are now a Full-only
  feature.

### Security

- No `INTERNET` permission, no analytics, no Play Services, and cloud Auto Backup disabled.

[1.0]: https://github.com/KNITIPKA/Whittle/releases/tag/v1.00
[0.80]: https://github.com/KNITIPKA/Whittle/releases/tag/v0.80
