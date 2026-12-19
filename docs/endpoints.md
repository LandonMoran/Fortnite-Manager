# Epic endpoints and the catalog

The app calls Epic services directly. This page lists the service areas the app
uses and describes the static endpoint catalogue in the repository.

Route templates use `{accountId}`, `{partyId}` and similar names as
placeholders. No real account id, token, key or device id belongs in this
document or in the repository.

## Services used by the app

| Area | Service base | Main calls |
| --- | --- | --- |
| Sign-in | `account-public-service-prod03.ol.epicgames.com` | `/account/api/oauth/token`, `/account/api/oauth/exchange`, `/account/api/oauth/verify`, `/account/api/public/account/{accountId}/deviceAuth`, account name lookup |
| Cloud storage | `fortnite-public-service-prod11.ol.epicgames.com` | List files at `/fortnite/api/cloudstorage/user/{accountId}`, read or write a file at `/fortnite/api/cloudstorage/user/{accountId}/{file}` |
| Game profile | `fortnite-public-service-prod11.ol.epicgames.com` | `/fortnite/api/game/v2/profile/{accountId}/client/{operation}` for profile reads, purchases, refunds and pass claims |
| Shop | `fortnite-public-service-prod11.ol.epicgames.com` | `/fortnite/api/storefront/v2/catalog`, profile operations for purchase history, purchase and refund |
| Party read | `party-service-prod.ol.epicgames.com` | `/party/api/v1/Fortnite/user/{accountId}`, `/party/api/v1/Fortnite/parties/{partyId}`, member and party meta updates |
| EOS party actions | `api.epicgames.dev/epic/party/internal/v2` | User record, party record, invite, decline, join request, join, leave, kick and promote |
| Chat | `api.epicgames.dev/epic/chat/v1/public/_` | Conversations, history and sending |
| Chat key | `publickey-service-live.ecosec.on.epicgames.com` | `/publickey/v2/publickey/` to register the chat signing key |
| Friends | `friends-public-service-prod06.ol.epicgames.com` | `/friends/api/v1/{accountId}/summary`, `/friends/api/v1/{accountId}/incoming`, add and remove friend |
| Presence | `presence-public-service-prod.ol.epicgames.com` | `/presence/api/v1/_/{accountId}/presence?circle=self&circle=friends` |
| Links and mode list | `links-public-service-live.ol.epicgames.com` | `/links/api/fn/mnemonic/{code}` and `/links/api/fn/mnemonic/{code}/related` for the live mode family |
| Mode search | `fngw-svc-gc-livefn.ol.epicgames.com` | `/api/island-search/v1/search?accountId={accountId}` for a typed mode name |
| Launch link | `content-service.bfda.live.use1a.on.epicgames.com` | `/api/content/v2/launch/link/{code}` and `/api/content/v2/launch-data` |
| Locker | `fngw-svc-gc-livefn.ol.epicgames.com` | `/api/locker/v4/{deployment}/account/{accountId}` for the loadout, presets and item pages |
| Locker token | `api.epicgames.dev/auth/v1/oauth/token` | Connect token for the locker |
| Quest text | `prod.fn-api.cc` | `/v1/quests?lang=en` and `/v1/quests/{questId}?lang=en` |
| Pass catalogue | `fnapi.osirion.gg` | `/v1/season-passes`, `/v1/season-passes/battle-pass`, `/v1/season-passes/lego-pass`, `/v1/season-passes/festival-pass` |
| Sprites inventory | `gc.svc.live.fngw.ol.epicgames.com` | `/api/magpie/v2/deployment/{deployment}/domain/FN1/account/{accountId}/workspace/default/linkMode/live/inventory` |
| Sprite catalogue | `prod.fn-api.cc` | `/v1/sprites` (no account or token) |

Notes:

- Some calls return the same data under different hosts. The app uses the host
  that was proved with its own live test and tests that request shape.
- The locker, shop, party, chat, presence and mode list each take a different
  token class. `TokenRoutes` in `kotlin-core/eosparties` is the one map of which
  route mints which token.
- The launch link needs an Epic token, not an opaque device-key token. The app
  trades its saved sign-in for that token in `LaunchToken`.
- The shop catalog reader accepts `metaInfo` as an object (old shape), as a
  list of key/value entries, or as null. The live catalog keeps `itemGrants`
  at the top level. Daily offers come from `BRDailyStorefront` and
  `BRWeeklyStorefront`; this changes only how the reply is read, not any
  request bytes.
- The app never calls Epic from a test. Tests use fake transports or local mock
  servers.

See [Party and social](party-and-social.md) and
[Mode switching](mode-switching.md) for the behaviour behind these calls.

## Endpoint catalog

The repository has two static catalogues. They are research maps built from
public documentation and public client code. No request goes to Epic to build
them.

| File | Entries | What it is |
| --- | --- | --- |
| `endpoint-catalog-v2/endpoint_catalog.json` | 1056 | Canonical catalogue: 1024 from v1 plus 32 new entries |
| `endpoint-intelligence/endpoint_catalog.json` | 1024 | First catalogue and its source parsers |

The v2 catalogue holds 834 HTTP routes, 217 profile operations and 5 socket
routes. Its status values are `tested_works`, `tested_fails`, `blocked_scope`,
`needs_client` and `untested`. Most entries are `untested`: the catalogue is a
map, not a test result.

The v2 files are:

| Path | What it is |
| --- | --- |
| `endpoint-catalog-v2/endpoint_catalog.json` | Canonical generated catalogue |
| `endpoint-catalog-v2/new_endpoints.json` | First 16 new entries |
| `endpoint-catalog-v2/new_endpoints_2.json` | Next 16 new entries |
| `endpoint-catalog-v2/tools/merge_catalog_v2.py` | Merge tool |

Rebuild the v2 catalogue from the v1 catalogue and the two new-entry files:

```bash
git show origin/main:endpoint-intelligence/endpoint_catalog.json > /tmp/v1.json
python3 endpoint-catalog-v2/tools/merge_catalog_v2.py /tmp/v1.json \
  endpoint-catalog-v2/endpoint_catalog.json \
  endpoint-catalog-v2/new_endpoints.json endpoint-catalog-v2/new_endpoints_2.json
```

The v1 catalogue has parsers, reports and a search page under
`endpoint-intelligence/`. See its `README.md`.

The two catalogue workflows, `.github/workflows/endpoint-catalog.yml` and
`.github/workflows/endpoint-catalog-v2.yml`, are manual only. They rebuild and
commit on `main` when started by hand.

Limits:

- The catalogue lists public sources, not live proof. A route in the catalog may
  be wrong, removed or refused.
- The app uses a subset of these routes. A route in the catalogue is not a
  feature of the app.
- Some routes need a game client signature, a scope or an EOS token. The
  catalogue records that in its `auth` and `status` fields.
