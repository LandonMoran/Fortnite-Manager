# Changelog

All notable changes to this project are documented here.

## [1.0.83] - 2026-12-21

The app cannot change Creative privacy, so the Creative privacy option is removed.

- **Creative privacy removed.** Fortnite controls a Creative island's privacy in the game. The app cannot change it from outside. Live tests showed that Fortnite launched a Creative island Public while the party held Private in the party keys, joinability, the full Private party config, and the member selection. The app removed the Public/Private selector, the privacy note, the island privacy labels and the party privacy write. Creative now lets you search fortnite.gg, look up an island code and start the island, with no privacy words on the screen. Start sends only the island launch link.
- **Fake ids in tests.** Four old tests used the live account id; they now use fake fixture ids.

## [1.0.82] - 2026-12-20

Creative islands come back to the Mode tab, with a real Public or Private choice on Party choice islands.

- **Find and start Creative islands.** Search fortnite.gg by name or look up an island by its 12-digit code. Start a selected island with Epic's launch link. The island code lookup uses Epic's public island data.
- **Choose island privacy.** On a Party choice island, choose Public or Private. The app writes your choice to the party, reads the party back, then starts the island. Creator-fixed Public or Private islands show their fixed setting.
- **Read fortnite.gg directly.** The app reads fortnite.gg without a proxy. If the plain read is refused or gets a Cloudflare challenge, it tries once more directly with browser-style TLS and browser headers.

## [1.0.81] - 2026-12-19

The Item shop opens again and shows the current offers.

- **Item shop.** The Item shop now opens again and shows the current offers. Epic changed the shop list format, and the app could not read it before. The app now reads the new format and the old one. It also shows the weekly offers that Epic moved into their own section. Buying and refunds are unchanged.

## [1.0.80] - 2026-12-19

A mode change no longer shows a false error while Fortnite is still updating the party.

- **Mode change confirmation.** After you pick a mode, the app reads the party again for up to about 25 seconds. It confirms the change as soon as the new mode appears. If the wait runs out, it says "The mode change is not confirmed yet. Refresh the party to check." It no longer says the mode change failed.

## [1.0.79] - 2026-12-19

Saved sign-in stays through a slow startup check, and Reload mode changes work again.

- **Saved sign-in stays after reopen.** At launch, the app checks your saved sign-in up to 3 times, with a short pause between tries. It keeps the checking message on screen while it tries. If Epic does not answer, the app keeps your sign-in. It asks you to sign in again only when Epic really refuses it.
- **Reload mode changes work.** Reload rows now send the mode code from Epic's live rotation, the code Epic accepts. Epic refused the old code, so the queue broke. Reload shows Solo, Duo and Squad. It has no Trio.

## [1.0.78] - 2026-12-18

Home now reads the Blitz Royale mode from the live party, and Reload shows its map when Epic sends no rotation timer.

- **Blitz Royale mode.** When the party names no playlist, the app now reads the real game link codes for Blitz Royale, Battle Royale and Reload. Home now says the mode, for example "Mode, Blitz Royale Solos. Fill on. Party of one. You are the leader." instead of "Mode, not known from the party."
- **Reload map with no timer.** Reload now works when Epic sends no rotation timer. The app accepts a single map with no time, shows the Reload rows with the map name, and says no rotation time is known instead of "Reload's map rotation is not known".

## [1.0.77] - 2026-12-18

Battle Pass claims complete and show the true Battle Stars balance right away.

- **Battle Stars balance.** The Battle Stars balance now comes from the real spendable value in the profile, so it is correct after a claim.
- **Claim request fields.** The claim request now sends all of the reference fields: the offer list, the pass template id and empty extra data. This stops some claims from failing.
- **Fresh profile after a claim.** The app now reads the profile again after every claim, whether it succeeded, was refused or got no answer, so the Stars and claimed rewards are always fresh.

## [1.0.76] - 2026-12-18

Battle Pass rewards load again when Epic's reward list has an empty entry.

- **Battle Pass rewards load.** Epic's reward list includes a hidden giftbox reward whose item details are empty (null). The app treated that one empty entry as a broken list, so it showed no rewards for the whole Battle Pass. Empty fields are now treated as absent, and the hidden giftbox still keeps its offer, cost and claimed state.
- **Empty pass fields mean absent.** Empty type, set, reward and offer fields in the pass list are also treated as absent, so one empty field never hides the whole pass.

## [1.0.75] - 2026-12-18

Quest text loads on the phone, randomized locker slots speak their pick, and a broad audit pass fixes 13 more faults.

- **Quest text loads on the phone.** Epic's quest list has empty (null) name and description fields on thousands of entries, and the reader treated any empty field as a broken reply, so the whole list failed and every row fell back to its template id. Empty JSON fields now mean absent text. Single-quest fallback reads use gzip, the disk cache is saved after each batch, and a connection failure stops the fallback instead of repeating it 357 times.
- **Randomized locker slots.** A shuffle slot now shows and speaks "Randomized" instead of "No item" or "nothing equipped", and names the pick when it is known (for example "Randomized, Fractured Melody"). Cached slots no longer say "Nothing equipped" when the locker is opened offline.
- **13 audit fixes.** Removed the dead static "Usual mode" launcher shortcut. "Switch to my usual mode" waits for the fresh Reload map list before sending a code. Keybinds rows speak plain key names like Space instead of SpaceBar. Resetting a number to the game default says "Game default" instead of "not read". Two settings called "First Person Mode" no longer mark each other changed. Phone Back on the Shop list returns Home. Singular wording for chat message, archived item, 1 minute and Battle Stars. Clearer safe-mode start sentence. Add a home screen shortcut now says when the launcher cannot pin it and describes what it does. The settings file list shows the real sign-in failure instead of "try again".
- **Cosmetic name map covers every locker type.** Music packs, auras, sprites, jam tracks, pets, loading screens and banners are now named, 12,762 to 17,524 names.

## [1.0.74] - 2026-12-18

620 bug fixes and one TalkBack screen reader cleanup pass.

- **Bug fixes.** 620 fixes across the app and the Python tools: crashes, wrong speech, wrong state after actions, stale data after sign-out or account switch, malformed data, and settings save reliability.
- **TalkBack cleanup.** Clearer labels, headings that take focus when a screen opens, consistent wording, and loading and state changes spoken out loud.

## [1.0.73] - 2026-12-15

- **Emote slot names fixed.** Sprays, emojis, emoticons and toys sit in emote slots under the profile's AthenaDance id, but were missing from the name map. Emote 2 now says "No Sweat, Snowfish" instead of "The name of this item is not known."

## [1.0.72] - 2026-12-15

Crash and hang sweep: startup and saved data are safer after an update, and the next crash leaves a trace.

- **No main-thread disk work.** Saved settings load in memory before the first screen and save on a background queue. Unchanged writes are skipped. Locker cache and tap work also moved off the main thread.
- **Damaged settings recover.** A damaged saved file is restored from the last good copy, or reset to defaults, with one plain log line instead of crashing every launch until data is cleared.
- **Update path hardened.** Old settings migrate with missing values kept, wrong-type token or key values read as absent, and a damaged backup line no longer throws away good data.
- **Crash trace.** An uncaught error is saved locally with secrets removed and shown in the Log screen on the next launch. Nothing is uploaded.
- **Safer start and lists.** The start guard does not loop, and duplicate list keys, row bounds and force unwraps were fixed across affected screens.

## [1.0.71] - 2026-12-15

Party mode reads from the real live party, and Reload goes straight to the play types.

- **Party read.** The app now reads the live party from the game-facing party service with the Epic sign-in token, the same call that answers his real Xbox party. The newer EOS party read answered a stale record with no mode or fill, so mode showed as not known and mode changes could not be confirmed. Proved live on 2026-12-15 against his account.
- **Reload map.** Choosing Reload no longer asks "Choose this map." Epic picks the map and rotates it, so the live map and its time are shown in the heading instead, and Build and Zero Build come next.

## [1.0.70] - 2026-12-15

The mode list opens straight from Home's "Change the mode" button.

- **Change the mode opens the list.** The button now switches to the Settings tab on the mode list, instead of setting a hidden screen that only showed after opening Settings by hand. The mode change itself already worked live on 1.0.69: Build and Zero Build, team sizes, and the request went through.

## [1.0.69] - 2026-12-15

The device key is made with the Android game client, so the phone can stay signed in without a new code.

- **Device key create.** The sign-in token belongs to the PC game client, which Epic does not let create a device key. The app now trades it once for an Android client token first, then creates the key. Proved live on 2026-12-15: Android token create answered 200, PC token create answered 403.

## [1.0.68] - 2026-12-15

The locker reads every emote and jam track, the party mode is known at start, and a key the phone cannot keep says so.

- **All emote and jam slots.** The locker reads all eight emote slots and all
  eight jam track slots, and each row names the item it holds. A group with more
  than one row says how many of its slots are set.
- **Party mode at start.** The mode names from the last live read are kept on
  the phone. The party mode is named straight after a restart, so the app can
  move the party and change its mode without the Mode tab opened first.
- **An honest device key line.** A key Epic made but the phone could not keep
  is no longer called saved. The copy log also keeps the answer code from the
  key create call.

## [1.0.67] - 2026-12-15

Party privacy is yours to set, the code is tidier, and the tests catch more.

- **Party privacy.** Joinability is Open, Invite only or Closed, and who may
  invite is anyone, any member or the leader. Each choice is read back from
  Epic and the app says what Epic kept.
- **A failed read keeps its reason.** A caught failure is written to the copy
  log, so a bug can be read instead of guessed.
- **Picture tests.** A layout fault now shows in CI as a changed picture, with
  no phone needed.
- **Code split up.** The party-fact helpers live in their own file. Behaviour
  did not change.

## [1.0.66] - 2026-12-15

Jam tracks and lobby music are two slots and both can be worn at once, and
the app no longer says an item is equipped until Epic's copy shows it.

- **Jam Tracks works like the emote wheel.** Up to eight jam tracks in the
  eight jam slots, each one a row he can wear.
- **Lobby Music is its own slot.** It takes a music pack or a jam track, so a
  jam track he owns can also play as his lobby music.
- **A list the app can only read is never written.** The jam list was read
  only, and a write to it is refused before anything is sent.
- **An equip is read back.** After a write the app reads the group again and
  only says equipped when Epic's copy kept the item.
- **Every friend row has a name.** The name comes from the account service,
  so a friend is a name, not an empty row.
- **The big reads ask for gzip.** The locker and discovery reads are
  compressed, so they arrive faster on his connection.
