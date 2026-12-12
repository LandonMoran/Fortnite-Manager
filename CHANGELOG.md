# Changelog

All notable changes to this project are documented here.

## [1.0.19] - 2026-12-12

### Added — a device key keeps him signed in
- **One key, made right after the first sign-in.** The app asks Epic for a
  `deviceAuth` key with the new login token and stores the device id, the account
  id and the secret. A stored key is never made a second time.
- **The key is encrypted.** The secret is written with AES-GCM, and the AES key
  lives in the Android keystore. It is never written in plain preferences, never
  logged and never spoken.
- **The renewal order is fixed.** A live access token is used as it is. When it
  has run out, the saved key is tried first; if Epic refuses it, the saved refresh
  token is tried next. If both fail, the sign-in screen says "Sign in to Epic
  again. Your saved key no longer works."
- **The key grant uses the Android game client.** Epic refuses that grant for the
  PC client with 400 `unauthorized_client`, so the Android client is used for this
  step only. Every other call keeps the client it uses today.
- **The key token is a normal login token.** The presence and party steps mint
  from it through the same exchange call, so nothing else changed.
- **One line when the key is used, once.** "Signed in with your saved key." A
  normal launch, where the saved token still lives, says nothing extra.
- **Forget this device.** A button in the Account area clears the key and the
  sign-in, and says "Device key removed. You will need to sign in again."

### Changed — the rolling install link now carries the newest build
- **The tagged release replaces the rolling `app-release.apk`.** That asset is the
  file installed from the stable link, so the link no longer keeps an older build.
- **An older build is never published.** A run compares its version with the
  newest `v*` tag, and it writes the rolling asset only when its version is the
  newest one. A build older than the newest tag is skipped.
- **The two workflows publish in turn.** They take one lock, so a newer build
  cannot land first and be replaced by an older one that finished later.
- **The rolling asset comes only from `main`.** A branch build no longer replaces
  the file that is installed from the stable link.
- **No app code changed.** The build is still 1.0.19 (21).

## [1.0.18] - 2026-12-12

### Added — the quests now live inside the Battle Pass
- **One quest list, in the Battle Pass.** The tab lists his level and stars, then a
  `Quests` heading, then his quests. The separate Quests tab is gone: there is one
  quest list, and it is here.
- **The groups come from the quest's own data.** The `bucket` is read first, then
  the template id of its `ChallengeBundle:` item, and only then the words of the
  quest's template id. The groups, in screen order: Battle Pass, Weekly, Story,
  Milestone, Event, Daily, Creative, Other. A group with no quest is not drawn.
  `weeklycreative` is Creative, not Weekly. A daily bonus goal is Event, not Daily.
- **One sentence per quest.** For example "Quest. Damage opponents beyond 50
  meters. 1351 of 2000. Not claimed." The description comes from the quest text
  service, the numbers from the profile and that service, and the state from
  `quest_state`. A quest with no target says "Progress not available". A claimed
  quest says "Done. Claimed." A name that is a template name is not read as words.
- **Each row is one node for TalkBack**, and each group heading is a heading with
  its count. No row is a live region, so a long list does not talk over itself.
- **The text is read four quests at a time.** Rows appear first, saying "Reading
  quest text", then each batch fills in its words. The text is cached for the
  session. A failed text call never blocks the list: that row says "progress not
  available" and one sentence says the text did not load.
- **The requests did not change.** The Battle Pass calls and the quest text call
  keep their method, URL, headers and body.

## [1.0.17] - 2026-12-12

### Fixed — quest progress is Epic's own number, or no number
- **The progress of a quest is Epic's own count, checked against the quest.** A
  quest line adds up only the `completion_<objective>` values that name that
  quest. A value stored under another quest's name is not counted.
- **The needed number comes only from the quest text.** Epic's profile holds the
  progress and never the target: a live profile has `completion_quest_..._obj0`
  values and no count. When the text does not answer, the row says "progress not
  available" instead of a made-up "of 1".
- **A value above the target reads as the target.** A quest at 12 of 10 says
  "10 of 10".
- **The hidden `_impossible` objective is not counted.**
- **A live quest name no longer reads its image tag.** The text service can
  answer `<img id="..."/> Search Golden Chests`; the tag is removed.
- **The requests did not change.** Same methods, URLs, headers and bodies.

## [1.0.16] - 2026-12-12

