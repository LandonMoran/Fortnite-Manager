# Changelog, older releases

The newest releases are in [CHANGELOG.md](../CHANGELOG.md). This file keeps
every entry that was written before 1.0.9, and the 1.0.9 entry, unchanged.

## [1.0.9] - 2026-12-12

### Changed — the words
Every sentence a person hears through TalkBack now says one thing, in the active
voice, in the order a listener needs it: what this is, whose data it is, what
happened, and what to do next. No sentence says "see", "look", "tap" or a colour.
The app is Fortnite Manager in every sentence.

- **Party.** The joinability line says the state once: "Who can join: anyone",
  "Who can join: only people you invite", or "Who can join: nobody". The
  buttons say what a press does, for example "Let anyone join your party" and
  "Let only people you invite join your party". Joining, leaving, kicking,
  promoting and the invite and join-request answers all say what changed.
- **Shop.** Each offer line says the name, the price and the state, and the buy
  buttons say "Buy <name> for <price> V-Bucks". A refusal says why nothing was
  bought.
- **Locker.** The slot lines say what is equipped or "nothing equipped". The
  equip, archive and style buttons say what a press changes, and a change says
  which item now holds which slot or style.
- **Files.** The upload, download and delete lines say which file and what
  changed. The delete-file question says it deletes the file from Epic's cloud
  and that the copy on the phone stays. The copy button on the status log is
  named "Copy the status log".
- **Fortnite settings.** Each setting says its game tab, its name, its current
  value and its default. "Save to Fortnite" says it uploads the draft, and the
  saved copy at `Downloads/FortniteCloudSync/ClientSettings.Sav.bak` is named in
  the sentence that follows a save.
- **Account.** The sign-in screen opens with one sentence that says whether a
  sign-in is saved, whose account it is, and what the next step is.
- **Mode switch.** The switch says the mode and the team size before it sends,
  then says what Epic did: "Epic told the game to switch. The lobby should change
  now." A refused switch says why and adds "Nothing was sent."
- **Tab announcements.** Opening a tab says the tab name and its state in one
  sentence, for example "Quests tab. 7 quests." or "Party tab. No party." The
  countdown is still spoken once per threshold on any tab, and the status line
  stays the heading at the top.

### Fixed — sign-in
- **The token request tries IPv4 first.** A dead IPv6 path no longer holds the
  request until it times out.
