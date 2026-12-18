"""Audit 22 tests for mode_experiments and generate_cosmetic_names."""

import importlib.util
import io
import json
import os
import stat
import tempfile
import unittest
import urllib.request
from pathlib import Path
from unittest import mock

ROOT = Path(__file__).resolve().parent.parent


def _load(name, relative):
    spec = importlib.util.spec_from_file_location(name, ROOT / relative)
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


ME = _load("mode_experiments_audit22", "test/mode_experiments.py")
GEN = _load("generate_cosmetic_names_audit22", "tools/generate_cosmetic_names.py")


class ModeExperimentsSaveTest(unittest.TestCase):
    def _snapshot(self, save_path):
        session = {"access_token": "t", "account_id": "me"}
        party = {"id": "p1", "meta": {}, "members": [{"account_id": "me", "meta": {}}]}
        member = party["members"][0]
        with mock.patch.object(ME, "SAVE", str(save_path)), \
                mock.patch.object(ME, "get_party", return_value=party), \
                mock.patch.object(ME, "my_member", return_value=member), \
                mock.patch.object(ME, "print_state", lambda *a, **k: None):
            return ME.cmd_snapshot(session)

    def test_saved_originals_are_private(self):
        with tempfile.TemporaryDirectory() as tmp:
            target = Path(tmp) / "originals.json"
            self._snapshot(target)
            self.assertEqual(stat.S_IMODE(target.stat().st_mode), 0o600)

    def test_a_symlink_is_not_followed(self):
        with tempfile.TemporaryDirectory() as tmp:
            target = Path(tmp) / "real.json"
            target.write_text("keep", encoding="utf-8")
            link = Path(tmp) / "originals.json"
            link.symlink_to(target)
            with self.assertRaises(SystemExit):
                self._snapshot(link)
            self.assertEqual(target.read_text(encoding="utf-8"), "keep")


class ModeExperimentsRedirectTest(unittest.TestCase):
    def _redirect(self, old_url, new_url):
        handler = ME._SafeRedirectHandler()
        req = urllib.request.Request(old_url, headers={"Authorization": "Bearer secret"})
        return handler.redirect_request(req, None, 302, "Found", {}, new_url)

    def test_authorization_is_removed_and_downgrade_refused(self):
        kept = self._redirect("https://a.example/x", "https://a.example/y")
        self.assertTrue(any(k.lower() == "authorization" for k in kept.headers))
        stripped = self._redirect("https://a.example/x", "https://b.example/y")
        self.assertFalse(any(k.lower() == "authorization" for k in stripped.headers))
        self.assertIsNone(self._redirect("https://a.example/x", "http://a.example/y"))


class CosmeticCatalogueTest(unittest.TestCase):
    def test_malformed_items_are_skipped_without_failing(self):
        payload = {
            "data": [
                123,
                None,
                {"id": "one", "type": "bad", "name": "BadType"},
                {"id": "two", "type": {"backendValue": "AthenaCharacter"}},
                {"id": "  ", "type": {"backendValue": "AthenaCharacter"}, "name": "BlankId"},
                {"id": 7, "type": {"backendValue": "AthenaCharacter"}, "name": "NumberId"},
                {
                    "id": "hero",
                    "type": {"backendValue": "AthenaCharacter"},
                    "name": "  Hero  ",
                },
            ]
        }
        raw = io.BytesIO(json.dumps(payload).encode("utf-8"))
        with mock.patch.object(GEN.urllib.request, "urlopen", return_value=raw):
            rows = GEN.rows_from_catalogue()
        self.assertEqual(rows, {**GEN.EXTRA_NAMES, "athenacharacter:hero": "Hero"})


if __name__ == "__main__":
    unittest.main()