- **Modes come from Epic's links, and only the links.** The Discover and
  Creative paths are gone, and Ranked is one switch inside a mode.

## [1.0.65] - 2026-12-15

The settings save now reads Epic's hash before and after the upload, and it only says saved when the hash matches the file it sent.

- **A save checks Epic's copy before it writes.** The app reads the file's hash from the cloud listing first and refuses when Epic's copy changed since the editor loaded it, so a change made in the game is never overwritten.
- **A save is proved after the upload.** The app builds the edited bytes, sends one PUT, then reads the listing again and compares Epic's hash with the SHA-1 of the bytes it sent. When the hash does not match, it says Epic's copy does not match and shows the hash Epic holds. It never says saved.
- **A proved save names the file.** Only after the stored hash matches does it say "ClientSettingsXSX.Sav saved to your Epic account." with the file he picked.
- **A failed save says what Epic answered.** A refused or failed call says the HTTP status and Epic's errorCode, and it never tells him to check his connection when Epic answered.
- **The log shows the failing step.** It names the call, the file, the status, the first 200 characters of the body and where the code failed, with no token, account id or device key.
- **One shared HTTP client.** The party, discovery, quest-text and endpoint calls now go through one OkHttp client with one timeout policy, one retry on a dropped call or 5xx (never a loop), one 401 token repair and one redacted log. MockWebServer tests cover header order, body bytes, gzip, retry, timeout and redaction. Calls proved byte-identical to the Python reference that OkHttp would change stay on their old path: the raw cloud client, the raw sign-in client and the launch-link client.
- **Failures are plain sentences.** A failed call says what happened and why, never "Network error", and a log line never holds a token, device key or account id.
- **Gson and kotlinx-datetime.** New JSON parsing uses Gson, while the wire-exact party/chat writers stay byte-for-byte. Dates, times and timestamps use kotlinx-datetime through one helper instead of `SimpleDateFormat` and `System.currentTimeMillis`.
- **Settings live in DataStore.** The six saved-setting files move to Preferences DataStore and are migrated once on first use. The token store and the device key stay in private storage and are encrypted with an Android keystore key.
- **WorkManager, baseline profiles and a version catalog.** A daily WorkManager job prunes old settings backups (the 15-second party link stays a foreground service). `profileinstaller` and a baseline profile ship with the app, the Gradle build uses a version catalog and build cache, and Compose's deprecated `Divider` and the old notification builder are replaced.
- **Research and clear wins.** LeakCanary (debug only) and Truth (test only) were added; no release APK bytes. See `docs/LIBRARY_RESEARCH.md` for the short list and rejections.
- **Sign-in stays off the UI thread.** The token exchange, the Keystore reads and the store writes all run on worker threads, so the sign-in screen stays responsive. The device key is created or kept right after a successful sign-in and on the first run with a saved session; one retry and one plain sentence cover a failure.
- **Party reads keep Epic's answer.** A failed party read speaks the HTTP status and Epic's errorCode. A refused presence token is repaired once, the 7,200 s token-life fallback runs, and a refused token is said plainly.
- **Passes show no fake pass.** A refused profile read says the read failed and clears every pass field. Replies over 16 MiB fail with one plain sentence, and cloud sync now uses the phone's proxy without changing request bytes.
- **Android 15.** The dataSync foreground service has an `onTimeout` handler with one spoken line, the app targets SDK 35, edge-to-edge keeps content inside the system bars, and the safe-mode relaunch stays on the inexact alarm.
- **Party writes stay on the proved call.** Fill and privacy keep the old party PATCH, and the party token fallback and 60 s keep-alive are unchanged, because the internal v2 write shape was not proved live.

## [1.0.64] - 2026-12-15

The game settings screen says the setting, not the tour. A row used to speak
its name, its value, its description, its tab and "Choose this setting to
change it." Now it speaks its name and its value, and says "changed" when the
draft changed it.

- **A row is its name and its value.** "Controller, 5", "Music Volume, 18",
  "Language, English", and "Sensitivity, 5, changed" once he has changed it. No
  screen name, no tab name, no role words and no sentence about what a tap does.
- **The description is said in the dialog, not on the row.** The row opens the
  dialog that shows it, which is where he changes the value.
- **A search result no longer names its tab.** It opens the same dialog, so
  "In the Tools tab." told him nothing.
- **A tab says its own name.** It said "Game settings tab. Controller." and now
  says "Controller".
- **The back arrow and the search box stop repeating the screen.** "Back to
  settings" is now "Back", on the screen and on the settings file picker, and
  the search box says "Search".

## [1.0.63] - 2026-12-14

The party has its own token again. 1.0.62 gave the party the locker's token, and
the party refused it, so the party, the friends and the chat stopped working while
your Epic sign-in was still good.

- **The party signs in the way it accepts again.** The party token is made at
  `/epic/oauth/v2/token` with the one-time code, the deployment id, the four
  scopes and the PC game client's Basic auth. The party read answers 200 with it.
- **The locker, the shop, the sprites and the mode list keep their own token.**
  They still use `/auth/v1/oauth/token`, which is the one the locker accepts. The
  locker is not touched.
- **One place now says which service takes which token.** A party token can no
  longer be built at the locker's route by accident.
- **The sign-in says the real cause.** When your Epic sign-in is good and only the
  party link is refused, you hear that the sign-in is fine and the party is the
  part that failed.

## [1.0.62] - 2026-12-14

The mode list can be read again, and the party token uses the one route Epic accepts.

- **The mode list loads again.** The app asked Epic for the game version it was built
on, and Epic now refuses that version, so nothing was read. Now it uses the version
that worked last time, and when there is none it asks the launcher and keeps what
comes back. No version is built into the app any more, and it sends that same
branch as the stream.
- **The party signs in the way Epic accepts.** The party token is made at the route
that works, signed with the launcher client, and it is used for 59 minutes instead
of two hours.
- **A refused token is repaired once, then said plainly.** When Epic says no, the app
renews the sign-in silently and tries once more. If Epic still says no, you hear one
sentence you can act on, never an empty list.
- **The locker reads the items Epic sends.** The item page is read from the field name
Epic uses, so the list is no longer empty.
- **The locker token lives as long as Epic says.** It is used for Epic's own 3,599
seconds, not two hours, so the hour of refusals after the first hour is gone.
- **A refused locker call is repaired once.** The saved locker token is cleared, a
fresh sign-in is made, and the same call goes again. If it is refused again you hear
one sentence and nothing loops.
- **Quest XP comes back after a bad start.** One failed read no longer silences every
row for the rest of the session.
- **A refused cloud read says so.** It no longer tells you to check your connection
when Epic refused the sign-in.

## [1.0.60] - 2026-12-14

The Mode tab now starts the way Discover does: Battle Royale is the top row, one
entry, and a tap walks down to Build or Zero Build and then to a team size.

- **Battle Royale is the first row of the Mode tab, as one entry.** Epic did some
stuff where they merged it into one little entry, so the tab shows one row named
Battle Royale and does not start on a Creative panel.
- **A tap on Battle Royale gives Build, then Zero Build.** A tap on one of those
gives the team sizes that mode has, in Fortnite's order: Solo, Duos, Trios and
Squads for Build, and Solo, Duos and Squads for Zero Build.
- **A tap on a team size starts that exact pair.** Each pair sends its own playlist
code, and the party record is read back for that same code before the change is
said to have taken.
- **Every step has one Back row, and the phone's back gesture goes up one step.**
- **The Creative list is still under the entry,** in Epic's order, with the same
rows and the same one-tap start.

## [1.0.59] - 2026-12-14

Eighteen fixes from the fault hunt: three app crashes, nine dead ends that said
nothing, four spoken lines that were not true, and two waits that were too long.

- **The Sprites tab cannot close the app any more.** Two Sprites with one name made
two cards with one key, and Compose stops there. The key now carries the card's
place as well as its name.
- **A repeated daily offer cannot close the shop any more.** The daily part now
folds a repeated offer id once, as the featured part already did.
- **The settings search cannot close the app any more.** Two tabs can hold one
setting id, and the search drew both under one key. The key now carries the tab and
the row's place.
- **Epic's sign-in page that does not load now says so.** It used to write the
failure into a log that is never drawn, and the bar could run for ever. Now it
says the page did not load, stops the bar and offers Sign in again.
- **A locker item read never stops in silence.** When the locker sign-in was not
ready the read cleared its busy mark and said nothing. It now says the items were
not read and what to do.
- **Ask to join now says its answer.** The result was drawn but not spoken. It is
spoken now, as the friend requests answer already was.
- **A compressed reply is unzipped on the launch and sign-in path.** The request
asks for `gzip, deflate`, and the reply was read raw, so the token was never found
and a sign-in Epic had answered was called unconfirmed.
- **A failed list of what you own is said.** Both failures were silent comments.
The shop now says it cannot mark what you own and to refresh.
- **Epic's page is read even when its entity table is missing.** The five common
entities are built in, so `&quot;` no longer hides the code inside an APK.
- **A team-size or privacy question is heard once.** The sentence was on the title
and drawn again under it.
- **The party heading no longer says `none` before a read.** It says the party is
not read yet, and counts only after a read.
- **A shop body the app cannot read is said as a failed read.** A 200 that was not
the catalogue used to be drawn as a shop with no offers today.
- **`I do not know if the buy went through` is said only when the call left.**
No sign-in and no price now say nothing was sent, because nothing was.
- **The sign-in failure is said once.** Its card already spoke it, and the drawn
copy under it spoke it again.
- **A friends answer with no friends key is not an empty list.** The list route is
tried, and if that fails the tab says the read failed.
- **The Log screen shows and copies every line.** It used to take one snapshot when
it opened, so everything written after that was missing.
- **A busy locker service cannot hold the item read for minutes.** One page may now
wait a minute in total, then it stops and says why.
- **The launch and token calls give up when the check that waits for them does.**
The timeouts are Python's five and ten seconds, inside the fifteen second check.

## [1.0.58] - 2026-12-14

Two fixes: the Locker loads fast and names every item, and the mode list comes
from Epic with no built-in modes any more.

- **The Locker no longer waits 20 seconds and then says it could not reach it.**
  The read of what you own and the read of your profile now have the long time
  limit, so a slow page is not cut. The slots and the saved presets come first, and
  the item names come after them, with a spoken line when they arrive.
- **The Locker opens from the copy it kept last time.** It is kept for your account,
  so the screen opens with no wait, then reads again and says nothing when the
  count has not changed.
- **Every item has its real name, and a tap opens it.** A short list says so in one
  sentence and offers Try again, and never shows a full list after saying it failed.
