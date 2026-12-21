# Feature coverage

This page says what the app does now and what it does not do. It replaces the
old operation audit from the app-shell branch.

## Implemented

| Area | Status | Notes |
| --- | --- | --- |
| Epic sign-in | Done | In-app Epic sign-in page, automatic code read, token exchange |
| Saved sign-in | Done | Encrypted device key made with the Android game client, silent renewal, refresh-token fallback |
| Fortnite settings editor | Done | Cloud file picker, FA11y tabs and names, hash check before and after upload, local backups, Fortnite-closed guard |
| Locker | Done | Read and write the active loadout group; 11 slot groups including all emote and jam slots and Lobby Music; equip, styles, presets, archive and unarchive; read-back after a write |
| Shop | Done | Store catalogue, V-Bucks balance, purchase history, buy confirmation, refund; no equip from the shop |
| Progress | Done | Level, XP, XP left in the level, season wins and age of the read |
| Quests | Done | Quest text from Epic's profile and the public quest text service, filters and progress numbers |
| Battle Pass and other passes | Done | Battle Pass, LEGO Pass and Festival Pass; rewards, levels, currency and a claim with confirm and profile read-back where the catalogue proves a claim |
| Sprites | Done, read only | Owned Sprites, season grouping, Sprite Dust, starter Sprite, this season's free list and level cap |
| Mode list | Done | Live Battle Royale family from links, Reload map rotation, Ranked switch, nested team sizes, search |
| Creative islands | Done | Search fortnite.gg, look up an island code with Epic's public island data, show the privacy note for a Party choice island, start the island by code |
| Mode switch | Done | Launch link with launch token, one change at a time, party read-back |
| Party | Done | Live party read, members, leader, kick, promote, leave, Party link service, party watch |
| Fill and privacy | Done | Fill from duo up; joinability Open, Invite only and Closed; invite permission; revision guard and read-back |
| Friends and requests | Done | Friends list, incoming requests, accept and decline, invite, ask to join |
| Chat | Done | Party chat and direct messages, signal read history, Ed25519 message signing, no push |
| Presence and countdown | Done | Players left, mode and match state; countdown speech once per count |
| Accessibility | Done | One node per row, one announcement per change, focus at the top of a tab, plain sentences |
| Crash and offline safety | Done | Safe start guard, local redacted crash trace, damaged settings recovery, background startup work |
| Endpoint catalog | Research | 1056-entry v2 catalogue and 1024-entry v1 catalogue for reference |

## Not built or not read

| Item | Status | Reason |
| --- | --- | --- |
| Cloud file manager | Removed | The old Files screen for download, upload and delete is gone. The settings editor still lists and reads cloud settings files. |
| Downloads folder copy | Removed | No file download or upload screen writes to the phone's Downloads folder now. |
| `br-inventory` profile read | Not read | The only known field is not a proved V-Bucks value. The app does not show a guessed number. |
| Gizmos | Not read | Only Sprites were proved on the Magpie inventory route. |
| Sprite equip or claim | Not built | The Sprites tab is read only. |
| Chat push events | Not built | The app reads history and sends messages. Unread counters are read, not maintained. |
| Last-online presence | Not read | The route needs a namespace value the account data does not contain. |
| Party creation | Not built in the app | The app reads and changes an existing party. It does not create a new party or hold an XMPP socket. |
| Old Discover panels | Removed | Battle Royale modes come from Epic's links family. Creative islands come from fortnite.gg and Epic's public island data. |
| Creative privacy write | Not possible from outside | Live test 2026-12-21: a Creative launch selected its island with `MatchmakingSettingsV1.privacy = Fill` even while the party held `Default:PreferredPrivacy_s = Private`, `PrivacySettings_j.partyType = Private`, and the full Private config (`INVITE_AND_FORMER`, `INVITED_ONLY`, join confirmation). Fortnite rewrote `PreferredPrivacy_s` and `PrivacySettings_j` back to Fill and Public after a launch; joinability stayed but did not change the island privacy. A write to the member selection privacy was also overwritten at launch. Fortnite's own setting controls a Party choice island, so the app sends no party privacy key and says so. Creator-set Public or Private islands are shown as fixed. |
| Old member-select and Discover searches | Removed | The live links family is the one mode source. |

## Limits to keep in mind

- Epic's internal services can change without notice.
- A live read proves a value. The app never fills a missing value with a saved
  or guessed one.
- A mode change reports what the party record holds. It cannot see the game
  screen.
- A party write needs the party revision and a current read. A stale write is
  retried once at most.
- A refused token is repaired once, then the app says what failed.
- Shopping spends V-Bucks. Claiming a pass reward uses the pass's own currency.

The current build must keep the features in this table. `BuildFeaturesTest` in
`app/src/test` checks the main ones.
