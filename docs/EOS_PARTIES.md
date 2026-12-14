# EOS Parties: the token, the routes and the reference code

This file is the single source of truth for parties. Token class first, then the
routes, each marked with what proves it. Nothing here was invented: every status
code is either from a live call or from the reference implementation, and the two
are marked apart.

## 0. Reference implementation

The owner's own app, **FA11y**, already does all of this in working Python:
<https://github.com/LandonMoran/FA11y>, commit
`d7b23f1e78f8d5f8ec24a25e15f54521574a1f69` (2026-12-09).

| File | What it is |
| --- | --- |
| `lib/utilities/epic_eos.py` | The EOS party client: token, state, invite, join, leave, kick, promote. Its docstring states that the old `party-service-prod` no longer carries Fortnite's parties and that the game talks to Epic Parties. Accepting an invite or a join request reaches the running game about 1.5 s later. |
| `lib/utilities/epic_chat.py` | Epic text chat: DMs and party chat, with the Ed25519 signing the game requires. See `docs/EPIC_CHAT.md`. |

The Kotlin port keeps that behaviour: the same routes, the same bodies, and the
same 404 and 409 handling. Where the two differ, this file says so.

Evidence marks:

| Mark | Evidence |
| --- | --- |
| **F** | The FA11y source above. The code sends this exact request, and the app works. |
| **L** | Our own live call on the owner's account. Only results are recorded; no token and no account id is stored here except the account id the owner published. |
| **P** | An unauthenticated probe of `api.epicgames.dev`: a real route answers `401`, an invented one `404 errors.com.epicgames.common.not_found`. This proves the route shape only. |
| **S** | Epic's SDK configuration, `https://api.epicgames.dev/sdk/v1/default`. It lists service base URLs and rate limits. |
| **T** | Third-party captures: `xMistt/rebootpy`, `sparkleprog/fortniteendpointsdocumentation`, and strings from the Epic Games Store APK. |

## 1. The token: one class works

The party service at `https://api.epicgames.dev/epic/party/internal/v2` accepts
**one** kind of token. Three were tried on the live session (L):

| # | Token sent as `Authorization: Bearer ...` | Status | What it proves |
| --- | --- | --- | --- |
| 1 | nothing | `401` `1002` | the route needs a token |
| 2 | a random string | `401` `1002` | a bad token looks like no token |
| 3 | Connect product token from `/auth/v1/oauth/token` | `401` `1002` | that family is refused |
| 4 | the app's raw `eg1` Epic token | **`403 errors.com.epicgames.forbidden`** | identity is read, permission is not granted |
| 5 | **EAS token** from `/epic/oauth/v2/token` | **`200`** | **this is the token** |

So the rule is simple: **an EAS token, and only an EAS token.** FA11y does the
same (F).

### 1.1 Get an EAS token (two steps, both proven)

**Step 1 — one exchange code for the account.** Any `eg1` token can ask for one:

```http
GET https://account-public-service-prod03.ol.epicgames.com/account/api/oauth/exchange HTTP/1.1
Authorization: Bearer <eg1 token>
```

`200` reply (L):

```json
{"expiresInSeconds":299,"code":"<one-time code>","creatingClientId":"ec684b8c687f479fadea3cb2ad83f5c6"}
```

The code is single use and lasts 299 seconds.

**Step 2 — trade it for the EAS token:**

```http
POST https://api.epicgames.dev/epic/oauth/v2/token HTTP/1.1
Authorization: Basic <base64(clientId:clientSecret)>
Content-Type: application/x-www-form-urlencoded

grant_type=exchange_code
&exchange_code=<code>
&deployment_id=62a9473a2dca46b29ccf17577fcf42d7
&scope=basic_profile friends_list presence openid
```

`200` reply fields, seen live (L): `scope`, `token_type`, `access_token` (a JWT
with `t: epic_id`), `refresh_token`, `id_token`, `account_id`, `client_id`,
`application_id`, `expires_in`.

