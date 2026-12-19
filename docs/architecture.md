# Architecture

Fortnite Manager is one Android app. It has no backend server. The phone talks
to Epic services directly.

## Layers

Data moves through four layers:

```text
Compose screens
      |
View models and controllers
      |
App data layer: repositories, bridges, session, storage
      |
kotlin-core modules -> HTTP clients -> Epic services
```

| Layer | Where it lives | Job |
| --- | --- | --- |
| Screens | `app/src/main/java/com/fortnitecloudsync/ui` | Draw each tab, speak each result, collect user actions |
| View models and controllers | `ui/`, `data/` | Hold state, call the data layer, enforce one action at a time |
| App data layer | `data/`, `data/bridge`, `data/token`, `service/` | Join modules, save settings, keep the session, run background work |
| Plain Kotlin modules | `kotlin-core/` | Talk to Epic, parse replies, read and write game data |
| Shared HTTP | `kotlin-core/http` | One OkHttp client, retries, gzip, redaction and time helpers |

The main view model is split by area: auth, party, chat, app settings, Fortnite
settings, shell, state and shared fields. The Locker, Shop, Progress, Passes and
Sprites tabs have their own view models. `ShellScreen` draws the seven tabs and
the Shop screen when it is open from Home.

Most display text is built in pure Kotlin helpers under `data/`, so tests can
check exact sentences without a screen. Examples are `StatusLine`, `TabSpeech`,
`HomeLines`, `LockerLines` and `ShopRows`.

## Sign-in and tokens

1. The app opens Epic's own sign-in page in an in-app browser view.
2. It reads the one-time authorization code from Epic's reply page. The user
   does not copy or paste a code.
3. It trades the code for an Epic token and saves the session in private
   storage.
4. After sign-in, the app creates a device key through the Android game client.
   The device key and its secret are stored encrypted with a key from the
   Android keystore.
5. Later launches renew the sign-in with the device key first. A saved refresh
   token is the fallback. A new browser sign-in is the last resort.

`SessionKeeper` owns the saved sign-in. `DeviceKeySession` handles the device
key. `Session` is the app-wide entry point and also clears the session on sign
out and on **Forget this device**. A pending sign-out is finished at the next
launch before any saved sign-in is proved.

The startup proof of a saved sign-in retries up to 3 times with a 1.5 second
pause between tries. It keeps the checking state while it retries. A timeout or
no answer never clears the saved sign-in. The sign-in is cleared only on a real
401 or 403 reply from Epic. The verify request uses a 3 second connect timeout
and a 5 second read timeout, so one check fits inside the 15 second proof limit.
The request bytes stay identical to the Python reference.

Different Epic services take different token classes. `TokenRoutes` is the one
place that maps a service to its token route. The party, chat and friends
services take one class; the locker, shop and mode list take another; presence
takes its own. A refused token is repaired once, then the app reports a plain
failure. It never loops.

Tokens, device keys and account ids are removed from logs and error text by the
redactors in `kotlin-core/http` and `app/data/token`.

## HTTP clients

Most calls go through the shared OkHttp client in `kotlin-core/http`. It has:

- one timeout policy;
- opt-in gzip for large replies;
- one 401 token repair;
- one retry for a dropped call or a 5xx on a safe read;
- one log and redaction path;
- Gson for new JSON parsing and kotlinx-datetime for dates.

A few calls stay on byte-exact raw clients because their request bytes match the
Python reference and tests compare those bytes. These are the cloud storage
calls, the sign-in page and token calls, and the launch-link call.

## Background work

### Party link service

`PartyLinkService` is a foreground service with a visible notification. It
reads the party on a heartbeat: 15 seconds while the screen is on and 60 seconds
while it is off. After a failure the wait grows. Each answer updates:

- the connection line;
- the party snapshot used by the Party tab;
- one session log line;
- the notification sentence.

The service takes a short partial wake lock for each read while the screen is
off. It stops when the user signs out, turns the party link switch off, or has
no saved sign-in. Android 15 has a time limit for this service type; the app
handles the timeout and says one plain line.

### Presence polling

`PresenceController` polls Epic presence only while the app is resumed and the
screen is on. It reads the player count and match state from the app's own
presence record. The countdown speech uses the same reading and says each count
once.

### Daily cleanup

`BackupCleanupWorker` is a WorkManager job that runs once a day. It deletes old
local settings backups and keeps the newest 10. It does not use the network.

## Local storage

| Data | Where it lives |
| --- | --- |
| App settings, countdown switch, saved mode names, last settings file | Preferences DataStore |
| Session tokens | Private app storage |
| Device key | Private app storage, encrypted with the Android keystore |
| Settings backups | App files folder, newest 10 kept |
| Locker cache | App files folder, scoped to the account |
| Crash trace | App files folder, secrets removed, shown in the Log screen |

Android backup is disabled. The backup rules also exclude the saved sign-in and
device key.

## Startup and failure handling

Startup disk, DataStore and WorkManager work runs off the main thread. A saved
setting is loaded before the first screen is drawn.

- `StartGuard` catches a crash in the start window and opens a safe mode once.
- `CrashTrace` saves an uncaught error locally with secrets removed. The Log
  screen shows it on the next launch. Nothing is uploaded.
- A damaged saved settings file is restored from the last good copy or reset to
  defaults.
- `LaunchGuard` allows one mode launch at a time and does not retry it.
- List keys include their position where a game list can hold duplicate names.
  This stops Compose from failing on duplicate keys.

## Accessibility design

Accessibility is part of the structure, not a later pass:

- Each row is one node with one sentence. A row is not read once as text and
  again as a description.
- A tab control says its plain name, role and selected state once.
- Opening a tab puts focus at the top of the screen.
- A notice, refusal or failure is announced once.
- Values say their source or state. A missing value says it is not known.
- Countdown speech goes through the phone's announcement queue and is said once
  per count.

See [Accessibility](accessibility.md) for the rules and the manual check.

## Toolchain and libraries

| Item | Version or choice |
| --- | --- |
| Language | Kotlin 1.9.24 |
| Android Gradle plugin | 8.4.2 |
| Gradle | 8.6 |
| JDK | 17 |
| compileSdk / targetSdk | 35 |
| minSdk | 26 |
| UI | Jetpack Compose, Material 3, Compose BOM 2024.06.00 |
| Networking | OkHttp 4.12.0, Gson 2.11.0 |
| Time | kotlinx-datetime 0.6.1 |
| Local settings | DataStore Preferences 1.1.1 |
| Background | WorkManager 2.9.1, foreground service |
| Profiles | profileinstaller 1.4.0 |
| Tests | JUnit, Robolectric, Roborazzi, Truth, MockK, Turbine, Espresso accessibility |
| Debug | LeakCanary (debug builds only) |

Versions are in `gradle/libs.versions.toml`.
