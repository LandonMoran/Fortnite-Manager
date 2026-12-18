"""Focused tests for the Audit 25 fixes in mode-launch."""

from __future__ import annotations

import json
import unittest

from modelaunch import party
from modelaunch.errors import ModeLaunchError


class MemberMetaNullTest(unittest.TestCase):
    def test_present_null_member_meta_is_refused(self):
        with self.assertRaises(ModeLaunchError):
            party.decode_matchmaking_info({"account_id": "me", "meta": None})

    def test_missing_member_meta_is_still_empty(self):
        self.assertEqual(party.decode_matchmaking_info({"account_id": "me"}), {})
        self.assertEqual(party.decode_matchmaking_info({}), {})

    def test_member_and_party_paths_agree_on_present_null_meta(self):
        with self.assertRaises(ModeLaunchError):
            party.decode_party_matchmaking_info({"meta": None})
        stored = json.dumps({"MatchmakingInfo": {
            "islandSelection": {
                "island": json.dumps({"LinkId": "playlist_old"}),
                "timestamp": 1,
            }
        }})
        info = party.decode_matchmaking_info({"meta": {party.MEMBER_META_KEY: stored}})
        self.assertEqual(info["islandSelection"]["timestamp"], 1)


if __name__ == "__main__":
    unittest.main()
