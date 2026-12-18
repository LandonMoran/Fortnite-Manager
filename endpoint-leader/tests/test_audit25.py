"""Focused tests for the Audit 25 fixes in endpoint-leader."""

import json
import sys
import time
import unittest
from pathlib import Path
from unittest import mock

sys.path.insert(0, str(Path(__file__).resolve().parent.parent))

import leader  # noqa: E402


class _TokenSession:
    def __init__(self):
        self.data = {
            "access_token": "test-token",
            "account_id": "account-1",
            "party_id": "party-1",
            "expires_at": time.time() + 3600,
        }
        self.display_name = "Test"

    @property
    def account_id(self):
        return self.data["account_id"]

    def save(self):
        pass


def _leader(account_id="account-1", party_id="party-1"):
    instance = object.__new__(leader.Leader)
    instance.session = _TokenSession()
    instance.session.data["account_id"] = account_id
    instance.session.data["party_id"] = party_id
    return instance


class TokenReplyNumberTest(unittest.TestCase):
    def test_malformed_expiry_values_raise_leader_error(self):
        bad = [None, 10 ** 400, "abc", float("inf"), float("-inf"), float("nan"),
               True, -1, ""]
        for value in bad:
            with self.assertRaises(leader.LeaderError, msg=repr(value)):
                leader._session_from_token(
                    {"access_token": "a", "account_id": "a", "expires_in": value}
                )
            with self.assertRaises(leader.LeaderError, msg=repr(value)):
                leader._session_from_token(
                    {"access_token": "a", "account_id": "a",
                     "refresh_expires_in": value}
                )

    def test_present_null_refresh_expiry_is_refused(self):
        with self.assertRaises(leader.LeaderError):
            leader._session_from_token(
                {"access_token": "a", "account_id": "a",
                 "expires_in": 3600, "refresh_expires_in": None}
            )

    def test_good_and_missing_values_work(self):
        good = leader._session_from_token(
            {"access_token": "a", "account_id": "a", "expires_in": 3600,
             "refresh_expires_in": 86400}
        )
        self.assertIn("expires_at", good)
        self.assertIn("refresh_expires_at", good)
        missing = leader._session_from_token({"access_token": "a", "account_id": "a"})
        self.assertNotIn("refresh_expires_at", missing)


class SessionExpiryTest(unittest.TestCase):
    def test_malformed_session_expiry_raises_leader_error(self):
        for value in (None, "abc", 10 ** 400, float("inf"), float("nan"), 1e300, True):
            instance = _leader()
            instance.session.data["expires_at"] = value
            with self.assertRaises(leader.LeaderError, msg=repr(value)):
                instance.token()

    def test_valid_future_expiry_returns_token(self):
        instance = _leader()
        self.assertEqual(instance.token(), "test-token")


class PresentNullTest(unittest.TestCase):
    def test_present_null_current_is_refused(self):
        instance = _leader()
        with mock.patch.object(leader, "_request", return_value=(200, {"current": None})):
            with self.assertRaises(leader.LeaderError):
                instance.get_my_party()
        with mock.patch.object(leader, "_request", return_value=(200, {})):
            self.assertIsNone(instance.get_my_party())
        with mock.patch.object(leader, "_request", return_value=(200, {"current": []})):
            self.assertIsNone(instance.get_my_party())

    def test_present_null_members_is_refused(self):
        instance = _leader()
        with self.assertRaises(leader.LeaderError):
            instance.my_member({"id": "p", "members": None})
        self.assertIsNone(instance.my_member({"id": "p"}))

    def test_present_null_config_is_not_sent_in_a_party_patch(self):
        instance = _leader()
        instance.get_party = lambda party_id: {"id": "p", "revision": 1, "config": None}
        with mock.patch.object(leader, "_request") as request:
            with self.assertRaises(leader.LeaderError):
                instance.patch_party_meta({"k": "v"})
            request.assert_not_called()

    def _playlist_instance(self, member_meta, party_meta):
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

    def test_present_null_member_or_party_meta_refuses_without_a_write(self):
        valid_member_meta = {
            "Default:MatchmakingInfo_j": json.dumps(
                {"MatchmakingInfo": {"islandSelection": {
                    "island": json.dumps({"LinkId": "old"}),
                    "timestamp": 1,
                    "matchmakingId": "A" * 32,
                }}}
            )
        }
        valid_party_meta = {
            "Default:PartyMatchmakingInfo_j": json.dumps({"PartyMatchmakingInfo": {}})
        }
        for member_meta, party_meta in (
            (None, valid_party_meta),
            ({"Default:MatchmakingInfo_j": None}, valid_party_meta),
            (valid_member_meta, None),
            (valid_member_meta, {"Default:PartyMatchmakingInfo_j": None}),
        ):
            instance = self._playlist_instance(member_meta, party_meta)
            with self.assertRaises(leader.LeaderError):
                instance.set_playlist("playlist_one")
            self.assertEqual(instance.member_writes, [])
            self.assertEqual(instance.party_writes, [])


if __name__ == "__main__":
    unittest.main()
