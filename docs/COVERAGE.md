# Epic operation coverage

This is the audit of every proven Epic operation against what the Kotlin app on
`feat/app-shell` actually sends. It was written at commit `8fc8b437` before the
gaps below were filled, then updated with the fill.

"Wired" means a screen reaches the call through a view model or an action. A
module with no caller is not wired.

| # | Operation | Status | File and function |
| --- | --- | --- | --- |
| 1 | Sign-in with a pasted authorization code, plus refresh | Implemented | `kotlin-core/epic-auth/.../EpicGamesAuth.exchangeCodeLogin` (`grant_type=authorization_code`, `token_type=eg1`, Basic client `ec684b8c…f5c6`); refresh in `app/.../data/token/SessionKeeper.epicToken` / `partyToken`; screens `LoginScreen`, `WebLoginScreen` → `MainViewModel.authenticate` |
| 2 | QueryProfile for athena, common_core and br-inventory | Partial | athena: `app/.../ui/AthenaQuery.read` (Progress, Passes); common_core: `kotlin-core/shop/.../ShopService.history` (Item shop balance and purchases); br-inventory: **missing** |
| 3 | Mode switch by launch link | Implemented | `app/.../data/ModeSwitch.launch` / `launchIsland`, UI `ModeTab` → `MainViewModel.switchMode` / `switchToResult` |
| 4 | Discover pane: search over live link codes, resolve a code and its link type | Implemented | `kotlin-core/discovery/.../ModeSearch.search`, `lookup`, `record` (`GET /links/api/fn/mnemonic/{code}`, `linkType`); UI `ModeTab` → `MainViewModel.searchLive` |
| 5 | Party: read, invite, join, ask to join, leave, party chat send | Implemented | Read `FetchPartyState.state`; invite `InvitePartyMember.invite`; join `AcceptPartyInvite.accept` → `JoinPartyById.join`; ask to join `RequestToJoinParty.send` through `PartyExtrasBar` (new **Ask to join** button, Party tab); leave `KickPartyMember.leave`; chat `EpicChat.send` from `MainViewModel.sendChat` |
| 6 | Friends list and friend requests | Implemented | `kotlin-core/eosparties/.../Friends.all` (`GET /friends/api/v1/{accountId}/summary`), `Friends.requests` (`GET /friends/api/v1/{accountId}/incoming`), `Friends.accept` (`POST /friends/api/v1/{me}/friends/{friendId}`) and `Friends.decline` (`DELETE` on the same path); UI `PartyTab` friend list, and `PartyExtrasBar` → **Friend requests** dialog with an Accept and a Decline button per request |
| 7 | Locker: read and write the active loadout group, backup before write | Implemented | Read `LockerService.group`, `AthenaProfile.items`; write `LockerService.equipWithStyles` / `applyPreset` (`PUT /active-loadout-group`, whole schema sent back); backup `LockerBackup.save` → `locker-backup.json` in the app's files, set in `AppBackend.prepare` |
| 8 | Item shop: catalog, V-Bucks balance, buy guard | Implemented | `kotlin-core/shop/.../ShopService.catalog` / `history` (`Currency:MtxPurchased` in common_core) / `purchase`; `BuyGuard` and `ConfirmedBuy`; UI `ShopTab` → `ShopViewModel.buy` / `confirmBuy` |
| 9 | Progress: level, XP, season wins, quests, Battle Pass with claimed offers | Implemented | `kotlin-core/progress/.../AthenaProgress`, `QuestTextApi`, `SeasonPasses`; UI `ProgressViewModel`, `PassesViewModel` |
| 10 | Settings tables: read and write with the Python byte offsets | Implemented | `kotlin-core/settings-core/.../ClientSettings.parseFile` / `SettingsFile.toBytes` (offset walk checked against the Python fixtures); app bridge `data/bridge/SettingsBridge`; UI `SettingsPanels` / `SettingsScreen` |
| 11 | Sprites, Sprite Dust, Gizmos | Not readable | No profile holds them. Ownership and XP are in the Magpie inventory (`GET /api/magpie/v2/deployment/:deploymentId/domain/:domain/account/:accountId/workspace/:workspace/linkMode/:linkMode/inventory`, EOS Connect token with the `MagpieService` feature), and the item definitions are in the Extractable Relics catalog (`GET /fortnite/api/game/v2/extractablerelics/:moduleId/:version/getBackendCatalog/`, user access token). The app reads neither, so the Sprites tab is a reference list from the Fortnite Wiki and says so | `kotlin-core/progress/.../SpriteReference`, `SpritesText`; UI `SpritesTab` |

## What this audit changed

- **Item 4**: `ModeSearch.search` now sends a typed link code to the links call
  (`ModeSearch.lookup`) instead of the island-search call, and reads the
  reply's `linkType` (`ModeSearch.record`, `ModeResult.linkType`), which the
  full result line says. The screen already called `search`; nothing in the
  Party or Mode screens changed for this.
- **Item 5**: the Party tab gains two plain buttons in `ui/PartyExtras.kt`
  (`PartyExtrasBar`), drawn from `ShellScreen`. **Ask to join** opens a friend
  search and sends the existing `RequestToJoinParty.send` call. Before, that
  call existed in the module and no screen reached it.
- **Item 6**: `Friends.requests` reads the service's own request list
  (`GET /friends/api/v1/{accountId}/incoming`) and the **Friend requests**
  dialog lists them. The live read answered `200 []`; the path
  `/incomingRequests` answered `404`.
- **Item 7**: every locker slot write now saves the group it read to
  `locker-backup.json` in the app's own files first (`LockerBackup.save`, set up
  in `AppBackend.prepare`). A preset write reads the group once more, for the
  backup. The PUT itself is unchanged: the whole schema goes back, so every
  other slot is kept.

## What still needs Landon

1. **br-inventory (item 2).** The only read in the repository's endpoint notes is
   `GET /fortnite/api/game/v2/br-inventory/account/{accountId}`, and its only
   field is `stash.globalcash`. No screen has a place for it and no meaning for
   that number is proven, so the app does not read it. Showing it as V-Bucks
   would be a wrong number. Tell me what the number is, and where it should go.
2. **A live call for accept and decline (item 6).** The live run proved the
   request list: `GET /friends/api/v1/{accountId}/incoming` answered `200 []`,
   and `/incomingRequests` answered `404`. No request was waiting, so accept
   and decline have not been run. They keep `POST` and `DELETE` on
   `/friends/api/v1/{me}/friends/{friendId}`, the route the friends service
   documents.
3. **A live check on the phone.** The request list was read live on the
   account. The buttons are unit tested, not tried on the device.
4. **The Sprite reads (item 11).** The inventory call needs an EOS Connect
   token with the `MagpieService` feature, the fields `deploymentId`, `domain`,
   `accountId`, `workspace` and `linkMode`, and two query parameters the page
   marks as needed or useful: `moduleFilters` in the form
   `{moduleId}:{itemFilter}` and `includeMetadata=true`. Without that filter the
   call has nothing to return. A request with no token answers 401
   `invalid_token` (`Jwt is missing`, 1014) on every path, so the gateway checks
   the token before the route. No call has been made with a real token yet.
