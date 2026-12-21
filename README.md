# Fortnite Manager

Fortnite Manager is an Android app for your Fortnite account. It signs in to
Epic Games on your phone and helps you manage your game settings, locker, shop,
quests, Battle Pass and party.

The app is built for screen-reader users. Every screen speaks short, plain
sentences through TalkBack. It also works with touch and sight.

This is the Android app in
[LandonMoran/Fortnite-Manager](https://github.com/LandonMoran/Fortnite-Manager).
The package name is `com.fortnitecloudsync`.

## What you need

- An Android phone or tablet with Android 8.0 (API 26) or later.
- Your Epic Games account.
- An internet connection.

## Install

1. Open the [Releases page](https://github.com/LandonMoran/Fortnite-Manager/releases).
2. Download the newest `FortniteCloudSync-v...-release.apk` file.
3. Open the file on your phone. Allow "install unknown apps" if Android asks.

All builds use the same release signing key. Updates install in place, so you do
not need to uninstall the old version first.

## Recent releases

- **1.0.83**: The Creative screen now says that Fortnite controls a Party choice
  island's privacy in the game. The app removed the Public/Private selector and
  the party privacy write that did not work.
- **1.0.82**: Creative islands are back in the Mode tab. Search fortnite.gg by
  name or enter an island code, choose Public or Private on a Party choice
  island, and start the island. The app reads fortnite.gg directly with no
  proxy.
- **1.0.81**: The Item shop opens again and shows the current offers. It also
  shows the weekly offers. Buying and refunds work as before.
- **1.0.80**: Mode changes wait for Fortnite to update the party. If the new
  mode does not appear in about 25 seconds, the app says the change is not
  confirmed yet and asks you to refresh the party. It no longer shows a false
  error.

See [CHANGELOG.md](CHANGELOG.md) for the full release history.

## First sign-in

1. Open Fortnite Manager.
2. Tap **Sign in to Epic**.
3. Epic's sign-in page opens inside the app. Sign in with Epic, Xbox or two-step
   sign-in.
4. The app reads the sign-in code by itself. You do not copy or paste a code.

The app keeps an encrypted device key on your phone. It uses that key to renew
your sign-in without a new code. If Epic refuses the sign-in, the app says so and
asks you to sign in again.

**Forget this device** removes the saved key and signs you out. **Sign out of
Epic** also returns to the sign-in screen.

## What each screen does

The tab bar has seven tabs: Home, Quests, Battle Pass, Locker, Party, Settings
and Sprites. The Sprites tab shows only in Battle Royale and Reload. The Shop is
not a tab; its row is at the end of Home.

### Home

Home shows five lines: your level, your XP, your current mode, the connection
state and your party at a glance.

- **Fill** switch: turns match fill on or off for your party. It shows in a
  party from a duo up.
- **Change the mode**: opens the live mode list. See [Modes](#modes).
- **Shop**: opens the item shop.
- **Refresh the mode and the party**: reads the party again.

### Quests

Quests come from your Epic account. The app reads each quest's name, progress
and XP reward from Epic's own data. You can sort and filter the list, including
near-complete quests.

### Battle Pass

Choose one of your passes, such as the Battle Pass, LEGO Pass or Festival Pass.
The tab shows your level, the pass currency, rewards grouped by category, and
each reward's state.

Unclaimed rewards have a claim button. The app asks you to confirm first. It
then reads your profile again and only says claimed when Epic's copy holds the
reward. If a pass has no proved claim route, the tab says so.

### Locker

The Locker reads your active loadout and your owned items. It has slots for Skin,
Back Bling, Pickaxe, Glider, Contrail, Shoes, Aura, Emotes, Wraps, Jam Tracks
and Lobby Music.

- Open a slot to see what you own and what is equipped.
- Equip an item or change its style. The app reads the loadout back and says it
  is equipped only when Epic kept it.
- Equip a saved preset.
- Archive or unarchive items.
- Item names come from a copy kept in the app. The app does not download a name
  list while you use it.

### Party

The Party tab shows your party and the players in it.

- Friends list, party invitations, friend requests, invites and **Ask to join**.
- **Players left** in your match, from Epic's presence data.
- **Party link** switch: keeps a connection notice in the notification shade and
  reads your party while the app is away. Turn it off to stop the notice and the
  background read.
- **Who can join your party**: anyone, invite only or closed.
- **Who can invite**: anyone, any member or the leader.
- Party members: promote a member or kick a member. Only the leader can do
  these. You can also leave the party.
- **Party chat** and direct messages to friends.

The app reads your party back after each change. It says what Epic kept, not
what it hoped for. It can also tell you once when a player joins, leaves, becomes
leader or gets ready. That setting is in App settings.

### Shop

The Shop has three parts: Daily, Featured and Purchases.

- See the offers and your V-Bucks balance.
- Open an offer to see what it contains and what it costs.
- Buying asks for confirmation first. A purchase spends real V-Bucks.
- Purchases can be refunded through the Purchases part when Epic allows it.

### Sprites

The Sprites tab reads the Sprites you own from Epic's inventory. It shows them
grouped by Chapter and Season, your Sprite Dust, your starter Sprite and this
season's free Sprite list. It is read-only.

### Settings

Settings holds these areas:

- **Countdown speech** switch: says how many players are left in your match at
  fixed counts. Each count is said once.
- **Open Fortnite settings**: edit the game's own settings file from your Epic
  cloud storage. See [Fortnite settings editor](#fortnite-settings-editor).
- **Open app settings**: change whether the status line is read on open, search
  result detail, results per page, confirmation before a mode switch, party
  change announcements, vibration on a switch, wording, and the party link.
- **Open your mode**: the same live mode list as **Change the mode** on Home.
- **Open account**: your sign-in name, cloud file count, app version, a home
  screen shortcut, **Forget this device** and **Sign out of Epic**.
- **Open the log**: every line from this session and a button to copy it. The
  log never holds a token, device key or account id.

### Modes

The mode list comes from Epic's live links data. There are no built-in mode
entries.

- Battle Royale opens to the game, then Build or Zero Build, then the team
  sizes that epic lists.
- Reload shows the live map and the time it has left. Epic rotates the map.
- A **Ranked** switch sits inside a mode when Epic lists a ranked code for it.
- Tapping a team size starts that mode with a launch link. The app reads your
  party back and says whether the party took the new mode.
- **Creative islands** opens to island search on fortnite.gg and a 12-digit code
  lookup. On a Party choice island, Fortnite uses the privacy set in your game.
  The app cannot change it and says so on the screen. Islands with a fixed
  Public or Private setting show that setting and cannot be changed.

For a playlist change, the app asks for Fill (from a duo up) and privacy before
it sends. A solo change has no Fill step. It sends one change at a time and
does not retry a launch after a refusal.

The app can also change the mode of a running Fortnite client through Epic's
launch link. Epic reports what the client holds. The app cannot see your game
screen.

### Fortnite settings editor

The editor lists the settings files in your Epic cloud storage. Pick a file to
open. The app shows the game's own tabs, sections and setting names.

- Changes stay a draft until you tap Save.
- Fortnite must be closed while you save. The app refuses to save while the game
  runs.
- Before saving, the app checks that Epic's copy is still the file you opened.
- It keeps the replaced file as a local backup. It keeps the newest 10 backups.
- It uploads the edited file, reads it back and compares Epic's hash with the
  file it sent. It says saved only when the hash matches.
- A backup action tells you where the newest local backup is.

## How it works

- The app is written in Kotlin with Jetpack Compose.
- It talks directly to Epic's services from your phone. There is no Fortnite
  Manager server.
- The settings reader, sign-in, cloud storage, party, chat, presence, locker,
  shop, progress and Sprites logic are plain Kotlin modules in `kotlin-core/`.
- Sign-in tokens and the device key stay in private, encrypted storage on the
  phone. Android backup is off.
- A foreground service keeps the party link open while the app is away. Its
  notification always shows the last real result.
- The app reads a value before it shows it. If a read fails, it says the read
  failed. It does not show an empty list or a guessed value.

## Limits and safety

- Fortnite Manager is not a cheat. It does not play matches, automate gameplay
  or edit local game files.
- It uses Epic services that are not a public, stable API. Epic can change them
  at any time, so a feature can stop working.
- Mode changes and party changes affect your live party. Check the result in
  Fortnite.
- Shop purchases spend V-Bucks. Confirm the item and price before you buy.
- Some data is read-only, such as Sprites. Gizmos and some inventory data are
  not read.
- The app cannot confirm what your game screen shows. It reports what Epic
  holds.
- Fortnite `.sav` files are encoded by Epic. The editor uses the game's own
  settings model and catalogue.

## Documentation

User documentation is this file. Technical documentation is in `docs/`:

| Document | What it covers |
| --- | --- |
| [Architecture](docs/architecture.md) | App layers, sign-in, storage, background work and accessibility design |
| [Modules](docs/modules.md) | Gradle modules, app packages and helper tools |
| [Endpoints](docs/endpoints.md) | Epic routes used by the app and the endpoint catalog |
| [Settings editor](docs/settings-editor.md) | File format, save guards, backups and limits |
| [Party and social](docs/party-and-social.md) | Party, friends, chat, presence, fill and privacy |
| [Mode switching](docs/mode-switching.md) | Live mode list, launch link and party writes |
| [Coverage](docs/COVERAGE.md) | What works, what is read-only and what is not built |
| [Accessibility](docs/accessibility.md) | Speech rules, focus and the listening check |
| [Build and tests](docs/build-and-tests.md) | Build commands, test suites and CI jobs |
| [Release process](docs/release-process.md) | Versioning, release workflow and rolling asset |
| [Release signing](docs/RELEASE_SIGNING.md) | Signing secrets and key rotation |
| [Rules for main](docs/MAIN_RULES.md) | Rules for changes on `main` |

Release history is in [CHANGELOG.md](CHANGELOG.md). Older entries are in
[docs/CHANGELOG-OLDER.md](docs/CHANGELOG-OLDER.md).

## Credits and licence

This is a fork of
[GreenBeanGravy/FortniteCloudSettingsSync](https://github.com/GreenBeanGravy/FortniteCloudSettingsSync).
That project is the original desktop Python tool. This fork adds the Android
app.

The settings editor and sign-in behaviour follow FA11y, which uses the same
licence. The project is under the GNU Affero General Public License v3.0 or
later. See [LICENSE](LICENSE).
