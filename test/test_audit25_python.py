"""Focused tests for the Audit 25 fixes in mode_experiments."""

import importlib.util
import json
import tempfile
import unittest
from pathlib import Path
from unittest import mock

ROOT = Path(__file__).resolve().parent.parent
SPEC = importlib.util.spec_from_file_location(
    "mode_experiments_audit25", ROOT / "test" / "mode_experiments.py"
)
ME = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(ME)


class PresentNullMetaTest(unittest.TestCase):
    def test_snapshot_refuses_present_null_member_or_party_meta(self):
        session = {"access_token": "t", "account_id": "me"}
        for party, member in (
            ({"id": "p1", "meta": {}, "members": [{"account_id": "me", "meta": None}]},
             {"account_id": "me", "meta": None}),
            ({"id": "p1", "meta": None, "members": [{"account_id": "me", "meta": {}}]},
             {"account_id": "me", "meta": {}}),
        ):
            with tempfile.TemporaryDirectory() as tmp:
                with mock.patch.object(ME, "SAVE", str(Path(tmp) / "originals.json")), \
                        mock.patch.object(ME, "get_party", return_value=party), \
                        mock.patch.object(ME, "my_member", return_value=member), \
                        mock.patch.object(ME, "print_state", lambda *a, **k: None):
                    with self.assertRaises(SystemExit):
                        ME.cmd_snapshot(session)

    def test_party_writes_refuse_present_null_party_meta(self):
        session = {"access_token": "t", "account_id": "me"}
        args = type("Args", (), {"link": "playlist_x", "overwrite": True,
                                 "region": "NA", "live": True})()
        party = {"id": "p1", "revision": 1, "config": {}, "meta": None}
        for handler in (ME.cmd_party_selected, ME.cmd_party_matchmaking):
            with mock.patch.object(ME, "get_party", return_value=party), \
                    mock.patch.object(ME, "print_state", lambda *a, **k: None), \
                    mock.patch.object(ME, "patch") as patch:
                with self.assertRaises(SystemExit):
                    handler(args, session)
                patch.assert_not_called()

    def test_restore_refuses_present_null_party_meta(self):
        save = {
            "party_id": "p1",
            "member_meta": {ME.INFO: "saved-info"},
            "party_meta": {ME.SELECTED: "saved-selected"},
        }
        party = {
            "id": "p1",
            "revision": 5,
            "meta": None,
            "members": [{"account_id": "me", "revision": 2}],
        }
        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp) / "originals.json"
            path.write_text(json.dumps(save), encoding="utf-8")
            with mock.patch.object(ME, "SAVE", str(path)), \
                    mock.patch.object(ME, "get_party", return_value=party), \
                    mock.patch.object(ME, "my_member", return_value=party["members"][0]), \
                    mock.patch.object(ME, "patch") as patch:
                with self.assertRaises(SystemExit):
                    ME.cmd_restore({"access_token": "t", "account_id": "me"}, None)
                patch.assert_not_called()


if __name__ == "__main__":
    unittest.main()
