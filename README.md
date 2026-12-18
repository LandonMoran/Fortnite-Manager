# Fortnite Manager

Fortnite Manager is an Android app that lets you check and change your Fortnite
account from your phone. It uses TalkBack first. Every screen is written to be
heard.

You sign in with your own Epic account. The app has no server. It talks directly
to Epic and says what Epic answers.

## What the app does

- **Home**: your level, your party and a quick way to change the mode.
- **Quests**: your quests, with progress and XP.
- **Battle Pass**: the Battle Pass, LEGO Pass and Festival Pass, with rewards and
  claims.
- **Locker**: equip skins, back blings, pickaxes, gliders, contrails, shoes,
  auras, emotes, wraps, jam tracks and lobby music. Save and load presets.
- **Shop**: the item shop and your purchases. You can buy and refund.
- **Party**: your party, friends, invitations and chat. Change Fill, who can
  join and who can invite. See players left and turn on the party link.
- **Settings**: edit your Fortnite settings file in your Epic cloud storage, and
  change app settings.
- **Sprites**: see the Sprites you own, grouped by season.
- **Mode**: choose a live Battle Royale mode, Reload map or team size, and
  change your lobby.

The app also has a **Log** screen. It shows what the app did in this session, in
plain words.

## Install

1. Open the [Releases page](https://github.com/LandonMoran/Fortnite-Manager/releases).
2. Download the latest `app-release.apk`.
3. Open the file on your phone and allow install from this source when Android
   asks.
4. Open **Fortnite Manager**.

All builds use the same release signing key. You only remove an old copy when
this page says to.

## Sign in

1. Tap **Sign in with your Epic account**.
2. The sign-in page opens inside the app. Enter your Epic account details and
   finish the security step.
3. When the page closes, the app reads the sign-in result and saves it.

The saved sign-in is kept in an encrypted device key. The key is made with the
Android Fortnite client details and kept by Android Keystore. The app uses it to
renew your sign-in without a new code.

**Sign out** ends this saved sign-in. **Forget this device** also deletes the
saved sign-in and the cloud sign-in that belongs to this app. Use it on a phone
you are giving away.

Epic passwords are never stored by the app.

## Use the app

The tabs at the top are Home, Quests, Battle Pass, Locker, Party, Settings and
Sprites. Each tab says its name, its source and its state. Sprites shows only
in Battle Royale and Reload. Shop opens from a row on Home.

- **Refresh** reads the current tab again. The app reads when you open a tab and
  when you tap Refresh.
- **Change the mode** on Home opens the live mode list. See
  [Mode switching](docs/mode-switching.md) for the steps.
- **Account** in Settings shows the signed-in name, cloud status and this app's
  version. It has sign out and Forget this device.
- **App settings** in Settings has the countdown speech switch, the tab opening
  speech switch, party link and party watch.
- **Copy the log** on the Log screen copies the text so you can paste it into a
  bug report. The log has no token, device key or account id.

### Edit Fortnite settings

1. Open **Settings**, then **Open Fortnite settings**.
2. Tap **Open the settings editor** and pick a file from your Epic cloud storage.
3. Change settings in the tabs. Tap **Save** when you are done.

Close Fortnite before you save. The app backs up the old file, uploads once and
reads the hash back. It says saved only when the hash matches. See
[Settings editor](docs/settings-editor.md) for the details.

### Change your party

Open the **Party** tab to see your party, members, friends and invitations. You
can invite, kick, promote, leave, ask to join and use chat. You can change who
can join your party and who can invite.

**Fill** is on Home. It shows only when it applies.

The **Party link** switch starts a foreground service. Its notification shows
the last real party read. The service reads every 15 seconds with the screen on
and every 60 seconds with the screen off. Turn the switch off to stop it and
remove the notification.

See [Party and social](docs/party-and-social.md) for Fill, privacy, friends and
chat.

## What the app does not do

- It does not spend V-Bucks without a confirmation.
- It does not show a value it could not read. A failed read says it failed.
- It does not create a new party or hold a game chat connection open.
- It does not read or equip Gizmos.
- It does not show last-online time.
- It does not change your game screen directly. It changes what Epic holds and
  reads it back.
- It does not download a name list while you use it. The cosmetic name list is
  built into the app.

## Privacy and safety

- Direct calls go to Epic services only. This fork has no developer backend and
  no analytics service.
- Tokens, device keys and account ids are removed from the log.
- A saved sign-in that cannot be renewed is cleared after one repair attempt,
  then the app returns to the sign-in screen with a plain message.
- The settings editor keeps the newest 10 backups of the file it replaces. It
  deletes them on sign out.

## Help and more detail

- [Troubleshooting](docs/architecture.md#when-something-fails)
- [Architecture](docs/architecture.md)
- [Modules](docs/modules.md)
- [Endpoints](docs/endpoints.md)
- [Mode switching](docs/mode-switching.md)
- [Party and social](docs/party-and-social.md)
- [Settings editor](docs/settings-editor.md)
- [Accessibility](docs/accessibility.md)
- [Feature coverage](docs/COVERAGE.md)
- [Build and tests](docs/build-and-tests.md)
- [Release process](docs/release-process.md)

## Licence

AGPL-3.0. See [LICENSE](LICENSE).

This is a fork of GreenBeanGravy/FortniteCloudSettingsSync. It keeps the
original licence and history.
