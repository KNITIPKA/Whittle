# Contributing to Whittle

Thanks for taking an interest. Bug reports, translations and pull requests are all welcome.

## Reporting bugs

Open an [issue](https://github.com/KNITIPKA/Whittle/issues) and say which **edition** (Safe or
Full), which **version** (Settings → Version) and which **Android version and device** you are
on. A screen recording of a gesture going wrong is worth a lot.

Please do not attach photos you would not want public.

## Building

```bash
./gradlew :app:assembleSafeDebug
```

You need JDK 17+ (Android Studio's bundled JBR works) and the Android SDK with platform 37 and
build-tools 37.x. Before opening a pull request, run:

```bash
./gradlew :app:assembleFullDebug :app:assembleSafeDebug :app:testFullDebugUnitTest :app:lintFullDebug
```

Both editions must compile: a change that only builds under one flavour is a broken change.

## The two editions

`app/src/main` is shared; `app/src/full` and `app/src/safe` hold the per-edition manifest and
resources. Behaviour is switched at runtime on `BuildConfig.IS_FULL`.

The rule that matters: **the Safe edition must never require `MANAGE_MEDIA`**, directly or by
implication. It is the edition intended for Google Play, and every destructive action in it goes
through Android's own confirmation dialog. If a feature cannot work without that permission, gate
it behind `BuildConfig.IS_FULL` rather than degrading it.

## Branches and commits

- `main` always builds. Nothing is committed straight to it.
- Work on a branch named for what it does: `feat/…`, `fix/…`, `perf/…`, `docs/…`, `release/…`.
- Commit as soon as a change works, and keep each commit to one topic — small self-contained
  commits are what makes a change traceable and revertable later.
- Write commit subjects in the imperative ("Add the JXL cache slider", not "Added" or "Adding"),
  under ~72 characters, and use the body to explain **why** the change is right rather than
  restating the diff.

## Code style

Kotlin official style (`kotlin.code.style=official`), 4-space indent, trailing commas. Comments
explain intent — why a threshold is what it is, why a workaround exists — not mechanics.

New user-facing text goes in `app/src/main/res/values/strings.xml` **and** all seven translated
`values-*` directories; a string added to only one locale will ship untranslated.

## Licence

By contributing you agree that your work is licensed under the
[GNU General Public License v3.0](LICENSE), the same terms as the rest of the project.