### Changed — the branch that worked is reused
- **The saved branch is tried first, with no launcher call.** The branch that
  worked last time is kept for the session and stored in the app's own settings,
  so a normal start reads the mode list at once.
- **The launcher is asked only when that branch fails.** A 403, a refused
  surface, a dead connection or an empty list sends one launcher call, at most
  once. When the live branch answers, it replaces the old one, and every later
  call uses the new one.
- **When both fail, the known branch list is tried, then the four fixed modes.**
  No loop, and no new sentence for the player.
- **The log line says which branch was used:** "Branch ++Fortnite+Release-44.00
  (saved).", "(from Epic's build list)" or "(from the app's fallback list)".
- **The requests did not change.** Same method, URL, header names and order, the
  same Basic credentials and body, and the tests assert each one.

## [1.0.15] - 2026-12-12

### Changed — the branch is read from Epic, not guessed
- **The app reads the Fortnite build Epic serves now.** Two calls, and no user
  token: a launcher token with `grant_type=client_credentials`, then the Live
  build list. The branch is the last Fortnite `buildVersion` cut at the first
  `-CL-`, so `++Fortnite+Release-44.00-CL-61384392-Windows` becomes
  `++Fortnite+Release-44.00`.
- **A new Fortnite release no longer breaks the mode list.** The live branch is
  tried first. When that read fails, the branches the app knows are tried in
  order, and then the four fixed modes, exactly as before.
- **The launcher token is kept in memory** until 60 seconds before `expires_in`
  runs out. It is never stored, and there is no refresh token.