- **The mode list comes from Epic, and there are no built-in modes any more.** The
  app tries the version that worked last time, and only when that fails reads the
  newest version from the Epic Games Store launcher. Every row is a row Epic sent,
  with Epic's own name and team sizes. When Epic does not answer, the screen shows
  no mode at all and offers Try again.

## [1.0.57] - 2026-12-14

Two fixes: the friends list says who each friend is, and every tap in the shop does
something and says what it did.

- **Every friend is said, with the state and what a tap does.** Each friend said only
  a name, and the two controls under it said no name, so a row was heard as unnamed
  buttons. A friend whose list carried no name is said as "Friend with no name",
  never as a number. A tap on the friend speaks the name, the state in plain words
  and the two calls the friend has.
- **The shop's parts can all be reached.** Daily, Featured and Purchases were three
  buttons in one line, so the last one sat past the edge of the screen. Each part is
  now a full-width control on its own line.
- **The shop entry says what the picture shows and what one Buy takes.** The entry
  names the items the offer holds, or says the shop did not say, and it says that a
  bundle is taken whole because the shop sends no style choice.
- **A shop tap that finds nothing says so.** A row whose offer is gone, a Buy with no
  entry open and a refund whose purchase left the history each say one sentence now.
  Before, they did nothing and said nothing.
- **A failed shop read is said as failed.** The heading used to fall back to "not read
  yet", which is not what happened. It now says the shop could not be read.

## [1.0.55] - 2026-12-14

Two fixes: the sign-in no longer hangs, and the log list is off the sign-in screen.

- **The sign-in stops waiting after 15 seconds.** The check of the saved sign-in was
  one call with no limit, so a stalled connection left "Signing in to Epic" on the
  button for ever. It now gives up, keeps the sign-in, says "Epic did not answer
  yet. Tap Sign in to try again.", and the Sign in button is never disabled by it.
- **The log list is off the sign-in screen.** The sign-in screen now says one
  thing: what it is, one state line and the button. The full log stays in Settings,
  with its Copy control.

## [1.0.54] - 2026-12-14

Sixteen truth fixes, one line each. Every number, name, size and state now comes
from a read, or says it is the app's own reference, or says it is not known. The
sign-in screen, the Epic code read, the settings editor save path and everything
1.0.52 and 1.0.53 changed are untouched.

- **The Home level now says how old it is.** It says "Level 23. Updated 4 minutes
  ago.", in the same words the Quests tab uses, so a number from an hour ago is
  never said as now.
- **A party with no member record says the size is not known.** A party that had
  an id and no players used to be said as "1 player." It now says the size is not
  known.
- **The mode picker says whose team list it is.** It says "This app's own list of
  team sizes", because that list is typed into the app, not read from Epic.
- **A quest with no count says the count is not known.** A text record with no
  count used to become a target of 1, so one completion said "1 of 1.
  Completed." Now it says the count is not known and never calls the quest done.
- **The saved copy of a quest text keeps a missing count missing.** It used to
  become 0 and the target was dropped. It now stays not known, the same way.
- **"Resets soon" says it is the app's own rule.** The heading says the quest is
  due within two days by this app's rule, and the time left still comes only from
  the expiry time Epic sent.
- **"A level costs 80,000 XP" says it is the app's figure.** The line now ends
  "That is this app's own reference figure, not Epic's."
- **The Sprite level says the app worked it out.** Each Sprite line now says
  "worked out by this app from the Sprite XP it read", because the XP steps are
  the app's own table.
- **The Sprite season comes from the reply.** The count line says the season the
  Sprite service named, and says "this season" when it named none.
- **The Sprite Dust note says it is the app's own reference.** It opens "This
  app's own reference note, not Epic's".
- **The Gizmo note says the same.** It is the app's own reference note too.
- **A setting you never saved is said as the app's default.** The Settings page
  says "At its default, on" until you save a value, on the tabs and on the party
  link switch on the Party tab.
- **A Discover row with no team size says so.** It says the row does not name a
  team size and that the app starts it with your saved size.
- **The Copy log button is read once.** It said its long name and its short label.
  Now it says its name once.
- **A settings choice is one stop, not two.** The row and its circle both took
  focus and both made the same change. The row is the only stop now.
- **A refused Save, Discard, Open or Invite only says why.** Save says there is
  nothing to save yet or to wait for the file, and the two who-can-join choices
  say the party is not read yet.

## [1.0.53] - 2026-12-14

Four faults fixed, one line each. The sign-in screen, the Epic code read, the
settings editor and everything 1.0.52 changed are untouched.

- **A failed friends read is said as a failure, not as an empty list.** The
  Ask-to-join window emptied its list when the read failed, so the sentence he
  heard was "Your friends list is empty. Epic sent no friends." It now says the
  read failed, and the friends he saw last stay on the window.
- **"Not in a match" is said only after a read said so.** The match-state line
  said it before any presence read, so the first thing he heard was a match state
  the app had not read. It now says "Not read yet." until a read answers, and a
  failed read says it does not know.
- **The Sprite level ceiling comes from the Sprite service, not from the app.**
  The tab said "level 1 of 5" and "Every Sprite has 5 levels ... 2,100 Sprite
  XP" from numbers typed into the app. The ceiling is now the top level the
  catalogue's own perk data names, and when the reply names none the tab says the
  ceiling is not known. No XP number is said, because no reply carries one.
- **Developer dumps are out of the lines he hears.** The status list is drawn on
  the Log screen and the sign-in screen and is spoken. It held the progress dump
  (`Progress: book_level 21, book_xp 78,025, season 44.`), the island start line
  with its code and detail, and a quest line with a raw template id. All three
  now go to the copy log only.

## [1.0.52] - 2026-12-14

Ten faults fixed, one line each. The sign-in screen, the Epic code read, the
settings editor and the twelve 1.0.49 fixes are untouched.

- **A launch that never answers no longer lets a second launch start.** The gate
  stayed shut for 20 seconds and then opened by the clock alone, so a second tap
  could send while the first send was still out. The gate now holds until the
  send answers, and only the answer starts the quiet time.
- **The "Friendly lines" setting now changes the no-party line.** Both wordings
  said the same sentence, so the setting did nothing there. The friendly wording
  says it in its own words.
- **"Message sent." is said only when a message left.** A party chat with no
  conversation, no one in the party or no text used to say it too. Each one now
  says what stopped it.
- **An unread count that was not read is said as not known.** A missing count
  became 0, which he heard as a fact. The count stays unknown and the screen
  says so.
- **The Sprite season comes from the reply, not from a typed-in code.** The
  filter was the fixed text `Ch8S1`. It is now the season the Sprite service
  marks as the one played now, and a reply that marks none names no season.
- **The Players left section stops reading when it is not shown.** It used a
  collector that runs for as long as the screen exists. It now stops with the
  tab.
- **The Sprites tab does the same.** Same fault, same fix.
- **The shell does the same.** The shell is always on screen, so it used to keep
  reading on every tab. It now stops when the app is behind another app.
- **A big read is asked for compressed and gets a longer read timeout.** The
  shop catalog, the sprite catalogue and the sprite list are read whole. On a
  slow link the 20-second read was cut and the app said the read failed. A small
  call keeps 20 seconds; a big one gets 2 minutes.
- **A reward with no cost in the reply no longer shows 0.** A missing cost was
  stored as 0 and the row printed it as a fact. The cost stays missing and every
  row checks that it is known before it prints one.

## [1.0.51] - 2026-12-14

Two fixes for the sign-in screen, and nothing else changed.

### The sign-in page shows again
- **The blank sign-in page is gone.** 1.0.50 let the browser open new windows and handed the
  page to the new window. The browser then showed an empty window instead of Epic's page.
  New windows are off again, so the browser keeps the page it was given.
- **Signing in starts on Epic's sign-in page again.** 1.0.50 started on
  `accounts.epicgames.com/fnauth`, but that address answers a signed-out browser with a
  redirect to `www.epicgames.com/id/login` and a different Epic client, and it does not render.
  The page with the form is the start page, and the page reader is unchanged.

### The sign-in screen no longer prints its log
- **The log lines are off the screen.** The steps log still runs, and the Copy button in the top
  bar still copies it, but no line is drawn on the screen. The screen now holds Epic's page, one
  spoken status line, and the Leave sign-in button.

## [1.0.50] - 2026-12-14

One fix, because it blocks the sign-in: the app now reads Epic's sign-in code, and the
sign-in screen can no longer hold you.

### The sign-in code is read
- **The app now reads the code where Epic sends it.** Every page address the sign-in
browser passes is read, not only the address of a finished page, so the code in
Fortnite's own redirect is taken even when Epic sends the browser through it on the way
somewhere else. Epic's answer is read as page text and as page source.
- **The code page gets eight seconds to answer**, and is read after four seconds even if
the page never reports that it loaded.
- **Signing in starts on Fortnite's own sign-in page.** Epic only fills in the code for a
browser that is signed in there; a browser signed in on the web login page alone gets an
empty answer. This is the reason the code page came back without a code.
- **The sign-in pages can no longer use up the code page's read.** Asking for the code is
now a once-per-page rule, so a page that looked signed in early does not stop the code
page from being read.

### The sign-in screen can no longer hold you
- **Back always leaves the sign-in screen.**
- **A Leave button is always on the screen**, and TalkBack says what it does.
- **Copy the sign-in steps from the screen itself.** A short log of the pages the browser
saw and what the reader said about each one is on the sign-in screen, with its own Copy
button, so a failure can be reported without leaving it. The code itself is never written
to any log.
- **Epic's own reply is never the last thing on the screen.** When Epic says the browser
is not signed in, the app says so and puts the sign-in page back.

## [1.0.49] - 2026-12-13

One release for the whole repair run. Every open branch is in this version, and
nothing from an earlier build was dropped.

### Install this one by hand
- **Remove the old app first, then install this APK.** This release is signed with
a new private key that only the build machines hold, so Android sees a different
signer and will not install over the old copy. Uninstall the old app, then
install this one.
- **Your saved sign-in stays.** Uninstalling removes the app's own saved sign-in,
so sign in once with your Epic account after the install. Nothing else on the
phone is touched.

### The party link stays open in the background
- **The link keeps running while you use other apps.** A small background service
holds the party, the friends and the chat, and one notice in the shade says what
it is doing. It stops when you turn the switch off, when you sign out, or when
there is no saved sign-in.
- **The notice always tells the truth.** It is updated after every read and every
failure, so it can no longer say "connected" after the link has failed.
- **The switch is in Settings**, under the switch vibration: "Keep the party link
on when the app is away".

