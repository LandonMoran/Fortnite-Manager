# Library research for Fortnite Manager

This is the Task 2 research for the `chore/libraries` job. It looks beyond the approved libraries
(OkHttp + logging interceptor, Gson, kotlinx-datetime, DataStore, WorkManager, profileinstaller and
the Compose BOM already approved by the owner). Dates are as of December 2026.

The app is Kotlin 1.9.24, AGP 8.4.2, Gradle 8.6, compileSdk 34 and minSdk 26. That rules out
several current releases that require Kotlin 2.x, compileSdk 37 or Gradle 8.11+.

## What was added (clear wins)

| Library | Version | Last commit / release | Cadence | Licence | APK size added | minSdk | AndroidX/Jetpack | Replaces existing code? | Why added / risk |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| LeakCanary | 2.14 (`debugImplementation` only) | 2.14 released Jan 2024; active 3.x alpha line, last commit 2026 | irregular (alpha line active) | Apache-2.0 | **0 bytes in release APK** (debug-only) | 26 in this app (library supports lower) | No (Square) | No; adds debug memory checks | Clear win: memory leaks surface in debug without changing release size or behaviour. Risk: low, debug only. |
| Truth | 1.4.4 (`testImplementation` only) | 1.4.4 released 2024; 1.4.5 released Sep 2026 | about twice a year | Apache-2.0 | **0 bytes in APK** (test only) | n/a (Java 8) | No (Google) | No; test assertions | Clear win for the new MockWebServer/HTTP tests. Risk: low, test only. |

The approved Task 1/3 dependencies were also wired into the version catalog: OkHttp 4.12.0,
logging-interceptor 4.12.0, MockWebServer 4.12.0 (test), Gson 2.11.0, kotlinx-datetime 0.6.1,
DataStore Preferences 1.1.1, WorkManager 2.9.1 and profileinstaller 1.4.0. Those are requirements,
not research additions.

## Ranked short list (including what was not added)

| Rank | Library | Last commit / release | Cadence | Licence | APK size added | minSdk | AndroidX/Jetpack | Replaces existing code? | Reason / risk | Decision |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| 1 | LeakCanary 2.14 | active; 2.14 Jan 2024 | irregular | Apache-2.0 | 0 release bytes | debug | No | adds memory checks | Debug-only; finds leaks in Compose/ViewModel screens | **Added** |
| 2 | Truth 1.4.4 | 1.4.4 2024, 1.4.5 Sep 2026 | ~2/year | Apache-2.0 | 0 APK bytes | test | No | better assertions for new tests | Low risk, test only | **Added** |
| 3 | Turbine 1.2.1 | 1.2.1 Jun 2026 | few/year | Apache-2.0 | 0 APK bytes | test | No | Flow test helper | Good, but the app has no Flow-focused test blocker today; defer until Flow tests need it | Deferred |
| 4 | Timber 5.0.1 | last tagged release Aug 2021; commits Dec 2026 | dormant release line | Apache-2.0 | ~10–30 KB (R8) | 14 | No | could replace app log calls | App already has its own redacted `StatusLog`/`SessionLog`; swapping it is a redesign and the tagged release is very old | Rejected |
| 5 | MockK 1.14.12 | 1.14.12 Nov 2026 | quarterly | Apache-2.0 | 0 APK bytes | test (21) | No | mocking for tests | The modules use small fakes and exact fixtures; adding a mocking DSL is not needed and would invite test rewrites | Rejected |
| 6 | Roborazzi 1.82.0 | 1.82.0 Dec 2026 | frequent | Apache-2.0 | 0 APK bytes | test | No | screenshot tests | Would require baseline images and a visual-test workflow; also a redesign of how Compose tests are written | Rejected |
| 7 | Detekt 1.23.8 | 1.23.8 stable 2024; 2.x active | active | Apache-2.0 | 0 APK bytes | build tool | No | static analysis | Detekt 2.x needs Gradle 8.14/AGP 8.8.2; project is Gradle 8.6/AGP 8.4.2, and no lint change was asked for | Deferred |
| 8 | Coil 3.7.0 | 3.7.0 2026 | frequent | Apache-2.0 | ~400–600 KB (R8) | 21 | No | image loading | Coil 3.x needs Kotlin 2.3/compileSdk 37; app has no image-loading need in this job | Rejected |
| 9 | Room 2.8.x | active 2026 | 2–3/year | Apache-2.0 | ~1 MB+ (R8) | 23 | Yes (Jetpack) | local database | Room 2.7+ needs Kotlin 2; app has no database and this job does not add one | Rejected |
| 10 | Hilt 2.61 | active 2026 | frequent | Apache-2.0 | ~? (generated code) | 21 | Yes (Jetpack-style DI) | dependency injection | Needs KSP2/Kotlin 2 and would restructure ViewModels/services; a redesign | Rejected |
| 11 | Koin 4.2.2 | active 2026 | frequent | Apache-2.0 | ~300–500 KB (R8) | 21 | No | dependency injection | Needs Kotlin 2.3 and would restructure app wiring; a redesign | Rejected |
| 12 | Accompanist | latest 0.36.x; deprecated | maintenance only | Apache-2.0 | ~0–a few 100 KB | 21 | Jetpack-compatible | Compose helpers | Deprecated and a redesign; Compose BOM already supplies what the app uses | Rejected |
| 13 | Paparazzi 2.0 alpha | 2.0 alpha line | alpha | Apache-2.0 | 0 APK bytes | test | No | JVM screenshot tests | Alpha and needs newer Gradle/JDK tooling; visual tests are a redesign | Rejected |
| 14 | Kotest | active | frequent | Apache-2.0 | 0 APK bytes | test | No | test framework | Replacing JUnit 4/JUnit 5 is a test rewrite; no clear win | Rejected |
| 15 | dependency-analysis plugin 3.21 | active | monthly | Apache-2.0 | 0 APK bytes | build tool | No | build hygiene | Needs Gradle 8.11; project is Gradle 8.6 | Deferred |

## Not considered

- **Crashlytics and Sentry**: the owner said no. The app rarely crashes and its failures are network
  calls, which the plain-sentence failures and redacted log cover.
- **Anything that needs an account**: excluded by the brief. None of the added libraries needs one.
- **Anything that changes request bytes**: excluded. The shared OkHttp client keeps the caller's
  headers, order, body bytes and User-Agent; the byte-exact raw transports stay on their old path.

## Size note

LeakCanary (debug only) and Truth (test only) add **zero bytes** to a release APK. Sizes for rejected
libraries are approximate R8-shrunk estimates from their published artifacts, not measured APK
deltas; no rejected library was added, so none affects this build. The approved Task 1/3 libraries
add their normal R8-shrunk size to the release APK and are not counted as research additions.
