# What the Fortnite client obeys when the mode is set from outside

Live test, 2026-12-11. Account `0123456789abcdef0123456789abcdef`,
party `0aefa610574d4af3a7584b3cdd533182-60067245-default`.
Tool: `python3 test/mode_experiments.py` (see its docstring).

One member, role `CAPTAIN`, `PackedState.location = PreLobby`. Session from
the file he attached.
Every write below is one PATCH, followed by reads at once, +5 s, +15 s and +45 s.
`python3 test/mode_experiments.py` does this and saves the originals to
`/tmp/mode-experiment-originals.json`.

### What the client writes for itself

Read at 21:44:56, member revision 6:

```
MatchmakingInfo.islandSelection.island = {"LinkId":"experience_br",
  "Session":{"iD":"","joinInfo":{"joinability":"CanNotBeJoinedOrWatched","sessionKey":""}},
  "MatchmakingSettingsV2":{
    "/Fortnite.com/BattleRoyale/Matchmaking:BuildMode":"Zero",
    "/Fortnite.com/BattleRoyale/Matchmaking:TeamSize":"Solo",
    "/Fortnite.com/Matchmaking:Ranked":"Unranked",
    "/Fortnite.com/Matchmaking:SquadFill":"NoFill",
    "/Fortnite.com/Matchmaking:MatchFill":"Public",
    "/Fortnite.com/Matchmaking:Region":"NA"}}
islandSelection.timestamp = 1797025440   matchmakingId = DD586B70431ECA5B73C6C0911E93A979
```

That is the shape this build uses: `LinkId` is `experience_br`, and the mode
lives in namespaced `MatchmakingSettingsV2` keys. `MatchmakingSettingsV1` with
`world`/`privacy`/`regionId` appeared only in the older record. The member also
carries two local mirrors:

```
Default:MatchmakingData1_j -> islandSelection   experience_br ts 1797025440 id DD58...
Default:MatchmakingData2_j -> islandSelection   experience_br ts 1797025440 id 10CC...
```

Each mirror has `groupMemberData` with `iD` equal to its own `matchmakingId`,
`schemaId` 2635005702 / 2897988881 and `barrierBits` 524 / 828. `currentIsland`
is empty (`LinkId ""`, `timestamp 0`) and `PackedState.gameMode` is `None`.

Party meta at the same time has **no** `Default:SelectedIsland_j` and no
`Default:PlaylistData_j`. `Default:PartyMatchmakingInfo_j` is
`playlistName "None"`, `playlistRevision 0`, `regionId ""`.

### The four writes

```
21:46:07  [1] member  MatchmakingInfo only
              LinkId experience_br, BuildMode Build, ts now+2 (1797025567), fresh id
              -> 204, member rev 7. Same value at +0 +5 +15 +45 s.
21:47:21  [2] member  MatchmakingInfo + MatchmakingData1 + MatchmakingData2
              all three: LinkId playlist_forbiddenfruitnobuildbrsolo, ts 1797025641,
              V2 Zero/Solo/NoFill/Public/Unranked/NA, one fresh id in all three
              -> 204, member rev 8. All three slots held at +0 +5 +15 +45 s.
21:48:57  [3] party   add Default:SelectedIsland_j
              {"SelectedIsland":{"linkId":{"mnemonic":"playlist_forbiddenfruitnobuildbrsolo","version":-1}}}
              -> 204, party rev 4. Key held, no member change, 45 s.
21:50:02  [4] party   PartyMatchmakingInfo_j
              playlistName + linkCode playlist_forbiddenfruitnobuildbrsolo,
              playlistRevision 0 -> 1, regionId "NA"
              -> 204, party rev 5.
              +5 s: member rev 8 -> 9 and the CLIENT rewrote its record:
                    LinkId back to experience_br, ts 1797025440,
                    new matchmakingId 6C589126471B7B70B8E18BA7C23B8F44,
                    Data1 back to experience_br / DD586B70...,
                    Data2 experience_br / 6C589126...
```

### What that proves

1. The value in `MatchmakingInfo_j` holds while the party is quiet. It does not
   reach the screen.
2. The client does not use the timestamp rule on itself. Its rewrite at +5 s
   put back **1797025440**, older than our 1797025641, and it kept that.
3. The rewrite starts on a **party-level change**, not on the member write. The
   client then writes its own record from its own memory. The member write, the
   two local mirrors and `currentIsland` are all client-owned fields.
4. Party-level `Default:SelectedIsland_j` and `PartyMatchmakingInfo_j` do not
   move the lobby either. `SelectedIsland_j` is absent from this build's party
   meta and the client ignores the key when it appears.
5. So no write from this machine can change the mode his own client shows. The
   client is the author of its own record. It applies the newest
   `islandSelection` only from **other** members, which is why party bots work
   and a solo party cannot be steered from outside.

Final state after restore: member rev 10, party rev 6, `experience_br` /
`buildMode Zero` / `Solo`, `playlistName "None"`, `SelectedIsland_j` removed.
Nothing left pointing at Blitz.