### The settings editor saves exactly like FA11y
- **You pick the settings file.** The editor lists the settings files in your Epic
cloud storage, you pick one, and only that file is read and written. The file you
used last is first.
- **The save runs the five guards, in FA11y's order.** Fortnite must be closed,
the hash of the file you loaded must still match Epic's copy, a backup is written
first, only one upload goes out, and the stored copy is read back and compared.
Each refusal is one plain sentence.
- **A backup is kept.** The last ten are in the app's own storage, and "Where is
my backup?" says the newest one.

### Quest text loads on mobile data
- **The quest list is asked for in compressed form.** It is 9.4 MB plain and about
0.5 MB compressed, so it now arrives on a phone connection instead of timing out.
The Sprite list is compressed too: 1.4 MB plain, about 58 KB compressed.
- **A failed list clears after two minutes**, as well as on Refresh, and the
single-quest fallback reads the real answer.

### The Sprites tab shows every Sprite you own
- **Every owned Sprite is on the screen**, in Chapter and Season groups, with no
season filter to hide them. A Sprite the catalogue does not name is put in its
own group and is never called a Sprite Epic dropped.

### The sentences say only what is true
- **The party, the shop, the locker, the quests and the screens** now say only
what Epic's own answer supports. An unknown mode says "mode, not known", a
failed read is never said as "not in a match", one account is one player, and a
blank or unknown value is never shown as a number or a name.

### 28 more audited faults are fixed
- **Twenty-eight more faults from the audit are fixed**, with the faults found
on the way: a write is never built from a locker answer that could not be read, an item
is unarchived by the id the game gave it, and the settings save writes the hidden
settings to the log instead of the rows.

### The build
- **Releases are signed with a private key that is held only in GitHub Actions
secrets.** No key is in the repository, the workflow stops when a secret is
missing, and it fails when the APK is signed with the old key or a debug key.
- **The APKs are built from the tagged commit**, and the tests run before any
release is made.

## [1.0.48] - 2026-12-13

### Fixed - the sign-in is kept unless Epic refuses it
- **The launch check tries the saved key before it clears anything.** A rejected
  `verify` call used to sign him out and delete a working key at once. Now the
  saved key gets one renewal first, and the sign-in is cleared only when that
  renewal fails too. Each step writes one line to the log.
- **One network error no longer stops renewals.** A timeout, a `500` or a wrong
  clock sets the unproved sentence, not the dead one, so the next call asks Epic
  again. Only a refusal from Epic stops the renewal.
- **A refresh token whose stored date has passed is sent anyway.** The date is
  the phone's guess, not Epic's answer, so a wrong clock or a long gap cannot end
  the sign-in or delete a key that still works.
- **A refused device key is cleared at once.** A `401` or `403` from the key now
  deletes it, so the app no longer says it will not ask again while a dead key
  stays on the phone. The next good renewal makes a fresh key.
- **A store that cannot write cannot close the app.** The renewed token and the
  device key are written inside a guard. A failed write keeps the token for this
  launch and says so, and the next start renews again.
- **Two screens cannot renew at the same moment.** One lock already covered the
  Epic token and the party token; a test now starts two renewals together and
  proves Epic is called once.

### Fixed - the locker preset rows
- **Each preset row draws its type.** The type label was spoken and never drawn.
  The row now shows it under the preset's name, and TalkBack still hears the type
  once, from the list's own line.
- **A refused preset leaves the spoken list too.** The rows and the groups are
  now rebuilt together, so a preset that was taken off the list is not said again.

### Kept as they were
- **Backups stay off.** `allowBackup` is `false`, and both rule files also leave
  out the token store and the device key. Off is the safer choice: a backup that
  moves to a second phone would use one sign-in in two places, and Epic would
  refuse one of them.
- **The Gradle wrapper is in the repo.** `gradlew`, `gradlew.bat` and
  `gradle/wrapper/gradle-wrapper.jar` are tracked, and `./gradlew test` runs from
  a clean clone.

## [1.0.47] - 2026-12-13

### Fixed - presets from the game
- **His presets now come from the game's own list.** The existing locker reader asks
  for `GET /api/locker/v4/62a9473a2dca46b29ccf17577fcf42d7/account/<id>/items`
  through the token chain the app already holds (exchange code, then the Connect
  token). Every token stays in memory and is refreshed before it expires.
- **Each preset says the game's own name.** `displayName` wins when the game sent
  one (`PRESET 96`, `PRESET 2`). A preset with no name says `Preset` and its number
  from `presetIndex`, and the list place is never read out as the game's number.
- **The list is grouped by type**, each group named after its schema, for example
  `Character` and `Platform`.
- **A failed read says so:** `The preset list could not be read.`

### Live read of his account (1.0.47)
- `GET /api/locker/v4/62a9473a2dca46b29ccf17577fcf42d7/account/<id>/items`
  answered **200** with **59,398 bytes**.
- **41 presets**: Character 14, Platform 12, Emotes 10, Wraps 5.
- 39 carry the game's own name. Two have none: Character at index 14 and Platform
  at index 12, and those two use the number-from-index fallback.
- `presetIndex` restarts at 1 for each type, so a type's number is only read with
  its own type.

## [1.0.46] - 2026-12-13

### Changed - names fresh, one copy button
- **Every release regenerates the cosmetic name map** from the public catalogue
  before the tests run, so the release carries a current snapshot. A weekly job
  also opens a pull request when the map changes. Nothing is downloaded when the
  app runs: it reads the committed file inside the APK.
- **The log has one copy button.** The login screen and the Log screen now use the
  same button and the same two sentences, so there is one place that copies the
  whole log.

### Preset number - not confirmed live
- A preset uses the game's own number when the reply carries one, and its place
  in the list only when it does not. **The number is still not confirmed against
  his account.** The live read could not finish: a short-lived token was minted
  for his account and exchanged for an Epic Online Services token, but the locker
  gateway answered 401 with `Jwks doesn't have key to match kid or alg from Jwt`
  on every path tried, so no preset list was read and no index was recorded.
  This stays open for the next version.

## [1.0.45] - 2026-12-13

### Fixed - leftovers and log
- **A friend's count can no longer become his.** The one place member records are
  read now wants a record that names his account id exactly. An unnamed record is
  used only when it is the only one. A test reads a friend's record first and
  proves his own number is the one said.
- **Item names are real names.** Names come from a map of 12,761 items generated
  from the public catalogue, and from the name the profile already sends. No name
  is a file name, and an unknown name says it is not known.
- **The reason a party read failed is drawn.** The Party tab shows the same
  sentence it speaks, and a 429, a 500 and no answer each keep their own words.
- **A partly readable settings file keeps its settings.** Every setting before the
  bad part is kept with its key and offset, the stopping setting is named, and a
  save is refused so nothing drops.
- **A preset is named by the game's own number** when the reply gives one, and by
  its place in the list only when the game gives none.

### Changed - build and log
- `Android Release` now runs the tests first and fails without them.
- The rolling latest-build link is written by one job, so two runs cannot race.
- Pull-request runs can no longer write to the repository.
- A CI job and a unit test both fail if the version in the build file and the
  CHANGELOG drift apart.
- The endpoint Kotlin tests now run in CI.
- `StartupTest` now asserts: the activity is resumed, not finishing, and the first
  screen draws a control he can press.
- Dependencies moved forward where the build stays green.
- A LICENSE is added, following the FA11y licence this app is a port of.
- Epic's public game-client id and secret are kept where the code needs them, and
  each place now says they are public, not his key.
- The Log screen is one row under Settings, keeps every line, copies the whole log
  with one button, and has no Python-era text.

## [1.0.44] - 2026-12-13

### Fixed - speech and truth
- **The settings editor speaks.** Opening, a change, a discard, a save and every
  failure each say one full sentence. No line says a code or an id.
- **A failed read is said as failed.** The friends list, the presence record and
  the party never say `empty`, `not in a match` or keep the old party when the
  read did not answer. Epic's own reason is said where one came.
- **A number that was never read is not a zero.** The player count, the refund
  count and the purchase history say they are not known, not zero.
- **Old progress numbers carry their age.** The progress screen says when they
  were last read.
- **Cosmetics have their real names.** `character lethalpoison` is now
  `Lethal Poison`, and a name is never a file name.
- **One leader rule.** A party with no named leader says the leader is not known.
  Two records for one account count once, so the size is never too big.
- **Quests tell the truth.** `Resets soon` uses the real expiry time, a quest
  with any progress counts as started, a multi-stage quest names its stage, and a
  quest is not grouped by a word in its name.
- **The locker keeps what he chose.** A second tap keeps his styles, shuffle is
  kept, an archived item reads as archived, and a refused preset leaves the list.
- **Smaller fixes.** A chat with two identical messages no longer crashes, a
  status line is not lost when two writers run, the last countdown is not said
  again after a rotate, and the Epic token is encoded in the request body.

## [1.0.43] - 2026-12-13

### Fixed - the settings editor
- **One file, and only that file.** The editor looks for `ClientSettings.sav` in
  his Epic game storage, says so before it looks, and says where the file belongs
  when it is missing. The old fallback to any settings file, and to the console
  name, is gone. It never guesses a second path.
- **Every change is said in full.** A change speaks the setting's name, the value
  it had and the value it now has.
- **The warnings come before every save.** `Close Fortnite before you save, or
  Fortnite writes its own copy over your change.` is said each time, not once.
- **A save is all or nothing.** The Python's own request bytes are used, and a
  file with a part the app cannot read, or a version it does not know, is refused
  before anything is written.
- **A save is not called saved until it is proved.** After the upload the file is
  read back and compared, and only a match says `Saved.` A failed save says
  nothing in his Epic account changed and keeps his changes.

## [1.0.42] - 2026-12-13

### Changed - layout and modes
- **Seven tabs, in his order:** Home, Quests, Battle Pass, Locker, Party,
  Settings, Sprites. There is no Presence tab and no Shop tab in the bar.
  Presence stays on Home. The Shop screen still exists and Home carries one
  labelled row that opens it.
- **Sprites only where Sprites exist.** The tab is absent in any mode other than
  Battle Royale or Reload, and the mode is read from the live party.
- **Each tab says its own name when it opens**, then its state. A tab he cannot
  use says why in one full sentence.
- **Home is new.** Five full sentences in this order: level, XP, the mode line,
  the connection line, the party at a glance. Level is a plain number with no
  cap. The mode line comes from the live party: `Mode, not in a party.` or
  `Mode, Zero Build Solos, fill.`
