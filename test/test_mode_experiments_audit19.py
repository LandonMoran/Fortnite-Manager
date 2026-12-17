"""Audit 19: restore validates every shape before sending any PATCH."""

import importlib.util
import json
import tempfile
import unittest
from pathlib import Path
from unittest import mock

ROOT = Path(__file__).resolve().parent.parent
SPEC = importlib.util.spec_from_file_location(
    "mode_experiments_audit19", ROOT / "test" / "mode_experiments.py"
)
ME = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(ME)


class RestoreOrderTest(unittest.TestCase):
    def _run_restore(self, save, party, member):
        calls = []
        saved = {"access_token": "t", "account_id": "me"}
        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp) / "originals.json"
            path.write_text(json.dumps(save), encoding="utf-8")
            with mock.patch.object(ME, "SAVE", str(path)), \
                    mock.patch.object(ME, "get_party", return_value=party), \
                    mock.patch.object(ME, "my_member", return_value=member), \
                    mock.patch.object(
                        ME, "patch",
                        side_effect=lambda token, url, body: calls.append((url, body)) or True,
                    ), \
                    mock.patch.object(ME, "watch", lambda *a, **k: None):
                raised = None
                try:
                    ME.cmd_restore(saved, None)
                except SystemExit as exc:
                    raised = exc
        return raised, calls

    def test_malformed_party_meta_aborts_before_member_patch(self):
        save = {
            "party_id": "p1",
            "member_meta": {ME.INFO: "{}"},
            "party_meta": {ME.SELECTED: "old"},
        }
        party = {
            "id": "p1",
            "revision": 5,
            "meta": "not-an-object",
            "members": [{"account_id": "me", "revision": 2}],
        }
        raised, calls = self._run_restore(save, party, party["members"][0])
        self.assertIsNotNone(raised)
        self.assertEqual(calls, [])

    def test_both_bodies_are_built_then_member_then_party_are_sent(self):
        save = {
            "party_id": "p1",
            "member_meta": {ME.INFO: "saved-info", "Other:Key": "ignored"},
            "party_meta": {ME.SELECTED: "saved-selected"},
        }
        party = {
            "id": "p1",
            "revision": 5,
            "meta": {},
            "members": [{"account_id": "me", "revision": 2}],
        }
        raised, calls = self._run_restore(save, party, party["members"][0])
        self.assertIsNone(raised)
        self.assertEqual(len(calls), 2)
        member_url, member_body = calls[0]
        self.assertIn("/parties/p1/members/me/meta", member_url)
        self.assertEqual(member_body["update"], {ME.INFO: "saved-info"})
        party_url, party_body = calls[1]
        self.assertIn("/parties/p1", party_url)
        self.assertEqual(party_body["meta"]["update"], {ME.SELECTED: "saved-selected"})

    def test_malformed_party_config_aborts_before_member_patch(self):
        save = {
            "party_id": "p1",
            "member_meta": {ME.INFO: "saved-info"},
            "party_meta": {ME.SELECTED: "saved-selected"},
        }
        party = {
            "id": "p1",
            "revision": 5,
            "config": "bad",
            "meta": {},
            "members": [{"account_id": "me", "revision": 2}],
        }
        raised, calls = self._run_restore(save, party, party["members"][0])
        self.assertIsNotNone(raised)
        self.assertEqual(calls, [])

    def test_party_patches_include_the_party_config(self):
        config = {"joinability": "OPEN"}
        party = {
            "id": "p1",
            "revision": 5,
            "config": config,
            "meta": {ME.PMI: json.dumps({"PartyMatchmakingInfo": {
                "playlistName": None, "playlistRevision": 0}} )},
        }
        session = {"access_token": "t", "account_id": "me"}
        calls = []
        args = type("Args", (), {"link": "playlist_x", "overwrite": False,
                                 "region": "NA", "live": True})()
        with mock.patch.object(ME, "get_party", return_value=party), \
                mock.patch.object(ME, "print_state", lambda *a, **k: None), \
                mock.patch.object(ME, "watch", lambda *a, **k: None), \
                mock.patch.object(ME, "patch",
                                  side_effect=lambda token, url, body: calls.append((url, body)) or True):
            ME.cmd_party_selected(args, session)
            ME.cmd_party_matchmaking(args, session)
        self.assertEqual(len(calls), 2)
        for _, body in calls:
            self.assertEqual(body["config"], config)

    def test_no_party_patch_when_party_meta_already_matches(self):
        save = {
            "party_id": "p1",
            "member_meta": {ME.INFO: "saved-info"},
            "party_meta": {},
        }
        party = {
            "id": "p1",
            "revision": 5,
            "meta": {},
            "members": [{"account_id": "me", "revision": 2}],
        }
        raised, calls = self._run_restore(save, party, party["members"][0])
        self.assertIsNone(raised)
        self.assertEqual(len(calls), 1)


if __name__ == "__main__":
    unittest.main()
