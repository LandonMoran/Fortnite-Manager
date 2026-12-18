# Architecture

Fortnite Manager is a single Android app. It calls Epic services directly. It
has no backend server of its own.

## Layers

```text
app UI (Compose, one activity)
  -> ViewModels and screen state
    -> pure Kotlin sentence and policy helpers
    -> repositories and clients in Gradle modules
      -> OkHttp calls to Epic services
  -> local storage (DataStore, app files, Android Keystore)
```

- The UI has one activity (`MainActivity`) and one root screen (`ShellScreen`).
- `ShellScreen` owns the tab row, the notice line and the active tab.
- Each tab has one composable and one ViewModel or state holder. A tab does not
  draw another tab.
- Every sentence the app speaks is built in a pure Kotlin helper. Compose only
  renders it. This keeps wording testable without a device.
- ViewModels run network calls off the main thread and keep one result per read.

## Sign-in and tokens

1. **Sign-in page.** `WebLoginScreen` opens Epic's sign-in page inside the app.
   The app watches the page redirect and reads the authorization code. It does
   not use a browser tab or ask you to copy a code.
2. **Device key.** The app makes a device auth record with Epic's Android client
   token route. The record holds a device id, secret and account id. Android
   Keystore encrypts it at rest.
3. **Silent renewal.** The device record renews the sign-in without a new code.
   If it cannot, the app falls back to the refresh token once. If that fails,
   it clears the saved sign-in and returns to sign-in with one plain message.
4. **Service tokens.** `TokenRoutes` maps each service to the token route and
   token kind it needs. Some services take the Epic access token. Others need
   an EOS token from the exchange code, a launch token for mode changes, or a
   presence token from the desktop exchange.
5. **One repair.** A call that returns `401` asks for one token repair. If the
   repair fails, the app says the call failed. It does not loop.
6. **Sign out.** Sign out clears the local sign-in. **Forget this device** also
   deletes the cloud device record, then clears the local copy.

Tokens, device secrets and account ids are never written to logs. A redaction
step strips known secret values and account ids from lines before they reach
any log. Tests cover this.

## HTTP clients

The clients live in separate Gradle modules by service area. Each client holds
one route, the token kind it needs, and a parser for Epic's reply.

- `cloudstorage` reads and writes Epic cloud storage.
- `fortnite` reads profile, store, quest and pass data.
- `eosparties` reads party and user records and makes party actions with an EOS
  token. It also maps chat and friends tokens.
- `partysocial` holds the game-facing party read, friends and chat clients.
- `presence` reads the account's own presence.
- `links` reads the live mode, playlist and map records.
- `launchlink` sends the next-launch or live-lobby change.
- `sprites` reads owned Sprites from the inventory route.

Each client reports an error as a typed result with a sentence code, HTTP status
and Epic error code. The UI shows the sentence. The session log can show the
call, file name, status, reply prefix and code location.

## Background work

- **`PartyLinkService`** is a foreground service with a dataSync notification.
  It reads the party on a timer, then updates the notification, the connection
  line and the log. It stops on sign out, when the switch is off, or when there
  is no saved sign-in. On Android 15 the system can stop the service after its
  time limit; the app handles that stop.
- **`BackupCleanupWorker`** runs daily through WorkManager. It keeps only the
  newest 10 settings backups. It does not use the network.
- **Startup refresh** refreshes the cosmetic name list or other local data in
  the background when the app starts.

Both background jobs are best effort. A failed job never blocks the UI.

## Local storage

| What | Where | Notes |
| --- | --- | --- |
| Saved sign-in | Encrypted preferences backed by Android Keystore | Device record, account name and tokens |
| App settings | Jetpack DataStore | Switches and small preferences |
| Settings backups | `fortnite-settings-backups/` in the app files folder | Newest 10; file name holds time and first 8 hash characters, never an account id |
| Cosmetic names | Asset in the APK | Built from `cosmetic-names.txt`; no network at use time |
| Crash trace | Private app file | Redacted trace from the last crash, shown in the log |
| Chat signing key | Private app storage | Cleared on sign out and on Forget this device |

## When something fails

The app has a safe start guard. If startup throws, the app shows one line about
the crash and opens in a reduced state instead of closing. The crash trace is
saved without tokens or account ids.

Damaged local settings are detected and reset to safe defaults. A missing or
corrupt cosmetic name list falls back to a readable label. A failed tab read
shows the failure and keeps a Retry control. It is not drawn as an empty list.

A refused mode change is not retried. A stale party write is retried once at
most. A refused token is repaired once.

## Accessibility design

The app is built for TalkBack first. The rules are:

- One row is one node. Child text is cleared so TalkBack does not read a row
  twice.
- A tab name is said once. Focus moves to the top of the tab when it opens.
- A notice is announced once. It is not repeated as a dialog title or a live
  region.
- A missing number is said as missing, not as zero.
- A result says what Epic kept, not only that the tap worked.
- Countdown speech is queued and said once per count.

See [Accessibility](accessibility.md) for the full rules and the manual check.

## Toolchain

| Tool | Version |
| --- | --- |
| Kotlin | 1.9.24 |
| Android Gradle Plugin | 8.4.2 |
| Gradle | 8.6 |
| JDK | 17 |
| compileSdk / targetSdk | 35 |
| minSdk | 26 |
| Compose BOM | 2024.06.00 |
| OkHttp | 4.12.0 |
| Gson | 2.11.0 |
| kotlinx-datetime | 0.6.1 |
| DataStore | 1.1.1 |
| WorkManager | 2.9.1 |

Tests use JUnit, Truth, MockK, Turbine, Robolectric, Roborazzi and Espresso.
LeakCanary runs only in debug builds.
