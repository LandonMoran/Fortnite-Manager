# Rules for `main`

`main` must always compile and its tests must pass. A red `main` stops every
other chat, and it stops the rolling APK that Landon installs.

Several chats write to `main` at the same time. Each one used to rewrite whole
files from its own old copy, and a tab or a feature was lost that way.

## Before you push

1. `gradle test assembleDebug assembleRelease` passes locally.
2. If your change touches any of these files, rebase on `main` **immediately
   before you push**, then run the build again:
   - `app/src/main/java/com/fortnitecloudsync/data/ShellTabs.kt`
   - `app/src/main/java/com/fortnitecloudsync/data/TabSpeech.kt`
   - `app/src/main/java/com/fortnitecloudsync/ui/ShellScreen.kt`
   - `app/src/main/java/com/fortnitecloudsync/ui/PassesViewModel.kt`
   - `CHANGELOG.md`
3. Do not force-push. Do not revert another chat's commit.

## When something is lost

Restore it from `main`'s history. Do not write a new version from scratch.
`docs/COVERAGE.md` and `app/src/test/java/com/fortnitecloudsync/data/BuildFeaturesTest.kt`
say what must exist; if a test there fails, the build is missing a feature.