- **The log line says where the branch came from:** "Fortnite's live mode list is
  loaded. Branch ++Fortnite+Release-44.00 (from Epic's build list)." or "(from
  the app's fallback list)".
- **The requests did not change.** The two launcher calls keep the method, URL,
  header names and order, the Basic credentials and the body the live call
  proved, and the tests assert each one.

## [1.0.14] - 2026-12-12

### Fixed — the live mode list now loads on a live account
- **The branch is tried in order, and the one that works is kept.** Epic refuses
  the discovery token for `++Fortnite+Release-37.00` with 403
  `operation_forbidden`. The app tries that branch first, then
  `++Fortnite+Release-44.00`, `43.00` and `42.00`, and remembers the branch that
  answered for the rest of the session. The log line names the branch.
- **The Browse surface is read, not the Frontend one.** On a live account the
  Frontend surface answers with one panel and no rows. The Browse surface answers
  with 57 panels and 635 rows, in Epic's order, under Epic's own headings.
- **Category links and empty rows are dropped.** A row with a blank code, a
  `reference_` category link, or a `globalCCU` below zero is not a mode, so it is
  not listed.
- **The name comes from `metadata.title`.** That is where the links record keeps
  the title; the top-level `title` is null. The app's own mode names come next,
  then the code made readable. A Creative island with no title reads "Creative
  island", never a raw code.
- **A Creative island row says it cannot be started.** No island launch route is
  proven yet, so a tap on an island row says "This app cannot start Creative
  islands yet. Nothing was sent." and sends nothing. Playlist rows keep the
  proven launch link.
- **The requests did not change.** Same method, URL, header names and order, the
  same `X-Epic-Access-Token` header and the same body; the tests assert each one.

## [1.0.13] - 2026-12-12

### Added — the Mode screen opens on Fortnite's own list
- **The Mode screen lists Fortnite's Discover page, not four fixed modes.** It
  asks Discover once, when the screen opens, and lists the panels in the order
  Discover uses, under Discover's own headings. Each row says the mode's real
  name and how many people play it now, for example "Blitz Royale, 12 thousand
  players playing now".
- **A tap on a row switches to that mode.** The row's own link code goes through
  the proven launch link, so the result and error sentences are the same ones as
  before.
- **A Refresh button.** It is a full size button with its own name for TalkBack,
  and it does one read when pressed. Nothing polls in the background.
- **The search box now searches all of Discover.** The search on this screen uses
  the same live search as before, so it finds modes that are not in the list.
- **The app's own modes are still there when the live list cannot be read.** If
  the read fails or comes back empty, the four fixed modes are shown and one
  short sentence says the live list could not be loaded. A raw code and a raw
  status are never read out.

Uses `kotlin-core/discovery` unchanged: the same discovery token call, the same
`CreativeDiscoverySurface_Frontend` surface call and the same
`/links/api/fn/mnemonic/{code}` call, with the same method, URL, headers and body.

## [1.0.12] - 2026-12-12

### Fixed — the party token no longer fails after a sign-in
- **A saved party token that Epic refuses is replaced, not kept.** The party
  token is minted in two steps, and the exchange code can be spent only once. A
  saved token can be dead: it was minted by an earlier build, or its code was
  already spent. The app now throws the saved party tokens away and spends one
  fresh exchange code before it says anything. Before this, every party call
  failed for good and the app blamed the sign-in.
- **A new sign-in throws the old party tokens away.** The saved party access
  token, refresh token and expiry are cleared when a sign-in is saved, so tokens
  from another account or another build cannot come back.
- **Two party calls cannot spend the same code twice.** The Party tab, the chat,
  the friends list and the join requests all ask for the party token. One lock
  now makes one mint, and the other callers wait and reuse its result.
- **The sentence names the party part, and keeps the sign-in.** It says "Epic
  signed you in, but the party service would not take it. Try the Party tab
  again." A party failure no longer marks the Epic sign-in as dead, or tells him
  to sign in again.
- **The log keeps the step, the status and Epic's own code.** One line is written
  to the status log that CopyLog copies, for example "Party token: the token
  exchange failed (HTTP 403) [errors.com.epicgames.account.oauth.
  exchange_code_not_found]". The next fault is one line, not a guess.
- **The requests did not change.** Method, URL, header names, header order, the
  Basic credentials, `deployment_id` and the literal-space scope are the ones a
  live session proved.

## [1.0.11] - 2026-12-12

### Fixed — the audit's logic fixes are in
- **The token request and the token check send the same bytes Python sends.** The
  sign-in module writes the form body, the header lines and their order the way
  `requests` does, and reads Epic's error body the way Python's f-strings do, so a
  numeric or empty `errorCode` adds no `[code]` and a numeric `errorMessage` keeps
  its own text.
- **The sign-in reply is read as Python reads it.** Epic's redirect page is read
  from page text, page source or a JSON string, and the two fields are read on
  their own when a viewer drops the braces.
- **The cloud storage calls are held to the Python module.** Forty recordings of
  the real Python module run against the Kotlin port: same request head and order,
  same body bytes, same answer text. The recording covers the list, download,
  upload and delete calls, the type names Python reports, and the shapes that stop
  a call with its own error.
- **A blank sign-in sends no request.** With no token, or a token that is empty,
  the file calls say "Authentication required" instead of sending a blank bearer
  header, as Python does.
- **A saved sign-in is proved before a signed-in screen opens.** One call to
  Epic's own token check runs at launch. A rejected token is cleared; a call with
  no answer keeps the sign-in but does not treat it as proved.
- **The settings edge cases match the Python modules.** A bound turn key, raw
  gamepad bytes shown as Game default, a raw sub-struct that survives the prune,
  an existing but empty subgame list, and an empty key name that reads as Not
  bound are all compared with the Python output, byte for byte.
- **The cloud status lines live in one place.** Every line says the same words as
  the Python app, including the download, upload, delete, refusal and sign-in
  lines and their punctuation.

### Changed
- **The bindings and controller code is split for reading.** The tables moved to
  `BindsTables.kt` and `GamepadTables.kt`; `Binds.kt` and `Gamepad.kt` keep the
  logic. Every table is still reached as `SettingsBinds.X` and
  `SettingsGamepad.X`, so no caller changed and behaviour is the same.

## [1.0.10] - 2026-12-12

### Changed
- **The main screen code is now ten small files.** The one 60 KB file that held all
the screen messages became ten files, each under 13 KB, one for each kind of work:
app settings, state, party actions, the shared fields, the shell, chat, files, the
Party tab, sign-in and the Fortnite settings editor. A small `MainViewModel.kt`
still ties them together, so no screen code changed. Behaviour is the same.
- **Every spoken message says what happened and what to do next.** For example, a
refused sign-in says the code works once and expires in about 5 minutes, and to
start the sign-in again. Declining a party invite says the invite is gone and to
ask the player to invite you again. Uploading a file says the cloud copy is
replaced and the copy on your phone stays. A failed Fortnite settings read says
Epic sent no answer and to check the connection. A failed setting change says
Epic did not keep it and to choose the value again.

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

Older releases, and the notes that were written before 1.0.9, are in
[docs/CHANGELOG-OLDER.md](docs/CHANGELOG-OLDER.md).