- **The mode change button sits on Home.** It says the mode, the team size and
  Fill or No Fill before it sends, then reads the party again and speaks the true
  value. A failed read says it is not confirmed.
- **One Fill switch.** On means a public island and other players can join; off
  means a private island and the squad is your party only. Both meanings are in
  the switch's own description. It is hidden in Solo.
- **Fill goes into the change itself.** A change without Fill is refused before
  anything is sent.
- **Team sizes are full words:** Solo, Duo, Trio, Squads.
- **Party screen:** the friends list and the invitations come first, then the
  search field under them. A failed friends read says the list did not load, not
  that it is empty. The island privacy section and the old fill pair are gone.
- **Settings:** every row says what it changes, or that it is read only. No row
  looks editable and does nothing.
- **The Files screen is deleted.** It was not wired to any tab or to the shell.

## [1.0.41] - 2026-12-13

### Fixed - safety and data
- **The Locker never writes an empty loadout.** Every write replaces a whole
  schema, so an empty or unread group would wipe his loadout. When the account
  holds items, an empty read sends nothing and says `Your loadout did not load,
  so nothing was changed.` A preset that came back with no item is refused the
  same way.
- **A failed quest list is not forever.** Refresh clears the failed flag and the
  per-quest memo, so one bad read no longer shows an empty list for the rest of
  the session.
- **No quest row is dropped.** A quest with no words stays in the list under its
  template id, an honest label, and one log line says why.
- **No made-up shop price.** A price the reply did not carry is no longer read as
  zero: the row says `The price is not known` and the Buy question never opens.
- **An unknown buy is said as unknown.** A timeout, no reply, a 5xx or a 200 that
  does not prove the purchase now says `I do not know if the buy of <item> went
  through.` and names what to check. A refund with no proof says the same.
- **A Battle Pass tier with no cost is not claimable.** A missing cost no longer
  becomes zero, so a paid tier is never called free.
- **gzip in one place.** The transport asks for gzip and decodes it, for the
  quest list, the shop catalog and the sprite catalog. The quest list drops from
  9,456,958 bytes to 486,244 bytes.
- **The Sprite season comes from the reply.** The typed-in `Ch8S1` trap is gone;
  a new season is read from the catalogue's own marker, and an unknown code says
  `Another season` and never crashes.
- **Backups are off.** `allowBackup` is false, and both rule files exclude the
  token store, so a copy of the app's files cannot carry his sign-in.
- **A failed key write cannot close the app.** The write is caught, logged once,
  retried, and the key is made again at the next start.
- **A failed renewal no longer blocks later ones**, a valid saved token is always
  answered, and the key is wiped only after Epic itself refuses it.
- **One lock around the Epic token**, so two callers cannot mint or renew at the
  same time.
- **The Gradle wrapper is back in the repo.** `./gradlew --version` works with no
  hand download.

## [1.0.40] - 2026-12-13

### Fixed - the connection now stays up
- **One session owns the Epic sign-in.** The device key, the account id and the
  EAS access and refresh tokens are kept in private app storage and renewed
  silently: the refresh token first, then a fresh `device_auth` mint from the
  saved key. A spent exchange code gets a new mint, never a retry. A renewal that
  fails no longer asks him to sign in again; it says it will try again.
- **A foreground service keeps the link.** The party, presence and chat link now
  live in a real foreground service with a visible notification, a heartbeat, and
  a reconnect that waits longer after each failure. It starts when the sign-in
  works or the Party tab opens, asks Android to leave the app alone, and stops
  when he signs out. The Party tab shows `Connection, connected.` or
  `Connection, not connected.`, and the line is only "connected" after a real
  answer.
- **The party is read by the service.** Epic ending a party or refusing a token
  says `The party service is not answering. Friends and quests still work.` and
  the service keeps trying, with a wait between tries.
- **Quest text loads on a phone.** The quest list is asked for with gzip, that one
  call gets a longer timeout, the work runs off the main thread, and the joined
  text is kept on disk. If the list still fails, the text is read for the owned
  quest ids in small batches. A quest with no words is left out and logged.
- **Sprites read his real inventory.** The sprite token is minted with the proved
  call (a fresh uuid nonce) and the inventory is read with that bearer. The false
  "not yours" line is gone; a failure says the true reason.
- **The Locker no longer closes.** Repeated list keys, an empty slot list and an
  item with no variants, series, styles or added date can no longer throw.
- **A Log screen he can find.** Settings has a Log screen with every line this
  session, in plain words first, and a Copy button that copies all of it.
- **The shortcut button says "saved mode", not "usual mode".**

## [1.0.39] - 2026-12-13

### Fixed - five faults he hit on the phone
- **The friends list loads, and the invite window shows it.** The list is read
  from `/friends/api/v1/{me}/friends` on the Epic `eg1` token, with the summary
  as the fallback: the same summary URL answers 401 with the party token, proved
  live today. The search field filters the list he already has as he types. It
  never sends a request and never says no friend while the list is loading.
  Each row says the name, then presence when Epic sent one.
- **A failed friends read says so plainly.**
  `The friends list did not load. It will try again.`
  It retries once with a freshly minted `eg1` token, and every failure writes one
  log line with the HTTP status and Epic's own code.
- **The party line tells the truth after a real failure.**
  `The party service is not answering. Friends and quests still work.`
  The party calls keep their own token, the friends and quest calls keep the
  `eg1` token, and the log names the step, the method, the path, the status and
  Epic's `errorCode` for the token chain and for each party call.
- **The mode comes from the party, and nowhere else.** The status line reads the
  party's playlist and says a plain label: `Mode, Zero Build Solos.` A party that
  names no known playlist says `Mode, not known from the party.`, and no party
  says `Mode, not in a party.` The words usual mode are gone from every spoken
  line.
- **A quest row says real quest text.** The objective description comes first,
  then the quest description, then a word-like name. A template id, an internal
  name, an empty string or null is never a row. A quest with none of the three
  is left out, and one log line names its template id.
- **The level is the number the profile holds.** Level, XP and the XP to the next
  level come from `book_level`, `book_xp` and `season_num` in the athena profile.
  A missing level states no level. A fixture profile pins the arithmetic:
  level 23 with 40,602 XP says `39,398 XP to level 24.`

### Tests
- `FriendsListRouteTest`: the list route with the `eg1` token, presence, the
  summary fallback, and the failed list.
- `FriendsListTest`: the filter as he types, name order, presence, the heading,
  and the exact failure line.
- `QuestTextFallbackTest`: the three text places in order, a template name
  rejected, a wordless quest left out and logged, and a real quest kept.
- `LevelFixtureTest`: a profile fixture pins the level, the XP and the next-level
  arithmetic, and a profile with no level states none.
- `StatusLineTest`, `AppSettingsTest`, `BuildFeaturesTest`: the new mode labels.

## [1.0.38] - 2026-12-13

### Fixed — a party failure is not permanent
- **One party failure no longer closes the Party tab.** The failure is forgotten
  when the Party tab opens, when the app comes back to the front, and after ten
  seconds, so a later call mints a party token again. One call makes one try;
  nothing loops.
- **A refused party token is replaced once.** On a 401 or 403 the saved party
  access and refresh tokens are thrown away, one fresh token is minted through
  the same two proven steps, and the call is retried one time. Only then is a
  failure reported.
- **The sentence tells the truth.**
  `The party service did not accept the party link. It will try again.`
  The Epic sign-in is still good, and no party failure says to sign in again.
- **The log names the failing step:** the exchange code, the party token
  exchange, the party token refresh, or the party call itself, with the HTTP
  status and Epic's own error code. The log screen shows that line.
- **The other tabs are unaffected.** Quests, the profile, the locker and the
  shop read with the Epic token, so a refused party link cannot block them.

## [1.0.37] - 2026-12-13

### Changed — a quest row reads like a progress bar
- **A row says four things in this order:** the quest text, the count as a plain
  fraction, `Completed` once it is done, then the XP. For example
  `Damage opponents beyond 50 meters. 1,358 of 2,000. 10,000 XP.`
- **A done quest keeps its fraction**, for example
  `Eliminate opponents in a single match. 5 of 5. Completed. 10,000 XP.`
- **No row says `done`, `Done`, a percent or `XP paid.`** The fraction is the
  whole count.
- **A quest with no known target says no count**, for example
  `Talk to Aria. 10,000 XP.` Nothing is guessed.
- **Nothing else moved:** the seven filters, `Closest to done` as the default,
  the same fraction for the count filters, `Quests, 298 quests`, the sixty-second
  read, `Updated 1 minute ago.`, and the words `claimed` and `not claimed` only
  on Battle Pass tier reward rows.

## [1.0.36] - 2026-12-13

### Fixed — a quest has no claim step
- **Epic pays the XP when the quest is finished.** A quest row no longer says
  `Claimed` or `Not claimed`, because there is nothing to claim. The only claim
  buttons in Fortnite are for Battle Pass tier rewards.
- **An open quest still says its two numbers and its percent**, for example
  `Damage opponents beyond 50 meters. 1,358 of 2,000 done, 68 percent. 10,000 XP.`
- **A finished quest says `Done`**, for example `Search chests. Done. 10,000 XP.`
  A quest counts as finished when an objective reaches its target, or when the
  profile marks the quest `Claimed`.
- **`XP paid.`** is added after the amount when the profile already shows the XP
  is in the account. It is one short sentence, and only for a finished quest.
- **The live line is unchanged**, for example
  `Damage opponents beyond 50 meters is complete.`
- **Nothing else moved:** the seven filters, the `Closest to done` default, the
  sixty-second read, `Updated 1 minute ago.`, and no read while the section is
  closed or the app is behind another app.

## [1.0.35] - 2026-12-12

### Added — seven filters on the Quests screen
- **The Quests section opens on Closest to done.** One control holds all seven
  values and reads the chosen one: Closest to done, Most XP first, By group,
  Only started, Not started, Where you play, Resets soon. The choice is kept
  between visits.
- **Every quest stays in the list.** The heading says the whole count, for
  example `Quests, 298 quests`, and the line under the filter says what the
  filter shows. A filter only shortens or reorders the rows; nothing is
  dropped.
- **A row says the count and the percent**, for example
  `4 of 5 done, 80 percent`, and the XP only when a quest pays XP.
- **By group** draws only the groups this account has: Battle Pass (Aria and
  the other character quests), Story, Map Mastery, Reload map mastery, Weekly,
  Creative weekly, Mobile app, Sprite and mastery, Events, Other.
- **Where you play** names Battle Royale, Reload, Blitz, and the island when
  the data names it: Surf City, Squid Grounds, Springfield.
