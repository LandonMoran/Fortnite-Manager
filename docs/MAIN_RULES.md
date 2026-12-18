# Rules for `main`

`main` must always compile and its tests must pass. A red `main` stops every
other branch and stops the rolling release build.

Several changes can land on `main` at the same time. A whole-file rewrite from
an old copy can lose another change.

## Before you push

1. Run the checks that cover your change. For an app change, run
   `./gradlew test assembleDebug`; use `assembleRelease` too when you can.
2. If your change touches any shared file, rebase on `main` immediately before
   you push, then run the checks again:
   - `app/src/main/java/com/fortnitecloudsync/data/ShellTabs.kt`
   - `app/src/main/java/com/fortnitecloudsync/data/TabSpeech.kt`
   - `app/src/main/java/com/fortnitecloudsync/ui/ShellScreen.kt`
   - `app/src/main/java/com/fortnitecloudsync/ui/PassesViewModel.kt`
   - the `MainViewModel*.kt` files
   - `app/build.gradle.kts`
   - `CHANGELOG.md`
   - shared files in `docs/`
3. Do not force-push. Do not revert another person's commit.
4. Keep `versionName` in `app/build.gradle.kts` equal to the newest
   `CHANGELOG.md` heading. Increase `versionCode` for a new version. See
   [Release process](release-process.md).

## When something is lost

Restore it from `main`'s history. Do not write a new version from scratch.
`docs/COVERAGE.md` and
`app/src/test/java/com/fortnitecloudsync/data/BuildFeaturesTest.kt` say what
must exist. If a test there fails, the build is missing a feature.