**One difference from FA11y.** FA11y sends no `scope` field; our call sends the
four scopes above and answers `200`. Keep ours: it works, and it names what the
app uses. Everything else about the token call is the same.

Both sides reuse the token until `expires_in` minus 120 s. FA11y refreshes by
asking for a new exchange code, never with the refresh token, because a second
refresher would sign the app out (F). Our `EasToken` refreshes with the refresh
token when it has one and asks for a new code when it does not.

The module `kotlin-core/eosparties` holds `EasToken` for both steps.

## 2. The routes

`{base}` is `https://api.epicgames.dev/epic/party/internal/v2`; FA11y builds the
same URLs from `https://api.epicgames.dev/epic/party/internal` plus `/v2/...`.
`{me}` is the Epic account id.

| # | Call | Body | OK codes | Proven by |
| --- | --- | --- | --- | --- |
| 2.1 | `GET /users/{me}` | — | `200`, `404` = no party | **L** `200`; **F** |
| 2.2 | `GET /parties/{partyId}` | — | `200`, `404` = gone | **P** shape; **F** |
| 2.3 | `POST /users/{friendId}/invites/{me}` | `{}` | `200`, `201`, `204`, `409` = already invited | **F** |
| 2.4 | `DELETE /users/{me}/invites/{inviterId}` | — | `200`, `204`, `404` = already gone | **F** |
| 2.5 | `POST /parties/{partyId}/members/{me}/join` | `{"connection":{...},"meta":{}}` | `200`, `201`, `204` | **F** |
| 2.6 | `POST /users/{friendId}/joinRequests/{me}` | `{}` | `200`, `201`, `204`, `409` = already asked | **F** |
| 2.7 | `DELETE /users/{me}/joinRequests/{requesterId}` | — | `200`, `204`, `404` = already gone | **F** |
| 2.8 | `DELETE /parties/{partyId}/members/{accountId}` | — | `200`, `204`, `404` = already gone | **F** |
| 2.9 | `POST /parties/{partyId}/members/{accountId}/promote` | `{}` | `200`, `204` | **F** |
| 2.10 | `POST /parties/{partyId}/members/{me}/keep-alive` | `{}` | `200`, `204` | **P** shape; **T** body; not used by FA11y |

Notes on the codes: a `409` on an invite means an invite is already waiting, and
a `409` on a join request means a request is already waiting. Both are normal
answers, not failures (F). A `404` on a decline, a kick or a leave means the
thing is already gone, also normal (F).

### 2.1 The user record

**`200` seen live (L).** This is the read every action starts from.

```http
GET {base}/users/{me} HTTP/1.1
Authorization: Bearer <EAS token>
Accept: application/json
```

The reply holds `current` (the party, an object or a one-item list), `invites`
(invites to me) and `join_requests` (requests to join me) (F):

```json
{"current":{"id":"5a6fd95269ec4766ae448716a23a2191",
  "party_lead":"<accountId>",
  "chat_conversation_id":"<chat conversation id>",
  "created_at":"2026-12-11T22:48:11.403Z",
  "members":[{"account_id":"<accountId>",
              "connections":[{"id":"<connection id>",
                              "deployment_id":"62a9473a2dca46b29ccf17577fcf42d7",
                              "meta":{"game":"fn"}}]}],
  "config":{"joinability":"INVITE_ONLY"}},
 "invites":[{"party_id":"<partyId>","sent_by":"<inviterId>",
             "sent_at":"...","expires_at":"...","meta":{"inviter_dn":"<name>"}}],
 "join_requests":[{"requester_id":"<id>","requester_dn":"<name>",
                   "sent_at":"...","expires_at":"..."}]}
```

`404` means the player is in no party. It is a normal answer, not an error (F).

FA11y reads an invite's sender from `sent_by`, `inviter_id` or `inviter`, and the
party from `party_id` or `partyId`; a join request's sender from `requester_id`
(F). The Kotlin port reads the same keys.

### 2.2 The party record

`GET {base}/parties/{partyId}` returns the same record under `current` (F), and
`404` when the party is gone, which is what an expired invite looks like (F).