- **Resets soon** shows the weekly and daily quests that reset inside two days,
  soonest first.
- **An empty filter says so**, for example `No quests match Not started.`

### Added — the numbers stay live
- **The profile is read again once a minute while the Quests section is open**,
  and at once when the section opens or the app comes back to the front.
- **Nothing is read when the section is closed or the app is behind another
  app**, and there is never more than one profile read in a minute.
- **`Updated 1 minute ago.`** says how old the numbers are; after two minutes it
  says `This list is old.`
- **A finished quest is said once**, for example
  `Damage opponents beyond 50 meters is complete.` No other number is spoken.

### Changed — the quest text and the XP join
- **The whole quest text list is one call**, `GET https://prod.fn-api.cc/v1/quests`:
  the target is `data.quests["quest:<id lower case>"].objectives[<id>].count`.
- **An objective with a count above 1 adds up; a count of 1 is a step**, done or
  not done, so `3 of 1` can never be said.
- **The XP join removes the `Quest:` prefix**, which the profile carries and the
  XP service does not.
- **The one row he checked still reads** `Damage opponents beyond 50 meters.
  1,358 of 2,000 done, 68 percent. 10,000 XP. Not claimed.`

### Tests
- Each filter with real rows, an empty result, a quest with no target, a quest
  with no XP, the seven spoken names, the sixty-second rule, the no-read rules
  while the app is behind another app or the section is closed, and one test on
  the real reply shape with 298 active quests.

## [1.0.34] - 2026-12-12

### Fixed — he signs in once, ever
- **One key is made at the first sign-in, and it is the only way in after that.**
  The app asks Epic for a `deviceAuth` key with the token the sign-in just
  returned, and keeps the device id, the account id and the secret in private
  app storage, encrypted with a key from the Android keystore. No code, no
  browser and no new sign-in are needed again on this phone.
- **A renewal is the four calls proved live at 17:10 on 2026-12-12.** The key's
  `device_auth` grant on the Android game client (with `account_id`, which Epic
  requires; without it the answer is 400 `account_id is required`), a `GET` to
  `/account/api/oauth/exchange` for one code, the code traded with
  `token_type=eg1` on the PC client, and the `eg1` token that answered the
  profile read and the Sprites inventory.
- **The `eg1` token is what every screen gets.** The key's own token is opaque,
  so the app trades it once before it is saved. The profile, the party, the
  Sprites and the launch link all take the `eg1` token they took before.
- **The Android bearer is reused and refreshed.** It is kept with its own refresh
  token, and `grant_type=refresh_token` renews it when it is close to expiry, so
  it never runs out while he is using the app. That refresh token is bound to the
  Android client, so it is stored apart from the Epic one and never sent with the
  PC client.
- **A refused refresh is not the end.** If the Android refresh answers no, the
  key is used instead, because the key does not expire.
- **A sign-in from an earlier build gets its key too.** After a renewal through
  the saved refresh token, a phone without a key makes one, so the next renewal
  needs no browser and no code.
- **Only a refused key asks for a new sign-in.** A 401 or 403 from the key means
  he changed his password or revoked the key, and only then is the sign-in
  cleared. A 400, a 500 or a dropped connection is not a refusal.
- **The secret never leaves the phone.** It is not in the repository, not in a
  test, not in a log line and not in these notes. A test reads every log line a
  renewal writes and fails if the secret or the device id is in one.

### Changed — the words on Settings
- **`Sign-in. Signed in, and it will not ask again.`** is said when a key is
  stored, on the first line of Settings and after a finished sign-in.
- **`Sign-in. Not signed in.`** when nothing is saved.
- **`Sign-in. The key was refused. Sign in again.`** when Epic answered 401 or
  403 to the key. The screen that sent the request says the same sentence.
- **`Sign-in. Signed in.`** on a sign-in that worked and has no key yet.
- **One line about the saved key, said once.** `Signed in with your saved key.`
  is spoken the first time a key mints a token in a session, and never again.

### Tests
- `DeviceKeyRenewalTest`: a key stored at the first sign-in and kept off the log,
  a renewal in the proved order, a refused key, a refused Android refresh that
  falls back to the key, a fresh Android refresh that does not spend the key, a
  profile read from the renewed token, one key made once and reused, and no
  secret in a log line.
- `DeviceKeyTest` now checks the Android refresh token in its own field, and that
  only a 401 on the key says the key was refused.
- `TalkBackRulesTest` checks the exact new key line.

The stored tokens gained the Android bearer and its refresh token, so this is
1.0.34 (36), one patch above 1.0.33 (35), and it installs in place.

## [1.0.32] - 2026-12-12

### Added — his Sprites open on this season, and one control shows every season
- **The tab opens on this season.** The heading reads
  `Your Sprites, Infinite Season 1.` and the line under it reads
  `0 of the season's 10.`: the first number is what he owns from that season, the
  second is how many Sprites the catalogue lists for it.
- **One control shows the rest, in words.** `Show all my Sprites, including past
  seasons` switches to every season, grouped under headings such as
  `Chapter 7 Season 3, 2 Sprites`. The same control then reads
  `Show only this season's Sprites`, so it always names what it does next.
- **The control reads nothing.** Both views are drawn from the one inventory
  answer, so a filter is never a second call.
- **Nothing he owns is invisible.** His two Sprites are Chapter 7 Season 3, so
  the season view adds one line, `You own 2 Sprites from other seasons.` A key
  the catalogue does not list keeps the last group,
  `Sprites Epic no longer lists, 1 Sprite`, named in plain words from its key.
- **Where a season's words come from.** The catalogue's `fromPreviousSeason:
  false` marks this season's ten entries, and its `released` field holds the words
  for each season: `Ch8S1` is said as Infinite Season 1 and `CH7S3` as Chapter 7
  Season 3. No code such as `Ch8S1` reaches a sentence.
- **Every row still says its level and its mastery**, including a past-season
  Sprite that is not mastered, and every row is one TalkBack node.
- **The season's free list stays** under his Sprites, on every answer.

### Tests
- `SpriteViewsTest`: the season view and its count, a Sprite of this season, the
  all view in words, the newest season first, the dropped-key group, one
  inventory call for both views, and the words of a season code.
- `SpriteCatalogTest` reads this season's code, its count and each Sprite's season
  from the real reply; `SpritesServiceTest` checks the season each Sprite carries.
- `ComposeSemanticsTest` draws both views: the headings are headings, every row
  is one node, and the one control is named for its action.

This is 1.0.32 (34), one patch above 1.0.31 (33), so it installs in place.

## [1.0.31] - 2026-12-12

### Fixed — the start close of 1.0.27, in the tagged build
- **1.0.30 (32) was tagged from a build made before this fix.** That APK still
  closed at start. The notes for the cause and the proof are in the 1.0.30
  section below.
- **This build carries that fix.** `PassesViewModel` has the `(Application)`
  constructor the framework asks for, so the first screen is made on every
  start. `StartupTest` opens the real `MainActivity` with no saved session.
- **This build also carries the start guard.** A crash while the first screen is
  built is recorded once, and the next launch draws the tab list with one spoken
  line: `Something failed at start. Open Progress.` No upload, no analysis.
- **The Passes tab can no longer close the app.** A failed catalogue read, XP
  read, claim or quest text says `The passes did not load. Refresh your passes.`
  Two reward groups with one title cannot make two equal list keys, and a reward
  with no name is said as `Unnamed reward`.
- **Nothing else changed.** The party watch, the passes and the Sprites are the
  same as 1.0.30.

This is 1.0.31 (33), one patch above 1.0.30 (32), so it installs in place.

## [1.0.30] - 2026-12-12

### Fixed — the app opens again, and a start failure says so
- **The cause.** `PassesViewModel` took its transport as a second constructor
  parameter with a default value. Kotlin compiles that to a two-argument
  constructor and a synthetic one. It does not compile the one-argument
  `(Application)` constructor that the Android framework asks for by reflection.
  `MainActivity` makes that view model on every start, before any screen, so
  `SavedStateViewModelFactory` threw `RuntimeException: Cannot create an instance
  of class com.fortnitecloudsync.ui.PassesViewModel` and the app closed. That is
  the silent close he heard on 1.0.27 (29).
- **The proof.** `StartupTest` opens the real `MainActivity` with no saved
  session. Before this fix it failed with that exact exception, at the
  `viewModel()` call in `MainActivity`; after it, the test passes.
- **The fix.** `PassesViewModel` now has an explicit `(Application)` constructor,
  so the framework can make it. The two-argument form stays for the tests.
- **A failure while building the first screen no longer closes the app.** A
  start crash is recorded once in the app's own preferences, and the next launch
  draws the tab list with one spoken line:
  `Something failed at start. Open Progress.` Every tab is still a named
  TalkBack tab, and Progress opens. Nothing is uploaded and nothing is analysed.
- **The settings copy at start cannot close the app.** A failed asset copy is
  held, so the screens that need the catalogue say their own line instead.
- **The Passes tab holds its own failures.** A catalogue read, an XP read, a
  claim and the quest text now catch a failure and say one line:
  `The passes did not load. Refresh your passes.` The app stays open.
- **Two reward categories with the same title cannot close the tab.** The list
  key now carries the row's place, so equal titles never make equal keys.
- **A reward with no name is said as `Unnamed reward`.**

### Tests
- `StartupTest` opens the real `MainActivity` with no saved session.
- `StartGuardTest` reads the safe-mode tab list and the one line back, and checks
  that the flag is read once and cleared.
- `PassesScreenHardeningTest` draws the empty state, one item, a blank name and
  two categories with the same title.
- `PassesParseTest` reads empty, null and one-item replies, and a profile with no
  purchase flag.

The 1.0.30 tag was cut from a build made before this fix, so 1.0.31 (33) is the
first tagged build that opens.

### Added — your party says who joins, leaves, leads and is ready
- **One short line per change, said once.** `Sam joined your party.`
  `Sam left your party.` `Sam is now the party leader.` `Sam is ready.`
  `Sam is not ready.` The app keeps the last party read and compares the next one
  with it, so a read that changes nothing says nothing. Selecting the tab no
  longer reads out the list he already had.
- **The watch is the party read the tab already sends.** The app holds no socket
  that carries party member events: the presence socket route is gone, and
  `kotlin-core/presence/.../PresenceReader.kt` records that
  `wss://connect.epicgames.dev` never delivered presence. So the watch repeats
  `GET /users/{me}`, byte for byte the read the Party tab makes, every 15 seconds
  while the Party tab is open and the app is in front. No second socket is
  opened, and nothing is written to the party.
