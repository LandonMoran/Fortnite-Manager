# Release process

Releases are built and published by GitHub Actions. A release is triggered when
`main` has a version that has no matching tag yet.

## Versioning

The version lives in two places:

- `app/build.gradle.kts`: `versionName` and `versionCode`.
- `CHANGELOG.md`: the newest heading.

Rules checked by CI and by the release workflow:

1. `versionName` is a plain `x.y.z` value.
2. The newest `CHANGELOG.md` heading has the same version as `versionName`.
3. `CHANGELOG.md` has exactly one entry for that version.
4. `versionCode` is a number.
5. `versionCode` is greater than the last release tag's code. If the tag for
   this version already exists, `versionCode` must stay the same.

A release tag is named `v` plus the version, for example `v1.0.73`. A version
with a hyphen, such as `1.0.1-beta1`, is published as a pre-release.

## Release workflow

`.github/workflows/release.yml` has two jobs.

### 1. Verify

The `verify` job runs on the pushed commit:

- refreshes the cosmetic name map;
- runs the Android and module tests;
- runs the endpoint client tests;
- runs the Python test groups;
- checks the version and `CHANGELOG.md`.

A release is not cut when a test fails.

### 2. Build and publish

The `release` job:

1. Reads `versionName` from `app/build.gradle.kts`.
2. Checks whether tag `v<version>` exists. If it exists, the job only refreshes
   the rolling asset.
3. Checks out the tagged commit's tree. The APK is built from that tree, not
   from a newer branch head.
4. Refreshes the cosmetic name map again.
5. Checks that the four signing secrets exist. If any is missing, the job stops.
6. Writes the keystore to a temporary runner path for this run only.
7. Builds the release and debug APKs with `REQUIRE_RELEASE_SIGNING=1`.
8. Runs `tools/check-release-signer.sh` on the release APK. It fails if the
   signer is a debug key, the old repository key, or has more than one signer.
9. Deletes the keystore from the runner, even if a step failed.
10. Creates the tag and GitHub Release with:
    - `FortniteCloudSync-v<version>-release.apk`
    - `FortniteCloudSync-v<version>-debug.apk`
    The release body is `CHANGELOG.md`.
11. Replaces the asset `app-release.apk` in the rolling release
    `android-latest-settings` with the same signed build. The rolling group
    allows only one writer at a time.

The workflow can also be started by hand from the Actions tab.

## Release signing

The release key is not in the repository. It lives in four GitHub Actions
secrets. See [Release signing](RELEASE_SIGNING.md) for the secret names, the
signer check and the key rotation steps.

## After a release

- The newest release is on the repository's Releases page.
- The rolling release `android-latest-settings` carries the same release APK
  under the name `app-release.apk`.
- Users on the same signing key can update in place.
- If the signing key changes, users must install one build by hand. Android
  asks them to remove the old app first.

## Release history

`CHANGELOG.md` holds recent releases. `docs/CHANGELOG-OLDER.md` holds older
entries that were moved out to keep the main file short.