### 2.3 to 2.4 Invite and decline

```http
POST {base}/users/{friendId}/invites/{me} HTTP/1.1
Content-Type: application/json

{}
```

```http
DELETE {base}/users/{me}/invites/{inviterId} HTTP/1.1
```

Accepting a join request is **the invite call**: the player who asked is invited
(F). There is no separate "accept" route.

### 2.5 Join

```http
POST {base}/parties/{partyId}/members/{me}/join HTTP/1.1
Content-Type: application/json

{"connection":{"id":"<my connection id>",
               "deployment_id":"62a9473a2dca46b29ccf17577fcf42d7",
               "meta":{"game":"fn"}},
 "meta":{}}
```

**The connection is the part that matters.** It must be my own running-game
connection: the one whose meta `game` is `fn`, or whose id contains `#sub-eas-`
(F). With that connection the running game follows the party change in about
1.5 s, with no sidebar and no popup (F). Without it the join fails or the game
stays where it is.

FA11y's order when accepting an invite (F):

1. `GET /parties/{partyId}`. `404` means the invite expired.
2. `GET /users/{me}` and take my game connection from my party.
3. If my party has none, `GET /parties/{myPartyId}` and look there.
4. Still none: the game is not running. Say so and stop.
5. If I am in a different party, `DELETE` my membership there (`404` is fine).
6. `POST` the join with the connection.

The Kotlin `AcceptPartyInvite` does exactly these steps, in this order.

### 2.6 to 2.7 Join request and decline

```http
POST {base}/users/{friendId}/joinRequests/{me} HTTP/1.1
Content-Type: application/json

{}
```

`404` means that player is in no party that can be joined (F).

```http
DELETE {base}/users/{me}/joinRequests/{requesterId} HTTP/1.1
```

### 2.8 to 2.9 Leave, kick and promote

```http
DELETE {base}/parties/{partyId}/members/{accountId} HTTP/1.1
POST   {base}/parties/{partyId}/members/{accountId}/promote HTTP/1.1
Content-Type: application/json

{}
```

The service treats a leader removing someone and a member leaving as the same
call; the role check is on the server (F, T). Only the leader can promote (F).

### 2.10 Keep-alive

FA11y does not send it (F). The route exists (P), and the EOS SDK calls it on a
timer (T), so the module keeps it for callers that want to hold a membership the
SDK way. The interval the service expects is unknown.

### 2.11 Routes that do not exist

Each answered `404` to an unauthenticated probe (P):
```
POST   {base}/parties/{partyId}/invites
POST   {base}/parties/{partyId}/invitations/{accountId}
POST   {base}/parties/{partyId}/members/{accountId}/invite
POST   {base}/parties/{partyId}/joinRequests
POST   {base}/parties/{partyId}/applicants/{accountId}
DELETE {base}/parties/{partyId}/invites/{accountId}
POST   {base}/parties/{partyId}/groups/{groupId}/join
POST   {base}/parties/{partyId}/members/{accountId}/connect
GET    {base}/parties/{partyId}/members
GET    {base}/users/{accountId}/invites
GET    {base}/users/{accountId}/joinRequests
```

The last four matter: members, invites and join requests are **fields** in the
two records above, not paths of their own. FA11y reads them there (F).

## 3. Reads to run for our own proof

The live run proved the token and the user record. These add our own `200` for
each read the port uses. `session.json` holds the owner's `eg1` token; the EAS
token comes from 1.1.

```bash
ACCOUNT=0123456789abcdef0123456789abcdef
PARTY=5a6fd95269ec4766ae448716a23a2191
BASE=https://api.epicgames.dev/epic/party/internal/v2
AUTH="Authorization: Bearer $EAS_TOKEN"
```

**A. Party by id.** Members and connections live here.

```bash
curl -sS -i "$BASE/parties/$PARTY" -H "$AUTH" -H "Accept: application/json"
```

**B. User record, full body.** Party, invites and join requests in one answer.