- **Ready comes from the member's own meta.** `Default:MatchmakingInfo_j`
  (`readyStatus`) first, then `Default:LobbyState_j` (`gameReadiness`, then
  `inGameReadyCheckStatus`), then `Default:FortMatchmakingMemberData_j`. A member
  whose record says none of them is never said to be ready or not ready.
- **Names are words, never ids.** A line uses the member's display name. A member
  with no name is `A player joined your party.` An account id is never spoken.
- **Quiet rules.** His own join is not said. Nothing is said while the app is in
  a match with the Party tab closed. One member is said at most once a minute, so
  a party that flaps cannot chatter. A failed read says nothing at all.
- **His own action is not said twice.** After a kick, a promote or an accepted
  invite the app already said what happened, so the read that follows is silent.
  The same holds after he leaves the party.
- **The setting covers all four changes.** Settings says `Tell me when someone
  joins, leaves or gets ready in my party`, and its switch answers `Party join,
  leave, leader and ready speech is on.`
- **Tests from recorded party reads.** One member then two says one join; one
  again says a leave; a leader change, a ready change both ways, the same read
  twice, a member with no display name, his own join, and the one-minute quiet
  window.

This is 1.0.30 (32), one patch above 1.0.29 (31), so it installs in place.

## [1.0.29] - 2026-12-12

### Added — the XP left in this Battle Pass level
- **One new line in Progress, after the level and the XP.** For his account it
  reads `39,398 XP to level 23.` The number is the flat level cost minus
  `book_xp`, and the next level is `book_level` plus one.
- **The rule is said once, in the same row.** `A level costs 80,000 XP this
  season.` Two short sentences in one TalkBack node, and the row is not a live
  region, so a refresh does not read it out again.
- **The cost is a per-season constant, not a typed number.** `LevelXpCost` holds
  one entry for season 44 (`80_000`). A new season adds one entry and no other
  code changes.
- **Checked against his own history.** At level 20 with 78,025 XP the line said
  1,975 to level 21, and the level then rose. At level 22 with 40,602 XP it says
  39,398 to level 23. Both reads are tests.
- **No line when the profile cannot prove it.** A missing `book_level` or
  `book_xp`, or a season with no known cost, shows no row at all. An XP value at
  or above the cost means the level should have risen, so the row says `XP to the
  next level is not known right now.` instead of a wrong number.
- **Each read is logged.** The status log gets one line with `book_level`,
  `book_xp`, the season and the words the screen says, so the curve can be
  checked from the history.
- **The profile read did not change.** The Progress tab already reads QueryProfile
  on athena; the same answer carries `book_level` and `book_xp`, so there is no
  new endpoint, call, header or body.

This is 1.0.29 (31), one patch above 1.0.28 (30), so it installs in place.

## [1.0.28] - 2026-12-12

### Added - the Sprites tab reads his own Sprites
- **His two Sprites, in one sentence each.** The tab reads the Sprite module of
  the Magpie inventory and says `Fire Sprite, level 1 of 5, not mastered.` and
  `Water Sprite, level 1 of 5, not mastered.` A Sprite is named by the free
  catalogue's own name for its inventory key, so a raw key such as
  `Water_Variant_Base` is neither drawn nor said.
- **Dust and starter, one line each.** `210 Sprite Dust.` from
  `Currency_ExtractionPoints`, and `Your starter Sprite is the Fire Sprite.` from
  the module's `StarterRelic`.
- **The season's list stays.** The Sprite service's list of the season is under
  his Sprites, under its own heading, on every answer, including a refused one.
- **Nothing is written.** No claim, no extract, no equip and no buy: one token
  call and two GETs.

### Fixed - the `User-Agent` Cloudflare refused
- **The agent is explicit.** The gateway in front of the inventory answers a
  library default such as `Python-urllib/3.13` with `403` and the five plain
  words `error code: 1010`, before Epic sees the token. The app sends its own
  agent, and if Cloudflare refuses that one, one second read uses the game's own
  agent (`EOS-SDK/1.16 Fortnite/...`).
- **A refusal is a failure, not an empty list.** `error code: 1010` is never read
  as "no Sprites": it says `Epic did not answer for your Sprites. Try again
  later.` The season's list stays under it.
- **The request is the proved one.** The URL keeps its `%3A*` module filter and
  `includeMetadata=true`, the token body keeps its URL-encoded `eg1`, the PC
  game client and a `nonce` of unix seconds. A test compares the URL, the headers
  and the body byte for byte.

### Added - the level curve, and where it comes from
- **The catalogue has no XP.** All 79 entries of `https://prod.fn-api.cc/v1/sprites`
  have `infiniteLevels` null and no `xp` field, and `perks[].scaling` holds the
  ability value at each level, not the XP to reach it. So the curve is the
  Fortnite Wiki's Chapter 7 table: 450, 600, 1,100 and 2,100 Sprite XP for the
  four steps, 4,250 in total. The four steps add up to the total the same table
  gives, so they are the XP for each step, and the thresholds are their running
  sum. At 0 XP a Sprite is level 1, which the table says in words.
- **The read is kept for the session.** The tab reads once, the catalogue and the
  token are reused, and Refresh reads only the inventory again.

This is 1.0.28 (30), one patch above 1.0.27 (29), so it installs in place over it.

## [1.0.27] - 2026-12-12

### Added — three passes, each with its own rewards, and a purchase check that spends nothing
- **The LEGO Pass and the Music Pass have their own catalogues.** Both are proved
  live on 2026-12-12 on the same service as the Battle Pass:
  `GET https://fnapi.osirion.gg/v1/season-passes/lego-pass?lang=en` answers `200`
  with `modeId: "juno"`, `LEGO® Pass`, `Winter Wishes`, max level 29 and 15
  rewards in `JunoSeason08PassCategory1`; `GET .../v1/season-passes/festival-pass?lang=en`
  answers `200` with `modeId: "music"`, `Music Pass`, `TwinDrill Diva`, max level
  29 and 15 rewards in `MusicPassS16_Category`. The names in the brief,
  `/v1/season-passes/lego`, `.../juno` and `.../music`, are not routes: each one
  answers the 805-byte documentation page, so the app never calls them.
- **The screen switches between three passes.** `Battle Pass`, `LEGO Pass` and
  `Music Pass`, each one TalkBack node that says its name and whether it is
  chosen. The open pass shows its own level against its own cap (`Level 22 of
  29`), its own currency (`3 pass currency`, or `21 Battle Stars`), its own
  rewards and the claimed state from its own `AthenaSeason:` item's
  `purchased_offers`.
- **A pass with no catalogue still says its level.** `Level 22 of 29` stays, and
  the reward section says `Rewards for the LEGO Pass are not available.` The
  Battle Pass's rewards are never reused for another pass.
- **The service's currency ids are never read aloud.** `JunoSeasonPassCurrency`
  and `MusicPassNote` are said as `pass currency`. A price reads `2 pass
  currency`.
- **Claiming stays on the Battle Pass, where it is proved.** The LEGO Pass and
  the Music Pass rows are plain text and one sentence says why: `Claiming is off
  on the LEGO Pass. The claim is not proved for this pass.` No claim was sent for
  either pass in this chat, so neither one pretends to have one.
- **A read-only ownership line, and no purchase anywhere.** `Battle Pass: owned.`
  comes from `stats.attributes.book_purchased` in the profile read the app
  already makes. The athena profile carries no ownership flag for the LEGO Pass
  or the Music Pass, so those lines say `ownership is not reported` rather than
  guess. Nothing in this change buys a pass, a tier or a level.
- **The quests do not change.** Their rows, their XP and the progress screen are
  untouched, and the quests show on the Battle Pass only.

## [1.0.26] - 2026-12-12

### Fixed — fill is offered only where it means something, and a solo says so
- **A solo match has no fill step.** His words: "Fill only means something in
  duos, trios and squads. A solo match has no teammates, so the setting is there
  and does nothing." When the team size is Solo the fill question is not drawn, it
  cannot be focused, and fill is not spoken at all. The state line reads
  `Now: Zero Build, Solo.` A solo change never sends the fill PATCH and never says
  that fill did not hold.
- **Fill is asked from Duo up.** Duo, Trio and Squad ask the same fill question
  and send the proved `Default:PreferredPrivacy_s` PATCH, read back as before.

### Added — the app says what kind of target it is, before the controls
- **A playlist is `Zero Build, a playlist.`** Battle Royale, Zero Build, Blitz
  Royale, Reload and every other playlist row say this when they are picked. The
  steps are mode, team size, fill (from a duo up), privacy.
- **A Creative island is `Star Wars Droid Tycoon, a Creative island.`** An island
  asks privacy only, as private or public, and never fill. Its two words are still
  `Island private: only your party can join.` and
  `Island public: anyone can join your party.`
- **Trio.** The links data lists Solo, Duo, Trio and Squad. Battle Royale has one
  code for every team size, so it offers Trio. Zero Build and Blitz Royale keep
  the codes the app has: solo, duo and squad, with no trio code to send. A
  Discover row offers the sizes its own record reports, and a party of three now
  reads as a trio.
- **An island offers no team size.** The island's own reply carries no team-size
  field, so the app offers none and guesses none.

This is 1.0.26 (28), one patch above 1.0.25 (27).

## [1.0.25] - 2026-12-12

### Changed — the Sprites tab reads the Sprite service, not the wiki
- **One keyless call, kept for the session.** `GET https://prod.fn-api.cc/v1/sprites`
  needs no key, no token and no header. The first open of the tab makes the call,
  and every later open in the same session reads the answer from memory.
- **Only this season's Sprites are listed, and the count comes from the answer.**
  The reply carries 79 Sprites across `CH7S3`, `Ch7MS`, `Ch7S4` and `Ch8S1`. The
  tab keeps the `Ch8S1` entries and counts them, so `10 Sprites in Infinite
  Season 1.` is read from the list, not typed into the app. A Chapter 7 Sprite is
  never shown.
- **The cards are in the service's dex order**, 70 to 79: Nox first, Fin last.
- **The new fields are said where they mean something.** Each card adds one
  sentence: `Ability Nox Haste, with levels 1 to 5.` and, when a variant carries
  one, `Infinite Fin needs level 10.` A variant that needs level 1 adds nothing.
  The Sprite's own `minInfiniteLevel`, `maxInfiniteLevel` and `infiniteLevels` are
  null on all 79 entries; the numbers live on `variants[]`, which is where the app
  reads them.
