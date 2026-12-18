# Modules and tools

This page lists the Gradle modules, the main app packages and the helper tools
in the repository.

## Gradle modules

The root build includes the Android app and plain Kotlin JVM modules under
`kotlin-core/`. All are built in one Gradle run except `endpoint-kotlin`, which
is its own build.

| Module | Path | What it does |
| --- | --- | --- |
| `app` | `app/` | Android app: Compose screens, view models, session, storage, services and bridges |
| `http` | `kotlin-core/http` | Shared OkHttp client, JSON and time helpers, logging, redaction and token repair |
| `settings-core` | `kotlin-core/settings-core` | Reads and writes Fortnite settings files: byte walk, tables, bindings, controller data, hidden settings and safe save |
| `epic-auth` | `kotlin-core/epic-auth` | Epic sign-in page reader, redirect and code reader, token exchange and raw sign-in HTTP |
| `cloudsync` | `kotlin-core/cloudsync` | Epic cloud storage list, download and upload, with a Python-compatible client |
| `eosparties` | `kotlin-core/eosparties` | Party reads and writes, EOS party calls, friends and party tokens |
| `partysocial` | `kotlin-core/partysocial` | Epic chat, direct messages, message body and Ed25519 signing |
| `presence` | `kotlin-core/presence` | Presence read, presence token and match countdown rules |
| `discovery` | `kotlin-core/discovery` | Links reads, live mode list data and mode search |
| `locker` | `kotlin-core/locker` | Athena profile, loadout group, slots, presets, cosmetic names and Connect token |
| `shop` | `kotlin-core/shop` | Store catalogue, purchase history, buy guard and refund |
| `progress` | `kotlin-core/progress` | Level, XP, passes, rewards, quests and season offer claims |
| `sprites` | `kotlin-core/sprites` | Owned Sprites inventory, catalogue, levels, seasons and text |

### Key classes by module

- **http**: `EpicHttpClient`, `EpicJson`, `EpicTime`, `HttpLog`, `Redactor`,
  `TokenRepair`.
- **settings-core**: `ClientSettings`, `Catalog`, `CatalogData`, `Binds`,
  `BindsTables`, `Gamepad`, `GamepadTables`, `Hidden`, `SafeSave`, `Turning`.
- **epic-auth**: `EpicGamesAuth`, `EpicSigninBackend`, `EpicRedirect`, `Html`,
  `RawHttpClient`, `MiniJson`, `PyJson`, `PyText`.
- **cloudsync**: `FortniteCloudStorage`, `CloudSyncBackend`, `CloudHttp`,
  `EpicGamesAuth`, `JsonValue`, `PyCompat`.
- **eosparties**: `EosPartyApi`, `LegacyPartyRead`, `FetchPartyState`,
  `AcceptPartyInvite`, `InvitePartyMember`, `JoinPartyById`,
  `RequestToJoinParty`, `KickPartyMember`, `PromotePartyMember`, `Friends`,
  `EasToken`, `TokenRoutes`, `PartyState`.
- **partysocial**: `EpicChat`, `Whisper`, `ChatBody`, `ChatApi`, `ChatKey`,
  `Ed25519`, `ChatException`.
- **presence**: `PresenceRest`, `PresenceReader`, `PresenceAuth`,
  `PresenceUpdate`, `Countdown`, `EpicPresence`.
- **discovery**: `BattleRoyaleLinks`, `ModeSearch`, `ModeResult`,
  `DiscoveryHttp`, `Json`. Package: `com.fortnitecloud.discovery`.
- **locker**: `LockerService`, `LockerApi`, `LoadoutGroup`, `LockerSlots`,
  `LockerPresets`, `LockerBackup`, `AthenaProfile`, `CosmeticNames`,
  `ConnectToken`.
- **shop**: `ShopService`, `ShopApi`, `ShopCatalog`, `ShopGuard`,
  `ShopException`.
- **progress**: `AthenaProgress`, `LevelXp`, `Passes`, `PassCatalogue`,
  `SeasonOfferClaim`, `SeasonPassKind`, `SeasonXp`, `QuestList`, `QuestText`,
  `QuestTextStore`, `QuestTransport`, `QuestWatch`, `SpriteCatalog`,
  `SpriteReference`.
- **sprites**: `SpritesService`, `SpriteCall`, `SpriteToken`,
  `SpriteInventory`, `SpriteCatalog`, `SpriteLevels`, `SpriteSeasons`,
  `SpriteViews`, `SpritesText`.

## App packages

| Package or folder | Contents |
| --- | --- |
| `ui/` | One file or group per screen, plus `MainViewModel*` parts and pure text builders |
| `ui/theme/` | Compose colours and type |
| `data/` | App state, repositories, settings, save flow, mode and party helpers, speech and status lines |
| `data/bridge/` | `AuthBridge`, `CloudBridge`, `SettingsBridge`: thin joins from app to modules |
| `data/model/` | `CloudFile`, `FortniteSettings` |
| `data/token/` | `Session`, `SessionKeeper`, `DeviceKeySession`, `EncryptedDeviceKeyStore`, token requests and token store |
| `service/` | `PartyLinkService`, `PartyLinkSession`, `BackupCleanupWorker` |

The cosmetic name map is one committed file:
`kotlin-core/locker/src/main/resources/locker/cosmetic-names.txt`. The app
packages it as an asset and never downloads it at run time.

## Separate builds and helper tools

These are in the repository but are not part of the Android app runtime.

| Path | Language | What it is |
| --- | --- | --- |
| `FortniteCloudSettingsSync.py` | Python | Original upstream desktop settings sync script. Kept for reference. Requirements are in `requirements.txt`. |
| `kotlin-core/fixtures/python-reference/` | Python | FA11y reference for the settings reader/writer and sign-in page. Used to generate and check fixtures. Not built or shipped. |
| `endpoint-kotlin/` | Kotlin | Separate JVM Gradle build with an Epic endpoint library, CLI and mock-server tests. Not used by the app. |
| `mode-launch/` | Python | Spoken launch-link tool. Sets the mode for the next launch or the live lobby. Has its own tests and session file. |
| `modetest/` | Python | `select_island` member-meta tool and `launch_mode` tool, with fake-transport tests. |
| `voice-read/` | Python | Read-only CLI for friends, presence, party, shop and live calendar. |
| `endpoint-leader/` | Python | Leader-side tool for a two-account party test, with a mock server and smoke test. |
| `endpoint-catalog-v2/` | Python + JSON | Canonical endpoint catalogue (1056 entries), new entry files and merge tool. |
| `endpoint-intelligence/` | Python + JSON | First endpoint catalogue (1024 entries), parsers, reports and search page. |
| `test/` | Python | Tests and experiments for cloud download, release signer, mode experiments and audit checks. |
| `kotlin-core/presence/tools/` | Python | Standalone presence probe and its self-test. |
| `tools/generate_cosmetic_names.py` | Python | Reads the public cosmetic catalogue and writes `cosmetic-names.txt`. |
| `tools/check-release-signer.sh` | Shell | Checks the release APK signer before a release is published. |

The generated data the app builds with comes from `kotlin-core/`, `app/` and
the committed cosmetic name file. Fixtures and Python reference code are for
tests only.

See [Build and tests](build-and-tests.md) for commands and
[Endpoints](endpoints.md) for the catalogue details.
