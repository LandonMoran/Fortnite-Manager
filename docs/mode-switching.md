# Mode switching

This page explains the live mode list, the launch link and the party reads that
confirm a change.

## Mode list from Epic

The app has no built-in mode list. It builds the list from Epic's links data.

- It reads the Battle Royale experience record and its related record.
- The related record's `ccu_source_links` lists the live playlists.
- Each playlist mnemonic is read for its title, game, play type and team sizes.
- Reload's live map comes from the rotation record and the clock.
- The build version comes from Epic's build list or the last version that
  worked. It is kept for the next read so the app does not ask for a refused
  version again.

If Epic does not answer, the Mode screen shows no mode and offers Try again. It
does not fall back to a typed-in list.

### The nested list

The Mode screen nests rows the way Fortnite does:

1. Battle Royale, Reload or Blitz Royale.
2. For Battle Royale and Reload: Build or Zero Build.
3. Team sizes for that game and play type.
4. If the live links have ranked codes for that game and play type, one
   **Ranked** switch sits above the team sizes. Its state is kept per game, play
   type and team size.

Reload's live map and its time left are shown in the heading. Reload has no map
choice step because Epic rotates the map. Reload has Solo, Duo and Squad rows.
It has no Trio row.

Each Reload row sends the stable mode code from the key of `sub_link_codes` in
Epic's live rotation record, not the map's own playlist code. For example, the
Sunflower map sends `playlist_sunflowernobuildsolo`, not
`playlist_omegaentrustnobuildsolo`. Epic matchmaking refuses the map's own code
with result 103. The switch stays one
`POST /api/content/v2/launch/link/{code}` request with body `{}`.

Every step has a Back row and the phone's back gesture goes up one step.

### Search

A typed name is sent to Epic's island search route. Each hit is then read from
the links service for its title, team size and player count. Search results are
paged. If the search fails, the app says so and shows no made-up result.

## Change flow

Tapping a mode or team row starts the change flow:

1. The app says the target kind and name.
2. For a playlist change, the app asks for Fill from a duo up.
3. It asks for privacy.
4. It sends one launch link for the mode code.
5. It reads the party back and says what Epic kept.

A solo target has no Fill step. A target with no Fill step asks privacy only.
A second tap while a change is in flight is refused.

## The launch link

The app changes the lobby or next launch through Epic's content service:

```text
POST /api/content/v2/launch/link/{linkCode}
Content-Type: application/json

{}
```

Then it reads the record back:

```text
GET /api/content/v2/launch-data
```

The reply status says what happened:

- `queued`: Fortnite was not running. The link waits for the next start.
- `notified`: Fortnite was running and was told to switch.

The launch service needs an Epic token, not an opaque device-key token. The app
trades its saved sign-in for that token in `LaunchToken` before the call.

The party read-back is the proof. After the launch link is sent, the app polls
the party for up to 25 seconds, with a 0.9 second pause between reads. It stops
at once when the party record holds the expected mode code. If the wait runs
out while the last read still has the previous code, no code, or a failed read,
the app says "The mode change is not confirmed yet. Refresh the party to check."
It does not report that case as a failed change. A different mode of the same
family in the final read is still reported as not held. The launch-link request
bytes and endpoints are unchanged.

The app can also change a running client through the launch link. It reports
what Epic holds; it cannot see the game screen.

## One change at a time

`LaunchGuard` allows one launch at a time. A second tap sends nothing. A launch
is not retried after a refusal. After a short quiet time the next tap works.

## Fill and privacy on a change

- Fill is the party key `Default:PreferredPrivacy_s`.
- Privacy is the party joinability (`OPEN`, `INVITE_ONLY`, `CLOSED`) and invite
  permission.
- A Party choice Creative island takes its launch privacy from Fortnite's own
  in-game setting. The app does not write a party privacy key: live test
  2026-12-21 showed that `Default:PreferredPrivacy_s`, `PrivacySettings_j`, the
  full Private party config and the member selection privacy did not make the
  Creative launch use Private. The screen says so and sends only the island
  launch link.
- The app reads the party before a privacy write so it does not overwrite a
  value it did not see.
- Each write reads the party back and speaks the result from that record.

See [Party and social](party-and-social.md) for the party routes.

## Helper tools

The repository also has older Python command-line tools for the same Epic
routes:

- `mode-launch/`: sets the launch link for the next launch or the live lobby.
- `modetest/`: changes your own member selection and sets a launch link.

These tools are not part of the Android app. They have their own tests and
README files.

## Limits

- Epic's links and party services are not a public, stable API. A code, map or
  team size can change or be removed.
- The app has no built-in fallback mode list when Epic does not answer.
- A mode change needs a live party read to confirm. The app never says the game
  screen changed when it only knows what the party record holds.
- A party change affects everyone in the party. The app does not change the
  party of another leader.