- **A perk's numbers are not said.** `perks[].scaling[].levels[]` gives a value
  for each level 1 to 5 but never says what it counts, so no value is read out.
  The card says how many levels the perk reaches and no more.
- **A failed read is one sentence and no card.** `The Sprite list did not load.
  Check the connection, then open this tab again.` The list stays empty, the app
  does not crash, and the call is not repeated in this session.
- **The honesty line stays.** The tab still says the Sprite collection, the Sprite
  Dust and the Gizmos are not in the profile this app reads. The wording now names
  the Sprite service, because the list is a service's, not a wiki's.
- **The tab's own line no longer states a count.** It says `The season's Sprite
  list. Not your collection.`, because the count is known only after the read.
- **Quests, rewards, the party, fill and the sign-in are untouched.**

This is 1.0.25 (27), one patch above 1.0.24 (26), so it installs in place.
## [1.0.24] - 2026-12-12

### Added — fill, proved on the party, and the state said before a change
- **Fill is a party setting, not a launch option.** The launch link's
  `/Fortnite.com/Matchmaking:MatchFill` is read-only, so a link cannot set fill.
  The app writes fill on the party, in `Default:PreferredPrivacy_s`: `Fill` for
  fill on, `NoFill` for no fill. Proved live on his party on 2026-12-12: the PATCH
  answered `204` with an empty body, and the next read showed revision 6 with
  `NoFill`; the same PATCH with `Fill` answered `204`, and revision 7 held `Fill`.
  His party has no `Default:AthenaSquadFill_b`, and the app never uses that key.
- **Only the read-back is spoken.** After the write the app reads the party again
  and says what the key holds. A party without the key says "the party does not
  say whether fill is on."
- **The app says where he is before it moves him.** Before any mode change it
  says `Now: Zero Build, Solo, no fill.` After the change it reads the party
  again and says what it holds, for example `Zero Build, Squad, fill on.`
- **A half change is said as a half change.** When one part held and another did
  not, the sentence names both: `Mode and team size held, but fill did not. The
  party says Zero Build, Squad, fill on.` A party that cannot be read back says
  `The change is not confirmed. The party could not be read back.`
- **His order, one tap each.** Pick the mode, then the team size, then fill, then
  privacy. Nothing is sent until the last answer, and each answer is one button.
  Fill and privacy on the Party tab follow the same read-back rule.
- **One change at a time.** A second tap while a change is in flight says `One
  moment. The last game is still loading.` and sends nothing.
- **Creative islands have no fill.** An island is private when the party is
  `INVITE_ONLY` and public when it is `OPEN`, both proved live, and the app words
  them `Island private: only your party can join.` and
  `Island public: anyone can join your party.` The app never models fill for an
  island.
- **No option names are spoken.** Every control is one TalkBack node with one
  short sentence.

## [1.0.23] - 2026-12-12

### Fixed — one launch at a time, against the crash of 2026-12-12
- **A second tap during a launch sends nothing.** A playlist switch and a
  Creative island start share one guard, because a second send during a join is
  what killed the game. The second tap says "One moment. The last game is still
  loading." and no request goes out.
- **Nothing is retried.** A `200` with `"status":"notified"` is sent once. A
  timeout, a network error and a refusal send one request and never a second.
- **The guard clears by itself.** It stays closed for 20 seconds after the send
  answers, because the game takes about ten seconds to load; a tap after that
  time goes through, so the app cannot stay blocked. It also clears on sign-out
  and on Forget this device.
- **An island is spoken by its name.** The confirmation is "Sent Star Wars
  Droid Tycoon to Fortnite.", and a queued island says "Fortnite is closed.
  Epic saved Star Wars Droid Tycoon for the next start." The link code is never
  read aloud; it stays in the log.

### Changed — every screen is written to be heard
- **A tab is announced once.** The tab control says its plain name, its role and
  whether it is selected. The name no longer ends in `tab`, so TalkBack used to
  say `Settings tab, tab`. The sentence said when a tab opens no longer repeats
  the name: it says only the state, such as `3 players. You are the leader.` A
  tab with no state to add says nothing.
- **One row is one node, one sentence.** Reward rows, shop rows, purchase rows,
  slot rows, chat lines, setting rows, search rows and Sprite cards merge into a
  single node and their inner text is cleared, so a row is no longer read as five
  fragments and then again as one sentence.
- **A claim button says what it claims.** The row reads `Sprite Falls. Outfit,
  free reward, not claimed.` and the button under it reads `Claim Sprite Falls,
  free reward.` The question's two answers name the reward too: `Yes, claim
  Sprite Falls` and `No, keep Sprite Falls`.
- **Headings carry their count.** `Daily, 12 quests`, `Quests, 12 quests in 5
  groups`, `Rewards, 150 rewards`, `Outfits, 12 rewards`, `Saved presets, 2
  presets`, `Players in your party, 3 players`, `Invitations to you, 2
  invitations`, `Other passes you own, 2 passes`, `Battle Royale, 8 modes`, and
  every settings section heading is a heading now.
- **No live region talks over a list.** The status line, the shop balance, the
  shop entry title and the style title are plain headings now, not live regions.
  The players-left number was announced twice; it is announced once.
- **Nothing is read as an id.** A reward with no name says `Unnamed reward`, not
  its offer id. A mode search result no longer says a link type such as
  `BR:Playlist`.
- **Opening a tab starts at the top.** Each tab asks for focus on its first
  heading. This is a request, not a promise: TalkBack may still keep focus on the
  tab bar.
- **The requests did not change.** No call, body, header or layout structure
  moved. Only the words a screen says, the node it says them in, and one focus
  request at the top of a tab.

### Added — a listening script for Landon
- **`docs/talkback-check.md`** lists, for each of the eight tabs and the four
  windows inside Settings, two or three lines to listen for and the one thing
  that would be wrong. It takes about a minute per screen.
- **Tests for the reading rules** assert the real sentences: a tab name with no
  `tab` in it, one utterance per tab, one sentence per row, headings with counts,
  a state said in words, an error with its next step, and no id or template name
  in any spoken line. Four of them draw the real screens and read their
  accessibility nodes.

This is 1.0.23 (25), one patch above 1.0.22 (24), so it installs in place over it.
The words are what he hears, so they need their own version.

## [1.0.22] - 2026-12-12

### Added — a Sprites tab, and the truth about what it cannot read
- **A new Sprites tab**, after Battle Pass. One card per Sprite of Infinite
  Season 1, read as one TalkBack node and one sentence: `Nox, Legendary. All
  cooldown and recharge times are reduced. You get Nox when you first log in.
  Summon cost 100 Sprite Dust.`
- **It says what Epic does not publish.** The first line after the heading reads
  `Epic does not publish your Sprite collection, your Sprite Dust or your Gizmos
  in the account profile this app reads, so this list is the season's Sprites,
  not yours.` No count of his Sprites, Dust or Gizmos is shown, because none is
  proved.
- **The season's facts come from the Fortnite Wiki.** Ten Sprites with their
  rarity, ability and summon cost; the XP per level (level 5 at 2,100 XP, 4,250
  XP for levels 1 to 5); what Sprite Dust is; and what a Gizmo is. The wiki gives
  no number for an ability at each level, so the screen says that and invents
  none.
- **No call, no live region.** The tab reads nothing from the network, so it
  never marks itself busy and never speaks until he moves focus.
- **Nothing else changed.** The mode list, the party, the quests, the rewards
  and the sign-in are untouched.

## [1.0.21] - 2026-12-12

### Added — accept or decline a friend request in the app
- **Two buttons for each request.** The Friend requests window now has
  `Accept friend request from <name>` and `Decline friend request from <name>`.
  Each is one TalkBack node.
- **One short sentence for each result.** "Friend request accepted." or
  "Friend request declined." A refusal says why in one short sentence.
- **The calls are the friends service's own.** `POST` accepts a request and
  `DELETE` declines it, on `/friends/api/v1/{me}/friends/{friend}` with no body.
  The app already read the friend list from that service.
- **The sign-in token is the one that service takes.** The friend list, the
  friend search and the two answers now send the Epic sign-in token (`eg1`),
  not the party (EAS) token.
- **A 404 on Decline is not a failure.** The request is already gone, which is
  the same end state.

### Changed — the party actions say what Epic said
- **An invite that already waited is not called a new invite.** A 409 from the
  party service now says an invite was already waiting.
- **The invite refusals are one short sentence.** For example, "Epic refused the
  invite: that player is offline."
- **The party invite and the Whisper requests did not change.** Their method,
  path, headers and body are the ones the module already sent.

## [1.0.20] - 2026-12-12

### Added — the rewards, and a claim that is proved
- **A rewards section in the Battle Pass.** It sits after the quests, under a
  `Rewards` heading, and keeps the catalogue's own categories. One row per
  reward: the item name, the kind (Outfit, Glider, Loading Screen and so on),
  free or paid, the star cost and whether it is claimed.
- **A claim that asks first.** An unclaimed row is a button named for what it
  does, for example `Claim Sprite Falls, free reward.` or `Claim Heartbeat Wings,
  1 Battle Star, 21 available.` It asks `Claim Sprite Falls? Say yes.` and sends
  the one proven request only on yes. A reward he cannot afford is refused before
  anything is sent.
- **A claim is only reported as done when the profile proves it.** After Epic
  answers, the app reads the profile and the season item again. The offer id must
  be in `purchased_offers`; only then does it say `Claimed Sprite Falls. 21 Battle
  Stars left.` A refusal says what Epic said, in plain words.
- **Quest XP on every quest row.** The season XP is joined from the quests list by
  the quest id, without case, so a row reads `Quest. Damage opponents beyond 50
  meters. 1351 of 2000. 10000 season XP. Not claimed.` A quest that pays no XP
  says nothing about XP.
- **The pass list names the season and the cap.** Each pass he owns reads
  `LEGO Pass, Winter Wishes, level 22 of 29`, with the level from his profile and
  the cap from the catalogue.
- **One line about the XP pool**, said in the header only when his profile shows
  more than one pass.
- **The two catalogue replies are read once for the session.** A failed catalogue
  call says one sentence and the quests still show.
- **No other tab changed.** The mode list, the party code and the sign-in code
  are untouched.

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
  answer `<img id="..."/>` Search Golden Chests; the tag is removed.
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
- **The requests did not change.** Method, URL, header names and header order,
  the Basic credentials, `deployment_id` and the literal-space scope are the ones
  a live session proved.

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
  a call with Python's own error.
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

The notes for 1.0.9, and the notes that were written before it, are in
[docs/CHANGELOG-OLDER.md](docs/CHANGELOG-OLDER.md).
