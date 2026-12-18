"""Focused tests for the Audit 23 fix in tools/generate_cosmetic_names.py."""

import importlib.util
import io
import json
import unittest
from pathlib import Path
from unittest import mock

ROOT = Path(__file__).resolve().parent.parent
SPEC = importlib.util.spec_from_file_location(
    "generate_cosmetic_names_audit23", ROOT / "tools" / "generate_cosmetic_names.py"
)
GEN = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(GEN)


class _Reply:
    def __init__(self, data):
        self._body = io.BytesIO(json.dumps(data).encode("utf-8"))

    def __enter__(self):
        return self._body

    def __exit__(self, *exc):
        return False


def _by_url(main_data, tracks_data=None, tracks_error=None):
    """Answer each public source with its own reply."""
    def open_url(url, timeout=0):
        if url == GEN.TRACKS_URL:
            if tracks_error is not None:
                raise tracks_error
            return _Reply(tracks_data if tracks_data is not None else {"data": []})
        return _Reply(main_data)
    return open_url


class ExtraNamesTest(unittest.TestCase):
    def test_extra_names_are_written_when_catalogue_names_are_null_or_tbd(self):
        data = {
            "data": [
                {"id": "DefaultContrail", "name": "null", "type": {"backendValue": "AthenaSkyDiveContrail"}},
                {"id": "LSID_DefaultBG", "name": "null", "type": {"backendValue": "AthenaLoadingScreen"}},
                {"id": "MusicPack_000_Default", "name": "TBD", "type": {"backendValue": "AthenaMusicPack"}},
                {"id": "Placeholder", "name": "null", "type": {"backendValue": "AthenaCharacter"}},
            ]
        }
        with mock.patch.object(GEN.urllib.request, "urlopen", side_effect=_by_url(data)):
            rows = GEN.rows_from_catalogue()
        self.assertEqual("None", rows["athenaskydivecontrail:defaultcontrail"])
        self.assertEqual("Default Loading Screen", rows["athenaloadingscreen:lsid_defaultbg"])
        self.assertEqual("Default Lobby Music", rows["athenamusicpack:musicpack_000_default"])
        self.assertNotIn("athenacharacter:placeholder", rows)

    def test_extra_names_win_over_a_catalogue_placeholder(self):
        data = {"data": [
            {"id": "DefaultContrail", "name": "something else", "type": {"backendValue": "AthenaSkyDiveContrail"}},
        ]}
        with mock.patch.object(GEN.urllib.request, "urlopen", side_effect=_by_url(data)):
            rows = GEN.rows_from_catalogue()
        self.assertEqual("None", rows["athenaskydivecontrail:defaultcontrail"])


class BackendValueTest(unittest.TestCase):
    def test_non_string_backend_value_is_skipped(self):
        data = {
            "data": [
                {"id": "a", "name": "A", "type": {"backendValue": ["AthenaCharacter"]}},
                {"id": "b", "name": "B", "type": {"backendValue": {"x": 1}}},
                {"id": "c", "name": "C", "type": {"backendValue": "AthenaCharacter"}},
            ]
        }
        with mock.patch.object(GEN.urllib.request, "urlopen", side_effect=_by_url(data)):
            rows = GEN.rows_from_catalogue()
        self.assertEqual(rows, {**GEN.EXTRA_NAMES, "athenacharacter:c": "C"})

    def test_control_characters_in_ids_and_names_are_skipped(self):
        data = {"data": [
            {"id": "tab\tid", "name": "Tab Id", "type": {"backendValue": "AthenaCharacter"}},
            {"id": "new\nline", "name": "Newline Id", "type": {"backendValue": "AthenaCharacter"}},
            {"id": "carriage\r", "name": "Carriage Id", "type": {"backendValue": "AthenaCharacter"}},
            {"id": "ok", "name": "Bad\tName", "type": {"backendValue": "AthenaCharacter"}},
            {"id": "ok2", "name": "Bad\nName", "type": {"backendValue": "AthenaCharacter"}},
            {"id": "zero\x00byte", "name": "Zero", "type": {"backendValue": "AthenaCharacter"}},
            {"id": "good", "name": "Good Name", "type": {"backendValue": "AthenaCharacter"}},
        ]}
        with mock.patch.object(GEN.urllib.request, "urlopen", side_effect=_by_url(data)):
            rows = GEN.rows_from_catalogue()
        self.assertEqual(rows, {**GEN.EXTRA_NAMES, "athenacharacter:good": "Good Name"})

    def test_tracks_source_failure_keeps_cosmetic_rows(self):
        data = {"data": [
            {"id": "hero", "name": "Hero", "type": {"backendValue": "AthenaCharacter"}},
        ]}
        with mock.patch.object(
            GEN.urllib.request,
            "urlopen",
            side_effect=_by_url(data, tracks_error=OSError("tracks down")),
        ):
            rows = GEN.rows_from_catalogue()
        self.assertEqual(rows, {**GEN.EXTRA_NAMES, "athenacharacter:hero": "Hero"})

    def test_writer_never_writes_a_control_character_row(self):
        import tempfile
        rows = {"athenacharacter:good": "Good", "athenacharacter:bad": "Bad\tName"}
        with tempfile.TemporaryDirectory() as tmp:
            target = Path(tmp) / "names.txt"
            with mock.patch.object(GEN, "OUT", str(target)):
                GEN.write_atomically(rows)
            text = target.read_text(encoding="utf-8")
        self.assertIn("athenacharacter:good\tGood\n", text)
        self.assertNotIn("Bad\tName", text)


if __name__ == "__main__":
    unittest.main()
