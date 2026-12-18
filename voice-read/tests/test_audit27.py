"""Focused tests for the Audit 27 fixes in voice-read."""

from __future__ import annotations

import unittest

from tests import mock_epic
from tests.test_voice_read import ServerCase, run_cli
from voiceread.session import load_session


class DamagedSessionLoginTest(ServerCase):
    def test_login_replaces_a_damaged_session_file(self) -> None:
        self.session_path.write_text("{not json", encoding="utf-8")
        code, out, err = run_cli(["login", "--code", mock_epic.VALID_CODE])

        self.assertEqual(code, 0, err)
        self.assertIn("Signed in as Owner", out)
        self.assertEqual(load_session(self.session_path).account_id,
                         mock_epic.ACCOUNT_ID)
        self.assertEqual(load_session(self.session_path).refresh_token,
                         mock_epic.ROTATED_REFRESH)

    def test_friends_still_reports_a_damaged_session(self) -> None:
        self.session_path.write_text("{not json", encoding="utf-8")
        code, out, err = run_cli(["friends"])

        self.assertEqual(code, 1)
        self.assertIn("damaged", err.lower())


if __name__ == "__main__":
    unittest.main()
