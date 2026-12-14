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
| 9 | Progress: level, XP, XP left in the level, season wins, quests, Battle Pass with claimed offers | Implemented | `kotlin-core/progress/.../AthenaProgress`, `LevelXp` (the per-season level cost and the one next-level line), `QuestTextApi`, `SeasonPasses`; UI `ProgressViewModel`, `PassesViewModel` |
| 10 | Settings tables: read and write with the Python byte offsets | Implemented | `kotlin-core/settings-core/.../ClientSettings.parseFile` / `SettingsFile.toBytes` (offset walk checked against the Python fixtures); app bridge `data/bridge/SettingsBridge`; UI `SettingsPanels` / `SettingsScreen` |
| 11 | Sprites, Sprite Dust, Gizmos | Implemented | The Sprite module of the Magpie inventory (`GET /api/magpie/v2/deployment/62a9…/domain/FN1/account/:accountId/workspace/default/linkMode/live/inventory?moduleFilters=70329e8f-f377-4a73-90cf-76b7ace87a07%3A*&includeMetadata=true`, EOS token from the PC game client, and an explicit `User-Agent`). `counts` gives one count per Sprite and `Currency_ExtractionPoints` gives the Dust, `entitlementMetadata` gives each `xp` and `ml`, and `metadata` gives `StarterRelic`. Names come from the keyless `GET https://prod.fn-api.cc/v1/sprites`, matched on the inventory key. The tab opens on the season the catalogue marks with `fromPreviousSeason: false` and one control shows every season, grouped under the catalogue's own `released` words, with an unseen key in the last group; both views read the one inventory call. Read only. Gizmos are not read | `kotlin-core/sprites/.../SpriteCall`, `SpriteToken`, `SpriteInventory`, `SpriteCatalog`, `SpriteSeasons`, `SpriteLevels`, `SpriteViews`, `SpritesService`; UI `SpritesViewModel`, `SpritesTab` |

## The Sprite calls: every attempt and its answer

All of these were run on 2026-12-12 with real tokens for account
`0123456789abcdef0123456789abcdef`, deployment `62a9473a2dca46b29ccf17577fcf42d7`.

| Call | Token | Answer |
| --- | --- | --- |
| `POST https://api.epicgames.dev/auth/v1/oauth/token`, `grant_type=external_auth&external_auth_type=epicgames_access_token&deployment_id=62a9…&nonce=…`, Basic PC client `ec684b8c687f479fadea3cb2ad83f5c6` | the Epic sign-in token (`eg1`) | `200`. The reply carries `product_id: prod-fn`, `sandbox_id: fn`, `deployment_id: 62a9473a2dca46b29ccf17577fcf42d7` |
| `GET …/api/magpie/v2/deployment/62a9…/domain/FN1/account/0123…/workspace/default/linkMode/live/inventory?moduleFilters=05b7e211-c684-4622-a9e2-10e6ede94d60%3A*&includeMetadata=true` on `gc.svc.live.fngw.ol.epicgames.com` | the EOS Connect token, `Bearer` | `403`, body exactly `error code: 1010`, no JSON, no tracking id |
| The same Magpie route with no `Authorization` header | none | `401` `errors.com.epicgames.common.oauth.invalid_token`, `Jwt is missing`, `1014`, `originatingService: fn-gateway` |
| `GET …/fortnite/api/game/v2/extractablerelics/05b7e211-c684-4622-a9e2-10e6ede94d60/0/getBackendCatalog/` on `fngw-mcp-gc-livefn.ol.epicgames.com` | `eg1` | `500` `errors.com.epicgames.common.processing_exception`, "a processing exception occurred while we were waiting for you to send us request data" |
| The same for the Gizmo module `8b991104-a282-4fa3-a5ba-3242cec8e739` | `eg1` | `500`, the same sentence |
| `POST` the same catalogue path with body `{}` | `eg1` | `405` `method_not_allowed` |

What these answers say:

- **`1010` is not one of Epic's JSON errors.** Epic's catalogue sends `errorCode`,
  `errorMessage`, `numericErrorCode`, `originatingService` and a tracking id; this
  answer is five plain words with none of them. The same `1010` comes back on
  every path under that host, including paths that do not exist, so the gateway
  refuses the token before the Magpie service reads the route. The token itself
  is good (the first row), so the refusal is about the caller, not the token's
  shape, the query or the account's inventory.
- **The relics route exists and is a `GET`.** A `POST` is refused as the wrong
  method, and a `GET` with no token part of the way answers `1032`. The `500`
  says the service never got the request data it reads, so the next attempt is a
  `GET` that carries a body (`-X GET -d '{}'`), then `?profileId=athena`, then
  the version segments `1` and `2`.
- **The diagnosis was wrong, and is now fixed.** `1010` was not about the
  token. Cloudflare, in front of the gateway, answers a library default
  `User-Agent` such as `Python-urllib/3.13` with `403` and those five plain
  words before Epic ever sees the request. With any normal agent the same call
  answers `200`. The app now sends its own agent, and the game's own agent
  (`EOS-SDK/1.16 Fortnite/...`) as the one fallback. The Sprites tab reads his
  own Sprites: two of them at 13:33 on 2026-12-12, `Water_Variant_Base` and
  `Spitfire_Variation_A`, both at level 1 and not mastered, with 210 Sprite
  Dust.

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
4. **The Sprite reads (item 11) are settled.** The refusal was the `User-Agent`,
   as the section above says. Landon proved the read live on 2026-12-12 at 13:33,
   and the app now makes the same three calls. Two things are still unread:
   Gizmos (module `8b991104-a282-4fa3-a5ba-3242cec8e739` was not proved) and an
   equipped Sprite (his `EquippedVariant` is `None`).
