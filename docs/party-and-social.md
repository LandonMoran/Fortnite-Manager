# Party and social

This page covers the Party tab, the party link service, fill, privacy, friends,
chat and presence.

## Party read

The app reads your live party from Epic's game-facing party service
(`party-service-prod.ol.epicgames.com`). It uses the Epic sign-in token for
this read. This is the same record that answers your real game party.

The read gives the party id, revision, leader, members, playlist, fill,
joinability and invite permission. The app shows only what the record holds.
A failed read says what failed. It is never shown as an empty party.

Party actions use the EOS party service (`api.epicgames.dev/epic/party/internal/v2`)
with an EOS token from the party token route:

- read the user record and party record;
- invite a friend to your party;
- decline an invite;
- accept an invite or join a party;
- ask to join a friend's party;
- accept or decline a join request;
- leave, kick a member or promote a member.

The accept flow needs your running game connection. It reads the party, finds
your Fortnite connection, leaves your old party if needed, and joins with that
connection. If the game is not running, the app says so and stops.

The app does not create a new party and does not hold an XMPP socket. Epic can
drop a party that stops answering the game connection.

## Fill

Fill lives in the party meta key `Default:PreferredPrivacy_s` as `Fill` or
`NoFill`.

A Party choice Creative island does not use this key for its launch privacy.
Live test 2026-12-21: Fortnite launched the selected island with
`MatchmakingSettingsV1.privacy = Fill` while the party held
`Default:PreferredPrivacy_s = Private`, `Default:PrivacySettings_j` Private and
the full Private config. Fortnite rewrote `PreferredPrivacy_s` and
`PrivacySettings_j` back to Fill and Public after a launch. Joinability stayed
as written but did not change the island privacy. A write to the member
selection privacy was overwritten at launch too. The Creative screen therefore
sends no party privacy write and says that Fortnite's in-game setting controls
the island privacy.

- The **Fill** switch on Home reads this key from the live party.
- A fill write sends one party PATCH with the party revision and reads the
  party back. A stale revision is retried once.
- Fill is hidden in Solo. It is asked only for a duo, trio or squad, where it
  means something.
- A missing key is said as not known. It is never shown as a change.

## Privacy and invite permission

The Party tab shows **Who can join your party** and **Who can invite**.

| Choice | Party value |
| --- | --- |
| Anyone can join | `OPEN` |
| Invite only | `INVITE_ONLY` |
| Closed | `CLOSED` |

Invite permission can be anyone, any member or the leader.

Privacy writes need a current party read. The app checks that you are the leader,
sends one party PATCH with the revision, and reads the party back. It does not
write an invite permission it did not read first. Each change says what Epic
kept.

## Party link service

`PartyLinkService` is a foreground service. Its notification shows the last real
connection result.

- The heartbeat is 15 seconds while the screen is on and 60 seconds while it is
  off.
- After a failure the wait grows.
- Each read updates the connection line, the Party tab party snapshot, the log
  and the notification.
- The service stops on sign-out, when the party link switch is off, or when
  there is no saved sign-in.
- Android 15 can stop a dataSync service after its time limit. The app handles
  that timeout and says one plain line.

The **Party link** switch is on the Party tab and in App settings. Turn it off to
stop the service and remove the notification.

## Party watch

While the app is resumed, the Party tab can watch the party and announce changes
once: a player joins, leaves, becomes leader or gets ready. The app pauses the
watch when it goes to the background. The setting is in App settings.

## Friends and requests

The Party tab has the friends list, party invitations, friend requests, invite
and **Ask to join**.

- Friend names come from the account service when the friends reply has no name.
- Friend requests are read from the incoming route. You can accept or decline a
  request.
- A friend with no direct conversation yet gets an empty chat. The first message
  uses the whisper route.

Friends routes are under `friends-public-service-prod06.ol.epicgames.com`.

## Chat

Epic text chat runs at `api.epicgames.dev/epic/chat/v1/public/_`.

- The Party tab reads conversations, party chat and direct messages.
- A message body is base64 of Epic's JSON shape, in fixed key order.
- Sending signs the base64 body with an Ed25519 key. The public key is registered
  with Epic's public key service and the signature goes in the message metadata.
- The key is kept until a week before its registration expires, then renewed.
- Reads are cached for 5 seconds. A `429` waits for Epic's `Retry-After` and
  serves the last answer meanwhile.
- The app reads history and sends messages. It does not use push events, does
  not maintain unread counters and does not edit or delete messages.

The chat signing key is cleared on sign-out and on **Forget this device**.

## Presence and countdown

Presence is read at `presence-public-service-prod.ol.epicgames.com`. The app
uses its own presence token from the `egs-desktop-mac` exchange and reads only
the `self` circle.

The reading gives the players-left count (`Event_PlayersAlive`), the playlist
and whether you are in a match. A missing count is said as no number, not as
zero.

- **Players left** is shown in the Party tab.
- Presence polls only while the app is resumed and the screen is on.
- The countdown speech says fixed counts once per match. It is on by default in
  Settings.
- Presence does not read last-online time and does not read friends' numbers for
  your count.

## Logging and safety

Every call and failure can write one session log line with the step, status and
Epic error code. Tokens, device keys and account ids are removed. No test or
source file holds a real token or a real account id.

The main source files are in `kotlin-core/eosparties`,
`kotlin-core/partysocial`, `kotlin-core/presence` and
`app/src/main/java/com/fortnitecloudsync/service`.
