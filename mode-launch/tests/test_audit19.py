"""Focused tests for the Audit 19 fixes in mode-launch."""

from __future__ import annotations

import unittest

from modelaunch import live, party
from modelaunch.errors import ModeLaunchError
from modelaunch.session import Session, session_from_token_reply
from tests.test_live import FAILURE, PartyCase


class MalformedPartyTests(unittest.TestCase):
    def test_a_non_object_member_entry_refuses_the_party(self) -> None:
        with self.assertRaises(ModeLaunchError):
            party.members({"members": [{"account_id": "me"}, 123]})

    def test_malformed_current_entries_are_not_treated_as_no_party(self) -> None:
        for bad in ({"current": [123]}, {"current": [None]}, {"current": [{}]}):
            with self.assertRaises(ModeLaunchError):
                party.current_party(bad)


class MalformedMemberMetaTests(unittest.TestCase):
    def test_present_malformed_mode_info_is_refused_not_replaced(self) -> None:
        for bad in ("{not json", "[]", "123", 123, [], ""):
            member = {"account_id": "me", "revision": 1,
                      "meta": {"Default:MatchmakingInfo_j": bad}}
            with self.assertRaises(ModeLaunchError):
                party.build_matchmaking_info(member, "playlist_test")

    def test_missing_mode_info_still_builds_a_fresh_record(self) -> None:
        member = {"account_id": "me", "revision": 1, "meta": {}}
        built = party.build_matchmaking_info(member, "playlist_test")
        self.assertEqual(set(built), {"MatchmakingInfo"})
        selection = built["MatchmakingInfo"]["islandSelection"]
        self.assertIn('"LinkId":"playlist_test"', selection["island"])


class TokenReplyDisplayNameTests(unittest.TestCase):
    def test_the_real_displayName_field_is_read(self) -> None:
        session = session_from_token_reply(
            {"access_token": "a", "account_id": "id", "displayName": "Shown"},
            now=100,
        )
        self.assertEqual(session.display_name, "Shown")
        self.assertEqual(session.describe(), "Shown")

    def test_display_name_and_previous_values_are_still_read(self) -> None:
        snake = session_from_token_reply(
            {"access_token": "a", "account_id": "id", "display_name": "Old"},
            now=100,
        )
        self.assertEqual(snake.display_name, "Old")
        kept = session_from_token_reply(
            {"access_token": "a", "account_id": "id"},
            previous=Session(display_name="Kept"),
            now=100,
        )
        self.assertEqual(kept.display_name, "Kept")


class MalformedConfigTests(unittest.TestCase):
    def test_a_non_object_party_config_is_never_sent(self) -> None:
        class FakeLauncher:
            hosts = {"party": "http://127.0.0.1"}
            session = Session(account_id="me")

            def __init__(self) -> None:
                self.calls = []

            def call(self, url, method="GET", json_body=None):
                self.calls.append((method, url, json_body))
                return {}

        launcher = FakeLauncher()
        for bad in ("not-a-dict", 5, [1]):
            party_row = {"id": "party-1", "revision": 1, "config": bad}
            with self.assertRaises(ModeLaunchError):
                live._send_party(launcher, "party-1", party_row, "playlist_test")
        self.assertEqual(launcher.calls, [])

    def test_missing_config_still_sends_an_empty_object(self) -> None:
        class FakeLauncher:
            hosts = {"party": "http://127.0.0.1"}
            session = Session(account_id="me")

            def __init__(self) -> None:
                self.calls = []

            def call(self, url, method="GET", json_body=None):
                self.calls.append((method, url, json_body))
                return {}

        launcher = FakeLauncher()
        live._send_party(launcher, "party-1", {"revision": 1}, "playlist_test")
        self.assertEqual(len(launcher.calls), 1)
        self.assertEqual(launcher.calls[0][2]["config"], {})


class LiveMalformedGuardTests(PartyCase):
    def test_malformed_members_are_refused_before_any_write(self) -> None:
        self.party.scenario = "malformed_members"
        done = self.run_live()
        self.assertFalse(done.ok)
        self.assertEqual(done.exit_code, 1)
        self.assertEqual(done.spoken, FAILURE)
        self.assertEqual(self.party.writes(), [])

    def test_malformed_member_meta_is_refused_before_any_write(self) -> None:
        self.party.scenario = "malformed_meta"
        done = self.run_live()
        self.assertFalse(done.ok)
        self.assertEqual(done.exit_code, 1)
        self.assertEqual(done.spoken, FAILURE)
        self.assertEqual(self.party.writes(), [])

    def test_malformed_party_config_is_refused_before_any_write(self) -> None:
        self.party.scenario = "malformed_config"
        done = self.run_live()
        self.assertFalse(done.ok)
        self.assertEqual(done.exit_code, 1)
        self.assertEqual(done.spoken, FAILURE)
        self.assertEqual(self.party.writes(), [])


if __name__ == "__main__":
    unittest.main()
