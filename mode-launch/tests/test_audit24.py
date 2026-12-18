"""Focused tests for the Audit 24 fixes in mode-launch."""

from __future__ import annotations

import json
import unittest

from modelaunch import live, party
from modelaunch.errors import ModeLaunchError
from modelaunch.session import session_from_token_reply


class _Launcher:
    hosts = {"party": "http://127.0.0.1"}

    def __init__(self) -> None:
        self.calls = []

    def call(self, url, method="GET", json_body=None):
        self.calls.append((method, url, json_body))
        return {}


class PartyMatchmakingPreserveTest(unittest.TestCase):
    def _send(self, party_row):
        launcher = _Launcher()
        live._send_party(launcher, "party-1", party_row, "playlist_new")
        return launcher

    def test_existing_party_fields_are_kept_and_only_the_link_changes(self):
        existing = {
            "buildId": 7,
            "hotfixVersion": 3,
            "regionId": "EU",
            "playlistName": "playlist_old",
            "playlistRevision": 4,
            "tournamentId": "tourn",
            "eventWindowId": "event",
            "linkCode": "old",
        }
        party_row = {
            "id": "party-1",
            "revision": 1,
            "meta": {party.PARTY_META_KEY: json.dumps({"PartyMatchmakingInfo": existing})},
        }
        launcher = self._send(party_row)
        body = launcher.calls[0][2]
        sent = json.loads(body["meta"]["update"][party.PARTY_META_KEY])
        info = sent["PartyMatchmakingInfo"]
        self.assertEqual(info["linkCode"], "playlist_new")
        for key in ("buildId", "hotfixVersion", "regionId", "playlistName",
                    "playlistRevision", "tournamentId", "eventWindowId"):
            self.assertEqual(info[key], existing[key], key)

    def test_present_malformed_party_info_is_refused_before_any_write(self):
        for bad in ("{not json", "[]", 123, {"PartyMatchmakingInfo": "bad"},
                    {"PartyMatchmakingInfo": None}):
            party_row = {
                "id": "party-1",
                "revision": 1,
                "meta": {party.PARTY_META_KEY: bad},
            }
            launcher = _Launcher()
            with self.assertRaises(ModeLaunchError):
                live._send_party(launcher, "party-1", party_row, "playlist_new")
            self.assertEqual(launcher.calls, [])

        launcher = _Launcher()
        with self.assertRaises(ModeLaunchError):
            live._send_party(launcher, "party-1", {"revision": 1, "meta": None}, "playlist_new")
        self.assertEqual(launcher.calls, [])


class PresentNullShapeTest(unittest.TestCase):
    def test_present_null_current_and_members_are_refused(self):
        with self.assertRaises(ModeLaunchError):
            party.current_party({"current": None})
        self.assertIsNone(party.current_party({}))
        with self.assertRaises(ModeLaunchError):
            party.members({"members": None})
        self.assertEqual(party.members({}), [])

    def test_present_null_party_config_is_refused(self):
        with self.assertRaises(ModeLaunchError):
            live._party_config({"config": None})
        self.assertEqual(live._party_config({}), {})
        self.assertEqual(live._party_config({"config": {"a": 1}}), {"a": 1})


class ExpiresInOverflowTest(unittest.TestCase):
    def test_non_finite_and_overflow_expiry_does_not_raise(self):
        for value in (float("inf"), float("-inf"), float("nan"), 10 ** 400,
                      "Infinity", "1e400", "nan", True):
            session = session_from_token_reply(
                {"access_token": "a", "account_id": "id", "expires_in": value},
                now=100,
            )
            self.assertEqual(session.expires_at, 0.0, repr(value))
        ok = session_from_token_reply(
            {"access_token": "a", "account_id": "id", "expires_in": 3600}, now=100
        )
        self.assertEqual(ok.expires_at, 3700.0)


if __name__ == "__main__":
    unittest.main()
