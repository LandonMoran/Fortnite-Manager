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


class BackendValueTest(unittest.TestCase):
    def test_non_string_backend_value_is_skipped(self):
        data = {
            "data": [
                {"id": "a", "name": "A", "type": {"backendValue": ["AthenaCharacter"]}},
                {"id": "b", "name": "B", "type": {"backendValue": {"x": 1}}},
                {"id": "c", "name": "C", "type": {"backendValue": "AthenaCharacter"}},
            ]
        }
        with mock.patch.object(GEN.urllib.request, "urlopen", return_value=_Reply(data)):
            rows = GEN.rows_from_catalogue()
        self.assertEqual(rows, {"athenacharacter:c": "C"})


if __name__ == "__main__":
    unittest.main()
