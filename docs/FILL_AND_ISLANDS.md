# Fill, and island privacy: the call, the value, and what is proved

Written 2026-12-12 for version 1.0.23. The fill call below was proved live on his
own party on 2026-12-12. Where a claim rests on public source code instead of a
live reply, this file says so.

## 1. Fill is not set by the launch link

`GET /links/api/fn/mnemonic/{code}` returns
`metadata.matchmakingV3.Options["/Fortnite.com/Matchmaking:MatchFill"]` with
`ClientAccess: "Read"` and no default. A read-only option cannot be set by
`POST /api/content/v2/launch/link/{code}`, so the link cannot turn fill on or
off.

The same record holds
`/Fortnite.com/BattleRoyale/Matchmaking:TeamSize` with `ClientAccess: "Write"`
and the enum Solo, Duo, Trio, Squad. The app still sends the per-team playlist
code for the team size, because that route is the one proved live; it does not
invent a second team-size write.

## 2. The fill call, proved live

Fill lives on the party, in the party meta key `Default:PreferredPrivacy_s`.
The values are `Fill` and `NoFill`. The app writes it with the same party
`PATCH` and the same revision guard that the privacy write uses:

```http
PATCH https://party-service-prod.ol.epicgames.com/party/api/v1/Fortnite/parties/{partyId}
Authorization: bearer <eg1 token>
Content-Type: application/json
User-Agent: python-requests/2.34.2
Accept: */*
Accept-Encoding: gzip, deflate
Connection: keep-alive

{"revision":<n>,"meta":{"update":{"Default:PreferredPrivacy_s":"NoFill"},"delete":[]}}
```

Proved live on 2026-12-12 on his party
`e5ebb42431c649b68887369cb5b3c3d4-60067245-default`:

| Step | Answer | Read-back |
| --- | --- | --- |
| Party read | `200` | revision 5, one member (him, `CAPTAIN`), `Default:PreferredPrivacy_s` = `Fill` |
| PATCH `NoFill` at revision 5 | `204`, empty body | revision 6, `Default:PreferredPrivacy_s` = `NoFill` |
| PATCH `Fill` at revision 6 | `204`, empty body | revision 7, `Default:PreferredPrivacy_s` = `Fill` |

The party was left on `Fill`, as it was found.

The party read also holds `Default:PrivacySettings_j` (`partyType` `Public`,
`partyInviteRestriction` `AnyMember`), `urn:epic:cfg:invite-perm_s` = `Anyone`,
`urn:epic:cfg:accepting-members_b` = `true`, and
`config.joinability` = `OPEN`. It holds **no** `Default:AthenaSquadFill_b`, and
the app never reads or writes that key.

The read-back is the same party record, read by id. The app speaks only what the
key holds. A missing key is spoken as "the party does not say whether fill is
on"; it is never reported as a change. A stale revision is spoken with Epic's own
reason and code.

## 3. Fill is asked only where it means something

His words: "Fill only means something in duos, trios and squads. A solo match
has no teammates, so the setting is there and does nothing."

| Target | Steps, one tap each |
| --- | --- |
| Playlist, solo | mode, team size, privacy |
| Playlist, duo, trio or squad | mode, team size, fill, privacy |
| Creative island | privacy only |

The kind is said before the controls: `Zero Build, a playlist.` or
`Star Wars Droid Tycoon, a Creative island.` A solo target has no fill question,
no fill PATCH and no word about fill; its state line is `Now: Zero Build, Solo.`

Trio comes from the links data, which lists Solo, Duo, Trio and Squad in the
`TeamSize` option. Battle Royale has one code (`experience_br`) for every team
size, so it offers Trio. Zero Build and Blitz Royale send one code per team size
and the app has no trio code for them, so they keep solo, duo and squad. A
Discover row offers the sizes its own `maxTeamSize` reports. A party of three now
reads as a trio.

## 4. Islands

A Creative island has no fill, and the app does not model one for an island.

An island has two privacy states, and both are the party `joinability` values
already proved on his account:

| He picks | Party `config.joinability` | What TalkBack says |
| --- | --- | --- |
| Island private | `INVITE_ONLY` | Island private: only your party can join. |
| Island public | `OPEN` | Island public: anyone can join your party. |

`CLOSED` is not offered: it is not proved on his account, and the brief asks for
two states only. The write goes through the same `PartyPrivacy.set` that reads the
party, checks he is the leader, sends one PATCH, and reads it back.

An island is started first, with one POST of its code, and the privacy write
follows. The app asks privacy only: it never asks fill on an island.

### The island's team size: what was found

No team size is read from an island's own reply. The island start answers
`200 {"status":"notified"}` and nothing else, as recorded in
`docs/LIVE_MODE_LAUNCHLINK.md`; the reply has no team-size field. The widget and
menu data that lists `TeamSize` (Solo, Duo, Trio, Squad) belongs to a playlist's
links record, not to an island's start reply. The app already skips the links
check for an island, so it holds no team-size record for one. The app therefore
offers no team size for an island and guesses none. A field that is not there is
not invented.

## 5. What he hears, in order

Before any mode change, for a squad target:

> Now: Zero Build, Squad, fill on.

For a solo target, which has no fill step:

> Now: Zero Build, Solo.

After the change, from the party read-back:

> Zero Build, Squad, fill on.

If one part held and another did not:

> Mode and team size held, but fill did not. The party says Zero Build, Squad, fill on.

If the party cannot be read back:

> The change is not confirmed. The party could not be read back.

A second tap while a change is in flight:

> One moment. The last game is still loading.

For a fill change on its own, he hears what the key holds:

> The party kept no fill.

or

> The party kept fill on.

The order is mode, team size, fill, privacy, one tap each; a solo target has no
fill tap, and an island has only its privacy tap. The launch link is sent after
the team-size tap; fill and privacy follow it, each read back. No option name is
ever spoken.
