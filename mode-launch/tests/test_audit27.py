"""Focused tests for the Audit 27 fixes in mode-launch."""

from __future__ import annotations

import json
import unittest
from unittest import mock

from modelaunch import cli, live, modes, party, speak
from modelaunch.session import load_session
from tests import mock_epic
from tests.test_mode_launch import ServerCase, run_cli

FAKE_ACCOUNT = "0123456789abcdef0123456789abcdef"


class DamagedSessionLoginTest(ServerCase):
    def test_login_replaces_a_damaged_session_file(self) -> None:
        self.session_path.write_text("{not json", encoding="utf-8")
        code, out, err = run_cli(["login", "--code", mock_epic.VALID_CODE])

        self.assertEqual(code, 0, err)
        self.assertIn("Signed in as Owner", out)
        self.assertEqual(load_session(self.session_path).account_id,
                         mock_epic.ACCOUNT_ID)

    def test_status_still_reports_a_damaged_session(self) -> None:
        self.session_path.write_text("{not json", encoding="utf-8")
        code, out, err = run_cli(["status"])

        self.assertEqual(code, 1)
        self.assertIn("damaged", err.lower())


class ReadbackTests(ServerCase):
    def setUp(self) -> None:
        super().setUp()
        self.sign_in()

    def test_set_with_an_empty_readback_is_not_a_match(self) -> None:
        mode = modes.resolve("zero build solo")
        with mock.patch.object(cli.Launcher, "set_mode", return_value={
            "mode": mode, "link_type": "BR:Playlist", "status": "queued", "saved": ""
        }):
            code, out, err = run_cli(["set", "zero build solo"])

        self.assertEqual(code, 1)
        self.assertIn("could not be checked", out)
        self.assertNotIn("will open in", out)

    def test_set_sentence_with_an_empty_readback_does_not_claim_success(self) -> None:
        mode = modes.resolve("zero build solo")
        line = speak.set_sentence(mode, "queued", saved="")

        self.assertIn("could not be checked", line)
        self.assertNotIn("will open in", line)
        self.assertIn("will open in", speak.set_sentence(mode, "queued"))

    def test_clear_with_a_different_saved_code_is_not_a_match(self) -> None:
        with mock.patch.object(cli.Launcher, "clear", return_value={
            "status": "queued", "saved": "playlist_old"
        }):
            code, out, err = run_cli(["clear"])

        self.assertEqual(code, 0, err)
        self.assertIn("playlist_old", out)
        self.assertIn("may not be set", out)
        self.assertNotIn("Plain Battle Royale is set", out)

    def test_clear_with_an_empty_readback_is_not_a_match(self) -> None:
        with mock.patch.object(cli.Launcher, "clear", return_value={
            "status": "queued", "saved": ""
        }):
            code, out, err = run_cli(["clear"])

        self.assertEqual(code, 1)
        self.assertIn("could not be checked", out)
        self.assertNotIn("Plain Battle Royale is set", out)


def _party_row(**extra):
    member = {
        "account_id": FAKE_ACCOUNT,
        "revision": 2,
        "meta": {party.MEMBER_META_KEY: json.dumps({
            "MatchmakingInfo": {
                "islandSelection": {
                    "island": json.dumps({"LinkId": "playlist_old"}),
                    "timestamp": 1,
                }
            }
        })},
    }
    row = {
        "id": "party-1",
        "revision": 5,
        "config": {},
        "members": [member],
    }
    row.update(extra)
    return row


class _LiveLauncher:
    hosts = {"party": "http://127.0.0.1"}

    def __init__(self, party_row) -> None:
        self.calls = []
        self.party_row = party_row
        self.session = type("Session", (), {"account_id": FAKE_ACCOUNT})()

    def call(self, url, method="GET", json_body=None):
        self.calls.append((method, url, json_body))
        return {"current": [self.party_row]}


class LivePrecheckTests(unittest.TestCase):
    def _run(self, party_row):
        launcher = _LiveLauncher(party_row)
        logs = []
        done = live.run_live(launcher, modes.resolve("Zero Build Solo"),
                             log=logs.append)
        return done, launcher

    def _assert_stopped_before_write(self, party_row) -> None:
        done, launcher = self._run(party_row)
        self.assertFalse(done.ok)
        self.assertEqual(done.exit_code, 1)
        self.assertEqual([call[0] for call in launcher.calls], ["GET"])

    def test_malformed_party_meta_stops_before_write_1(self) -> None:
        self._assert_stopped_before_write(
            _party_row(meta={party.PARTY_META_KEY: "{not json"})
        )

    def test_non_numeric_party_revision_stops_before_write_1(self) -> None:
        self._assert_stopped_before_write(_party_row(revision="not-a-number"))

    def test_non_numeric_member_revision_stops_before_write_1(self) -> None:
        row = _party_row()
        row["members"][0]["revision"] = "not-a-number"
        self._assert_stopped_before_write(row)


if __name__ == "__main__":
    unittest.main()