- **A stopped token request says which step stopped.** The app shows the last
  step (address lookup, connection, sending the code, Epic's status) in the bar.
- **Sign-in no longer waits with no message and no longer stops after the code.**
  The request has a hard 30 second limit, the page stays open while the code is
  traded, and a failure shows its reason with a **Try again** button.

## [Unreleased]

### Fixed — 1.0.7
- **A first run no longer says a sign-in ended.** With nothing saved there is no
  saved sign-in, so the app says nothing about one. The sign-in screen shows
  "Not signed in yet." and a button named "Sign in to Epic".
- **The saved sign-in is proved before any signed-in screen opens.** One cheap
  call to Epic's own token check runs at launch. A token Epic rejects is cleared
  and the sign-in screen opens with one sentence that says what to do next. A
  call that gets no answer keeps the sign-in but still opens the sign-in screen,
  so account and party data never sit behind a token that was not proved.
- **The words are written for a blind listener.** Tab, button, state, error and
  progress sentences now say the thing and its state, name the action and its
  result, and never say "see", "look at", "tap the icon", a colour or a
  position. The fixed sign-in screen sentences live in `strings.xml`.

### Added
- **`mode live`: change the Fortnite lobby now.** `mode set` still sets the
  next launch; `mode live <name>` changes the lobby that is open, in a solo
  party. It writes the member meta, the party meta with his exact config, and
  removes his own membership once, then polls for the client to rejoin. The
  client keeps our link only when our timestamp is one second ahead of the
  timestamp it wrote, so the tool reads that timestamp, writes ours one second
  later, and tries three times at most. It refuses a party of more than one
  member, a match and matchmaking, and it never deletes the party. Every
  timestamp and attempt goes to `.session/live.log`.
- **Fortnite settings editor.** Open your account's `ClientSettings.Sav` from the
  file list and change single settings instead of only replacing the whole file.
  The settings use Fortnite's own tabs, sections and names, with the game's default
  shown for each one; a search box finds a setting by name or description. Changes
  stay in a draft until **Save to Fortnite** uploads them, and the file from before
  the save is kept at `Downloads/FortniteCloudSync/ClientSettings.Sav.bak`.
- The editor is FA11y's settings code (its ClientSettings reader/writer, the
  settings catalog and the game's defaults), copied into the app's Python backend
  as `fa11y_settings/` and `data/`, so it runs on the phone through Chaquopy.

### Changed
- **The download is about half the size.** Android stored the embedded Python
  libraries uncompressed, which cost about 8 MB of the APK for nothing; they are
  compressed now and Android unpacks them once, at install time. Unused translated
  resources are also dropped. The release build went from 22.3 MB to 13.0 MB, and
  the debug build from 36.9 MB to 27.8 MB. The build that the install link offers
  is now the code-shrunk release build instead of the debug build.
- **Sign-in now follows FA11y's flow.** The app opens Epic's own sign-in page, asks
  Epic's redirect page for the code once the browser is signed in, and reads the
  answer from page text or page source (`fa11y_epic/epic_redirect.py`, copied from
  FA11y unchanged). The manual URL/JSON/code paste screen is gone. When Epic says
  the browser is not signed in to Fortnite yet, the app goes back to the sign-in
  page and says so, instead of failing with no reason.
- **The settings editor does much less work.** A change now sends back only the
  setting that changed (about 0.5 KB instead of about 72 KB), so the app parses one
  small message and redraws one row instead of the whole list. The Python side also
  reports how long it took (`ms`), and the app logs a warning when a change takes
  more than 120 ms.

### Fixed
- **The token request now tries IPv4 first.** One phone's name lookup gave 9 IPv6 and
  7 IPv4 addresses, and the request stopped right after the lookup, even though the same
  phone loaded Epic's pages in the sign-in browser. `requests` connects to the addresses
  one at a time, so a dead IPv6 path holds it until the timeout and the IPv4 addresses are
  never tried; a browser tests both at once. The token request and the token check now
  put the IPv4 answers first, keep the IPv6 answers behind them, and check the first two
  IPv4 addresses with a 3 second limit, which the bar shows. The step log also counts the
  IPv4 and IPv6 answers instead of printing all of them.
- **The sign-in screen now says which step of the token request stopped.** The request
  writes each step to a file (the address lookup, the connection, sending the code,
  Epic's status), and the app logs them and shows the last one in the bar when Epic does
  not answer. A slow address lookup is caught separately, because the request timeout
  does not cover it.
- **Sign-in no longer waits forever on Epic's answer.** The token request is one
  blocking call, so the old 45 second coroutine timeout could not stop it: the app
  waited with no message. The request now runs on its own thread with a hard 30 second
  limit, the app logs when it starts, how long Epic took, and why it failed, and the
  sign-in screen shows that reason with a **Try again** button. The request timeouts
  are 8 s to connect and 15 s to read, so Epic's answer fits inside the limit.
- **Sign-in no longer stops after the code is read.** The sign-in page closed the moment
  the code was found, and the code was then traded for a token with no time limit and
  no message, so a slow or refused exchange looked like a freeze. The page now stays
  open and says "Signing you in with Epic…", the exchange gives up after 45 seconds
  with a clear message, and **Start over** gets a fresh code. The token request now
  uses the host FA11y uses, shorter timeouts, and unquoted codes.
- The sign-in page now says to finish signing in on the page (two-step codes included)
  instead of looking idle, and Epic's redirect page is read 1.2 s after it loads, so a
  code that the page fills in late is not missed.

## [1.0.1] - 2026-06-25

### Changed
- Compressed the release build with R8 code shrinking/obfuscation and resource
  shrinking, cutting the release APK from ~31 MB to ~22 MB (~29% smaller). This
  only affects the Kotlin/Compose app code; the embedded Python runtime is
  unchanged. Added ProGuard keep rules for Chaquopy, the Python bridge, data
  models, and reflectively-created ViewModels. Verified on-device (login,
  download, upload) via 1.0.1-beta1.

## [1.0.0] - 2026-06-25

First release of the **Android app**. It brings the desktop tool's Epic Games
cloud-storage features to your phone, reusing the same Python backend so the
auth and cloud logic stays identical to the desktop script.

### Added
- **Android app** built with Jetpack Compose, embedding the Python backend via
  Chaquopy (the desktop auth/cloud-storage code runs unchanged on-device).
- **In-app Epic Games sign-in** — log in inside the app with a built-in browser
  (supports Epic, Xbox, and 2FA); the authorization code is captured
  automatically, with no copy/paste. A manual paste flow remains as a fallback.
- **Cloud file management** — list the files in your Epic cloud storage, with optional
  filtering of restricted/platform files (Switch, UUID-named saves).
- **Downloads** — a per-file download button (one tap grabs just that file) plus
  "Download All". Files are saved to the public **`Downloads/FortniteCloudSync/`**
  folder so they're visible and shareable in the Files app. Re-downloads replace
  rather than duplicate.
- **Uploads & delete** — upload one or more files (replacing same-named cloud
  files) and delete cloud files with confirmation.
- **Status log** with a copy-to-clipboard button on every screen for easy
  troubleshooting.

### Build & distribution
- Every build is signed with one shared key, so updates install in place with no
  uninstall/reinstall, and a future store release can update over sideloaded
  builds.
- CI publishes a debug APK to a rolling `android-latest` GitHub Release for
  direct, no-zip installation; tagged `v*` releases publish versioned APKs.

### Notes
- Targets `arm64-v8a` devices.
- `.sav` files are encrypted by Epic; the app downloads/uploads them intact but
  cannot read their contents (only Fortnite can apply them).
