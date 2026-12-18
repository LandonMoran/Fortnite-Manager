"""Focused tests for the Audit 23 fixes in endpoint-leader."""

import json
import sys
import unittest
import urllib.request
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent.parent))

import leader  # noqa: E402


class RedirectMalformedPortTest(unittest.TestCase):
    def test_malformed_port_refuses_redirect(self):
        handler = leader._SafeRedirectHandler()
        req = urllib.request.Request("https://a.example/x", headers={"Authorization": "Bearer s"})
        self.assertIsNone(
            handler.redirect_request(req, None, 302, "Found", {}, "https://a.example:bad/y")
        )


class SetPlaylistPartyShapeTest(unittest.TestCase):
    def _instance(self, member_meta, party_meta):
        member = {"account_id": "me", "meta": member_meta}
        party = {"id": "party-1", "meta": party_meta}
        instance = object.__new__(leader.Leader)
        session = object.__new__(leader.Session)
        session.data = {"account_id": "me", "party_id": "party-1"}
        instance.session = session
        instance.member_writes = []
        instance.party_writes = []
        instance.check_mnemonic = lambda mnemonic: None
        instance.require_party = lambda: party
        instance.my_member = lambda p: member
        instance.get_party = lambda party_id: party
        instance.print_party = lambda p, title=None: None
        instance.patch_member_meta = lambda u: instance.member_writes.append(u) or party
        instance.patch_party_meta = lambda u: instance.party_writes.append(u) or party
        return instance

    def _valid_member(self):
        return {
            "Default:MatchmakingInfo_j": json.dumps(
                {
                    "MatchmakingInfo": {
                        "islandSelection": {
                            "island": json.dumps({"LinkId": "old"}),
                            "timestamp": 1,
                            "bUsingGracefulUpgrade": True,
                            "matchmakingId": "A" * 32,
                        }
                    }
                }
            )
        }

    def test_malformed_party_meta_refuses_without_a_write(self):
        for party_meta in (
            {"Default:PartyMatchmakingInfo_j": "not json"},
            {"Default:PartyMatchmakingInfo_j": "[]"},
            {"Default:PartyMatchmakingInfo_j": json.dumps({"PartyMatchmakingInfo": "bad"})},
        ):
            instance = self._instance(self._valid_member(), party_meta)
            with self.assertRaises(leader.LeaderError):
                instance.set_playlist("playlist_one")
            self.assertEqual(instance.member_writes, [])
            self.assertEqual(instance.party_writes, [])

    def test_malformed_present_current_island_refuses_without_a_write(self):
        member_meta = {
            "Default:MatchmakingInfo_j": json.dumps(
                {
                    "MatchmakingInfo": {
                        "currentIsland": "bad",
                        "islandSelection": {
                            "island": json.dumps({"LinkId": "old"}),
                            "timestamp": 1,
                            "bUsingGracefulUpgrade": True,
                            "matchmakingId": "A" * 32,
                        },
                    }
                }
            )
        }
        instance = self._instance(
            member_meta,
            {"Default:PartyMatchmakingInfo_j": json.dumps({"PartyMatchmakingInfo": {}})},
        )
        with self.assertRaises(leader.LeaderError):
            instance.set_playlist("playlist_one")
        self.assertEqual(instance.member_writes, [])
        self.assertEqual(instance.party_writes, [])

    def test_absent_values_get_fresh_objects(self):
        instance = self._instance({}, {})
        instance.set_playlist("playlist_one")
        self.assertEqual(len(instance.member_writes), 1)
        self.assertEqual(len(instance.party_writes), 1)


if __name__ == "__main__":
    unittest.main()
