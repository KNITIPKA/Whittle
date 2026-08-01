# Whittle — working notes

Material You photo sorter for Android. Kotlin + Jetpack Compose, one codebase, two product
flavours. Published at **https://github.com/KNITIPKA/Whittle** (public, GPL-3.0).

## Git workflow — follow this for every change

The project is on GitHub now, and the history is what makes a change traceable and revertable.
Treat these as rules, not preferences:

- **`main` always builds.** Never commit directly to it.
- **Branch per change**, named for what it does: `feat/…`, `fix/…`, `perf/…`, `docs/…`,
  `release/…`. Merge into `main` when it works.
- **Commit as soon as something works**, and keep each commit to a single topic. After every
  meaningful addition or fix — not at the end of a long session. Small self-contained commits are
  what allow `git revert <sha>` or `git checkout <sha> -- <file>` to undo one thing without
  dragging in others.
- **Imperative commit subjects** under ~72 characters ("Add the JXL cache slider"). The body
  explains *why* the change is right, not what the diff already shows.
- **Never add AI attribution** — no `Co-Authored-By: Claude`, no "Generated with Claude Code", no
  robot emoji — in commits, tags, PR descriptions or release notes. Everything is authored by
  `KNITIPKA <knitipka@proton.me>`. This applies to the GitHub UI as much as to git itself.
- **Releases** are an annotated tag `vX.YZ` plus a GitHub Release carrying signed APKs for both
  editions. `versionCode`, `versionName` and `CHANGELOG.md` are bumped in the same commit.

## Build

No system JDK on this machine — use Android Studio's bundled JBR:

```bash
JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home" ./gradlew :app:assembleSafeDebug
```

Both flavours must compile before anything is committed:

```bash
JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home" ./gradlew :app:assembleFullDebug :app:assembleSafeDebug :app:testFullDebugUnitTest :app:lintFullDebug
```

Signed release APKs need `keystore.properties` (gitignored — see `keystore.properties.example`).
Without it the release build is unsigned, which is intentional so CI still works.

## The two editions

`app/src/main` is shared; `app/src/full` and `app/src/safe` carry the per-edition manifest and
resources. Behaviour switches at runtime on `BuildConfig.IS_FULL`.

- **Full** (`com.whittle.photos.full`, sideload) holds `MANAGE_MEDIA`. Swipes act on the system
  trash and favourites immediately, with no dialog. Onboarding requires the grant.
- **Safe** (`com.whittle.photos.safe`, intended for Google Play) holds only the ordinary media
  permissions. Binned items go to an in-app bin and are deleted behind Android's own
  confirmation. **It has no favourites at all** — `favoritesEnabled` is hard-gated on
  `BuildConfig.IS_FULL`, which switches off swipe-up, the gold stamp, the dock's third target and
  the grid badge together.

**The Safe edition must never require `MANAGE_MEDIA`**, directly or by implication. If a feature
needs it, gate the feature behind `BuildConfig.IS_FULL` instead of degrading it — a UI that asks
for a permission the manifest does not declare is dead UI, which is exactly the bug 0.80 fixed.

## Conventions

- Kotlin official style, 4-space indent, trailing commas. Comments explain intent (why a
  threshold is what it is, why a workaround exists), not mechanics.
- New user-facing strings go in `values/strings.xml` **and** all seven `values-*` locales
  (uk, de, fr, es, pt, it, pl). The `localeFilters` list in `app/build.gradle.kts` and
  `res/xml/locales_config.xml` must stay in sync with `AppLanguage` when a language is added.
- Whittle has **no `INTERNET` permission** and never will. No analytics, no Play Services.
- The scrollbar under `ui/scrollbar/` is vendored from the ReFra gallery under Apache-2.0. Keep
  its copyright header; changes there should stay minimal and marked.
