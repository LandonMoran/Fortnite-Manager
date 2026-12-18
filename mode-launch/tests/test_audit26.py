"""Audit 26 item 1: damaged session expiry is refused in mode-launch."""

import json
import tempfile
import unittest
from pathlib import Path

from modelaunch.errors import ModeLaunchError
from modelaunch.session import load_session


class Audit26SessionExpiryTest(unittest.TestCase):
    def _load(self, text):
        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp) / "session.json"
            path.write_text(text, encoding="utf-8")
            return load_session(path)

    def test_huge_and_non_finite_expiry_is_refused(self):
        base = {"access_token": "fake-access", "account_id": "fake-account"}
        huge = json.dumps(base)[:-1] + ', "expires_at": ' + "9" * 400 + "}"
        with self.assertRaises(ModeLaunchError) as caught:
            self._load(huge)
        self.assertIn("damaged", str(caught.exception))
        for value in (float("inf"), float("-inf"), float("nan"), 10 ** 13, "1e400"):
            text = json.dumps({**base, "expires_at": value})
            with self.assertRaises(ModeLaunchError) as caught:
                self._load(text)
            self.assertIn("damaged", str(caught.exception))

    def test_good_future_expiry_is_accepted(self):
        text = json.dumps({
            "access_token": "fake-access",
            "account_id": "fake-account",
            "expires_at": 9999999999,
        })
        self.assertEqual(self._load(text).account_id, "fake-account")


if __name__ == "__main__":
    unittest.main()