```bash
curl -sS "$BASE/users/$ACCOUNT" -H "$AUTH" -H "Accept: application/json" | python3 -m json.tool
```

Read section 2.1's shape against it: `current.members[].connections`,
`invites[]`, `join_requests[]`.

## 4. The reversible write

One value changes, then changes back, and each step is read back. Nothing else
on the account changes, and no other player is involved.

```bash
# 1. read the current revision
REV=$(curl -sS "$BASE/parties/$PARTY" -H "$AUTH" \
  | python3 -c "import json,sys;d=json.load(sys.stdin)['current'];print(d.get('revision',0))")
echo "revision=$REV"

# 2. set joinability OPEN
curl -sS -i -X PATCH "$BASE/parties/$PARTY" -H "$AUTH" \
  -H "Content-Type: application/json" \
  -d "{\"config\":{\"joinability\":\"OPEN\"},\"revision\":$REV}"

# 3. read back: expect joinability OPEN and revision +1
curl -sS "$BASE/parties/$PARTY" -H "$AUTH" | python3 -m json.tool

# 4. set it back, with the revision from step 3
curl -sS -i -X PATCH "$BASE/parties/$PARTY" -H "$AUTH" \
  -H "Content-Type: application/json" \
  -d "{\"config\":{\"joinability\":\"INVITE_ONLY\"},\"revision\":$REV2}"

# 5. read back: expect INVITE_ONLY again
curl -sS "$BASE/parties/$PARTY" -H "$AUTH" | python3 -m json.tool
```

If step 2 answers `409` or `412`, the revision moved: read again and retry with
the new value. Do not retry with the old one. FA11y does not send this call; it is
our own, and its success code is still unknown.

## 5. Chat and whispers

A Fortnite whisper is not a party call. It runs on Epic's chat service,
`https://api.epicgames.dev/epic/chat/v1/public/_`, and FA11y sends it with an
Ed25519 signature. See `docs/EPIC_CHAT.md` for the paths, the message body and
the signature, ported from `lib/utilities/epic_chat.py`.

## 6. Proven by what

**Proven by our own live calls (L)**

- An **EAS token** is accepted; an `eg1` token gets `403`; a Connect product
  token gets `401`.
- The two-step exchange: one-time code, then `exchange_code` grant with
  `deployment_id` and `scope`.
- `GET /users/{accountId}` answers `200` with `{"current":{...}}`, where
  `config.joinability` is a string and the party has its own id.

**Proven by the FA11y code, which the app runs (F)**

- Every route in 2.1 to 2.9, with the bodies written above.
- The OK codes: `200`, `201`, `204`, and `409` on invite and join request.
- `404` as a normal answer: no party, expired invite, gone invite, gone
  membership, join request to someone in no party.
- The join connection rule (`meta.game == "fn"` or `#sub-eas-` in the id) and the
  six-step accept flow.
- The invite is sent with an empty body and no query string.

**Not proven, or unknown**

- Our own `200` for the party-by-id read, the join, the join request, the
  decline, the kick, the promote and the leave. We have one account, so the
  player-to-player calls stay unexecuted.
- The `PATCH` joinability write (section 4): success code and the exact
  revision behaviour.
- The keep-alive interval.
- What FA11y does not do: create a party, change the config, or send keep-alive.

## 7. Files

- `kotlin-core/eosparties/` — `EasToken` (both token steps), `EosPartyApi` (base
  URL, auth header, status policy, the one user agent), `FetchPartyState` (both
  reads and their 404 rules), `PartyStateParser` (the record shape),
  `AcceptPartyInvite` (the six steps), `InvitePartyMember`, `JoinPartyById`,
  `RequestToJoinParty`, `KickPartyMember`, `PromotePartyMember`,
  `UrlConnectionTransport`.
- `kotlin-core/partysocial/` — the chat port. See `docs/EPIC_CHAT.md`.
- Tests use a fake transport and compare the method, URL, headers and body of
  every call, including the six-step accept flow. No test and no source file
  holds a real token or a real account id.
