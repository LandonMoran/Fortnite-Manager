# Fortnite endpoint tool (Kotlin)

This is a Kotlin port of our small Python test kit for Epic and Fortnite services.
It logs in with a one-time authorization code, keeps the session in a private file,
and talks to the Fortnite party, Creative and links services.

The code is plain Kotlin on the JVM. It has no Android-only calls, so it runs on a
desktop JVM and in tests. See [Android](#android) for the one limitation.

**All tests use a local mock HTTP server. This port has not been run against the
live Epic services.**

## What it does

- **Login.** Sends the one-time code to the Epic account service with the public
  Fortnite game client credentials. It asks for an `eg1` token, which is a signed
  JWT. Saves the session.
- **Permissions.** Reads the JWT `p` claim, which is a zlib-compressed list of
  permissions, and shows whether `social:party` is present.
- **Refresh.** Swaps the refresh token for a new pair of tokens and saves the new
  refresh token. A request refreshes first when the access token is within two
  minutes of expiry.
- **Party read.** Reads the current party: id, revision, config, members and member
  meta.
- **Party meta write.** Writes `Default:Key_j` to party meta with the party
  revision. Retries one time with a fresh revision after a `stale_revision` error.
- **Member meta write.** Writes the same kind of key to your own member record,
  with the member's own revision and no `meta` wrapper. Also retries one time.
- **Creative islands.** Reads your favorites and your history.
- **Links lookup.** Checks a mnemonic name and returns its link type, for example
  `BR:Playlist`.
- **Launch link.** Pushes one link code to the content service and reads the launch
  record back. That is what sets the mode Fortnite opens with. See [Launch link
  and the live switch](#launch-link-and-the-live-switch).
- **Live switch.** Switches a solo party to a Creative island for the next match.
  It writes your member matchmaking info, writes the party matchmaking info and
  the party config in one call, leaves the party once, then checks the link came
  back. It refuses a party of more than one member, a match and matchmaking.

## What it does not do

- It does not log in for you. You must get the one-time code from Epic first.
- It does not change settings, files or your locker.
- It does not make Fortnite use a playlist. See [Party meta and the game
  mode](#party-meta-and-the-game-mode).
- It does not delete a party. The newest code in this library removes you from a
  party, one time, with `DELETE .../parties/{partyId}/members/{accountId}`. No
  method here calls `DELETE .../parties/{partyId}`.
- It does not switch a party that has more than one member.

## Requirements

- Java 17 or later.
- Gradle 8 or later. The build files are in this folder; there is no Gradle
  wrapper, so use an installed `gradle`.

## Build and test

```sh
cd endpoint-kotlin
gradle build          # compile everything and run the tests
gradle :fortnite-api:test
gradle :cli:run --args="status"
```

The tests start a local web server on `127.0.0.1`. They never call Epic.

## Commands

Run the tool with `gradle :cli:run --args="<command>"`, or build a start script with
`gradle :cli:installDist` and run `cli/build/install/cli/bin/cli`.

| Command | What it does |
| --- | --- |
| `login <code>` | Saves a session from a one-time Epic authorization code. |
| `refresh` | Refreshes the access token and saves the new refresh token. |
| `status` | Shows the saved account, both expiry times and the permissions. No network call. |
| `party` | Shows the party id, revision, members, your member revision and the party meta. |
| `raw-meta` | Prints the party meta as JSON. |
| `set-playlist <mnemonic>` | Looks the name up, then writes it to `Default:Key_j` in party meta. |
| `launch-link <linkCode>` | Pushes a link code to the content service, then reads the launch record back. |
| `live-switch <linkCode>` | Switches a solo party to a Creative island for the next match. |
| `favorites` | Lists your favorite Creative islands. |
| `mnemonic <name>` | Looks up a mnemonic and shows its link type. |

Example:

```sh
gradle :cli:run --args="login 1234abcd"
gradle :cli:run --args="status"
gradle :cli:run --args="set-playlist playlist_defaultsolo"
gradle :cli:run --args="launch-link playlist_blastberrynobuildsolo"
gradle :cli:run --args="live-switch 1234-5678-9012"
```

Output is plain text: one item per line, labels before values, no colour, no
tables, no progress spinner. That suits a screen reader. Errors print one
`Error:` line and set exit code 1. Bad arguments set exit code 2.

The session file is `~/.fortnite-endpoint/session.json`. Set the
`FORTNITE_ENDPOINT_SESSION` environment variable to use another path.

## Security notes

- The session file holds a live access token and refresh token. It is written with
  owner read and write only (`rw-------`), through a temporary file that is renamed
  into place. The folder is created with owner-only access when this tool creates
  it. Treat the file like a password.
- Tokens are never printed. `EpicSession.toString()` hides both tokens, and every
  log line passes through the redactor.
- Error messages and error bodies from servers are redacted before they reach you.
  Bearer tokens, JWTs, `access_token=` style fields and JSON token fields become
  `<redacted>`.
- The client id and client secret in this code are the public credentials of the
  Fortnite game client. They ship with the game and with open-source libraries.
  They identify the game, not you. Your account is identified by the tokens.
- No secret belongs in this repository. Do not commit a session file. The
  `.gitignore` ignores `session.json`.
- Logging goes to standard error by default. An app can set `EpicLog.sink` to its
  own writer, or to `{}` to turn logging off.

## Party meta and the game mode

This is the honest part.

We wrote the playlist mnemonic to party meta with the Python version of this tool
against the live service. The write worked: the service answered with success and
the new value was in the party meta. The game did not change its mode. Fortnite
ignored the key. The mode is chosen by the game client, and the client does not
take it from this party meta key.

So `set-playlist` is a safe way to store a checked mnemonic next to the party. It
does not change what you play. Do not expect a mode change, and do not treat the
write as a feature that changes the game.

## Launch link and the live switch

These are the two routes that were proven against the live services. Both are in
this port with fake-server tests.

### Launch link

1. `POST https://content-service.bfda.live.use1a.on.epicgames.com/api/content/v2/launch/link/{linkCode}`
   with the body `{}`.
2. `GET /api/content/v2/launch-data` reads the record back.

The push reply has one `status`:

- `queued`: Fortnite was not running. The link waits for the next launch. No
  restart is needed: launch the game and it opens the link.
- `notified`: Fortnite was running and was told now. A running game may wait for
  the next match or the next start, so restart it if the mode does not change.

The record is `{"$op":"LAUNCH_LINK_CODE","$ver":1,"linkCode":"..."}`, or an
empty object when nothing is set. `launch-link` compares the two and warns when
Epic saved another code.

Use `mnemonic <name>` first. That check is read-only, and it refuses a name that
the links service does not know or that is not a playlist or an application.

### Live switch

The live switch changes the island of a solo party. `live-switch <linkCode>`:

1. Reads the party. It refuses, and writes nothing, when the party has more than
   one member, when the party state is not `BattleRoyaleView`, when a match is
   joined in progress, or when your member record holds a match session id.
2. Writes `Default:MatchmakingInfo_j` to your own member record: the path
   `islandSelection.island.LinkId`, a fresh 32 hex upper `matchmakingId` and
   `timestamp` now.
3. Writes `Default:PartyMatchmakingInfo_j` and the party `config` in one PATCH.
4. Sends `DELETE /party/api/v1/Fortnite/parties/{partyId}/members/{accountId}`
   once. That is a member leave. The client joins a new party and reads the
   member meta back.
5. Polls the party list until the party returns, then reads the member
   `Default:MatchmakingInfo_j` and compares its `LinkId` with the code that was
   written.
6. If the client wrote its own link, reads the `timestamp` the client wrote,
   writes the member meta again with our link and a `timestamp` one second
   later, and polls again. It tries this at most 3 times. This works because the
   client keeps its own value when its timestamp is newer.

The command says whether the link survived. It prints every read with the
timestamps it saw and wrote, in milliseconds. If the client kept its own value
after 3 retries, the command says so plainly. A party that does not come back in
20 seconds is reported as an error, and the member write stays saved.

Limits:

- The island is chosen by the game client. The switch tells the client which link
  to read; it does not confirm that the screen changed. `live-switch` reports what
  Epic holds.
- One member only. In a party of two or more, the island would change for
  everyone, so the tool refuses.
- The code is not checked against the links service here. A wrong code is stored
  as written. Check it with `mnemonic` first.

## Android

The library is written for Android apps:

- No Android-only APIs. `fortnite-api` is a plain JVM library, so the same code
  runs in unit tests and on a desktop.
- Every network call blocks. Call the clients from a worker thread or a coroutine
  dispatcher, never from the main thread.
- Output is plain text and easy to announce. The CLI is a reference for the app,
  not a requirement.
- The session path is a parameter. Pass
  `File(context.filesDir, "session.json").toPath()` so the file stays in app-private
  storage.
- Logging can be redirected with `EpicLog.sink`.

One limitation: the default transport, `JdkEpicTransport`, uses
`java.net.http.HttpClient`. That class is part of Java 11 and later, but it is not
part of the Android SDK. The library depends on the small `EpicTransport`
interface instead, so the app can add an Android transport with
`HttpURLConnection` or OkHttp, and pass it to `EpicAuth`, `PartyClient`,
`CreativeClient` and `LinksClient`. Nothing else in the library needs Java APIs
that Android lacks.

## Layout

```
endpoint-kotlin/
  fortnite-api/                 library module
    src/main/kotlin/com/fortnitecloud/endpoint/
      EpicEndpoints.kt          service URLs and public client credentials
      PartyMeta.kt              encode and decode meta values
      MatchmakingMeta.kt        the island selection and party matchmaking values
      LaunchClient.kt           launch link push and launch record read
      PartyClient.kt            party read, party meta write, member meta write, leave
      party/LiveSwitch.kt       the solo island switch, with its refusals
      CreativeClient.kt         favorites and history
      LinksClient.kt            mnemonic lookup
      auth/                     login, refresh, JWT permissions, session file
      http/                     transport, errors, logging, request helper
      party/                    party and member models
    src/test/kotlin/            JUnit 5 tests and the mock server
  cli/                          command line tool
  README.md
```

## Tests

The JUnit 5 suite covers:

- Login sends the right form fields and Basic auth, then saves the session with
  owner-only permissions.
- Refresh rotates both tokens, keeps account details, and refreshes automatically
  inside the two minute window.
- A party read parses a real-shaped response with config, members, member meta and
  party meta.
- The party PATCH body is exactly
  `{"revision": n, "config": {...}, "meta": {"update": {...}}}`.
- The member PATCH body is exactly `{"revision": n, "update": {...}}` with the
  member revision and no `meta` wrapper.
- A `stale_revision` answer retries one time with the fresh revision, and a second
  stale answer is reported without another retry.
- HTTP 204 counts as success.
- No token appears in a log line, an error message or `EpicSession.toString()`.
- The launch push is a `POST` with the body `{}` and the bearer token. `queued`,
  `notified` and an unknown status are read correctly, and an empty record is not
  a failure.
- `setMode` reads the record back and reports a code that Epic saved instead of
  the one that was pushed.
- The live switch writes the member path `islandSelection.island.LinkId`, a 32 hex
  upper matchmaking id and a timestamp in the Epic shape.
- The party PATCH holds the revision, the whole config and the party matchmaking
  info in one body.
- The live switch sends exactly one `DELETE`, and its path is the member leave.
  No test ever sees a delete of a party.
- A party of two, a match, matchmaking and a joined-in-progress party are each
  refused with no write and no delete.
- A party that does not come back is an error. A link that does not survive is
  reported and not hidden.
- A lost race is retried with the client timestamp plus one second, and the retry
  holds. Three failed retries end with a plain report, and a first poll that
  already holds our value sends no retry.
- A stale member revision retries one time with the fresh version.
- Tokens stay out of the launch and live-switch log lines.

What the tests do not cover: live Epic responses. The fixtures copy the shape of
the live service, but they are not captured traffic. The live switch has not been
run from this Kotlin code against Epic.
