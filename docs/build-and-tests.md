# Build and tests

This page explains how to build the Android app and how to run the test suites
that CI runs.

## Requirements

- JDK 17.
- Android SDK with platform 35 (for the app module).
- Gradle 8.6. The root project has a wrapper (`./gradlew`); CI uses Gradle 8.6.
- Python 3.12 and `pytest` for the Python tests.
- For `endpoint-kotlin`, an installed `gradle` in `endpoint-kotlin/`.

Create `local.properties` with your Android SDK path when Gradle asks for it:

```bash
echo "sdk.dir=$ANDROID_HOME" > local.properties
```

## Build the app

From the repository root:

```bash
./gradlew assembleDebug
./gradlew assembleRelease
```

The debug APK is written under `app/build/outputs/apk/debug/`. The release APK
is written under `app/build/outputs/apk/release/`. A local release build has no
release signing config unless the signing values are in the environment. CI
builds an unsigned release APK for checking. A published release is always
signed by the release workflow. See [Release process](release-process.md).

## Run the Android and module tests

```bash
./gradlew test
```

This runs the JVM tests in `app/` and in every `kotlin-core/` module. Tests use
Robolectric and Compose UI test rules for screen and semantics checks, and
Roborazzi for screenshot tests. They do not call Epic. Network tests use local
fake servers or fake transports.

Python reference fixtures in `kotlin-core/fixtures/` check that the Kotlin
ports match the reference Python behaviour.

## Run the other test suites

### Endpoint client tests

`endpoint-kotlin` is a separate Gradle build:

```bash
cd endpoint-kotlin
gradle test
```

### Python tests

Install pytest once:

```bash
python3 -m pip install pytest
```

Then run the same groups as CI:

```bash
# mode-launch
(cd mode-launch && bash run_tests.sh)

# voice-read
(cd voice-read && bash run_tests.sh)

# modetest
python3 -m pytest modetest/test_launch_mode.py \
  modetest/test_select_island.py modetest/test_audit22.py modetest/test_audit23.py

# presence probe
(cd kotlin-core/presence/tools && python3 -m unittest -v test_presence_probe.py)

# cloud sync download
python3 -m unittest discover -s test -p 'test_cloud_sync_download.py' -v

# release signer
python3 -m unittest discover -s test -p 'test_release_signer.py' -v

# mode experiments
python3 -m unittest discover -s test -p 'test_mode_experiments_audit19.py' -v

# audit 22 and 23 checks
python3 -m unittest discover -s test -p 'test_audit22_python.py' -v
python3 -m unittest discover -s test -p 'test_audit23*.py' -v

# endpoint-leader
python3 -m unittest discover -s endpoint-leader/tests -p 'test_*.py' -v
(cd endpoint-leader && bash tests/smoke.sh)
```

## CI jobs

`.github/workflows/build.yml` is the `Android CI` workflow. It runs on pushes
to `main`, `feat/**` and `fix/**`, on pull requests to `main`, and by hand.

| Job | What it checks |
| --- | --- |
| Version guard | `versionName` in `app/build.gradle.kts` matches the newest `CHANGELOG.md` heading; `versionCode` grows past the last release tag |
| Unit tests | `./gradlew test` |
| Endpoint client tests | `gradle test` in `endpoint-kotlin` |
| Python tool tests | The Python groups listed above |
| Build APKs | `./gradlew assembleDebug` and `./gradlew assembleRelease` after the checks pass |

The workflow uploads the debug APK as a short-lived artifact.

## Other workflows

| Workflow | Trigger | What it does |
| --- | --- | --- |
| `Android Release` | Push to `main` or manual | Tests, version check, signed release and rolling asset. See [Release process](release-process.md). |
| `Cosmetic names` | Weekly or manual | Refreshes the cosmetic name map and opens a pull request when names changed |
| `endpoint-catalog` | Manual | Rebuilds the v1 endpoint catalogue on `main` |
| `endpoint-catalog-v2` | Manual | Rebuilds the canonical v2 endpoint catalogue on `main` |

`tools/generate_cosmetic_names.py` reads the public cosmetic catalogue. If the
catalogue cannot be reached, it keeps the committed file and exits without an
error. The release workflow runs it before tests.

Dependabot checks Gradle files and GitHub Actions weekly or monthly and opens
small pull requests.

## Rules for a green main

See [Rules for main](MAIN_RULES.md).
