"""Unit tests for leader.set_playlist with no network."""

import json
import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent.parent))

import leader  # noqa: E402


class SetPlaylistMatchmakingIdTest(unittest.TestCase):
    def test_every_write_gets_a_fresh_non_blank_matchmaking_id(self):
        old_id = "0123456789ABCDEF0123456789ABCDEF"
        member_meta = {
            "Default:MatchmakingInfo_j": json.dumps({
                "MatchmakingInfo": {
                    "islandSelection": {
                        "island": json.dumps({"LinkId": "old"}),
                        "timestamp": 1,
                        "bUsingGracefulUpgrade": True,
                        "matchmakingId": old_id,
                    }
                }
            })
        }
        member = {"account_id": "me", "meta": member_meta}
        party = {
            "id": "party-1",
            "meta": {"Default:PartyMatchmakingInfo_j": json.dumps({
                "PartyMatchmakingInfo": {"playlistName": "old"}
            })},
        }

        instance = object.__new__(leader.Leader)
        session = object.__new__(leader.Session)
        session.data = {"account_id": "me", "party_id": "party-1"}
        instance.session = session
        updates = []

        instance.check_mnemonic = lambda mnemonic: None
        instance.require_party = lambda: party
        instance.my_member = lambda p: member
        instance.get_party = lambda party_id: party
        instance.print_party = lambda p, title=None: None

        def patch_member_meta(update):
            updates.append(update)
            return party

        instance.patch_member_meta = patch_member_meta
        instance.patch_party_meta = lambda update: party

        instance.set_playlist("playlist_one")
        instance.set_playlist("playlist_two")

        self.assertEqual(len(updates), 2)
        ids = []
        for update in updates:
            record = json.loads(update["Default:MatchmakingInfo_j"])
            matchmaking_id = record["MatchmakingInfo"]["islandSelection"]["matchmakingId"]
            ids.append(matchmaking_id)
        for matchmaking_id in ids:
            self.assertEqual(len(matchmaking_id), 32)
            self.assertEqual(matchmaking_id, matchmaking_id.upper())
            self.assertTrue(all(c in "0123456789ABCDEF" for c in matchmaking_id))
            self.assertNotEqual(matchmaking_id, old_id)
        self.assertNotEqual(ids[0], ids[1])


if __name__ == "__main__":
    unittest.main()
