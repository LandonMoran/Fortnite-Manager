"""Audit 19: session file disk errors are one-line LeaderError messages."""

import io
import sys
import tempfile
import unittest
from contextlib import redirect_stderr, redirect_stdout
from pathlib import Path
from unittest import mock

sys.path.insert(0, str(Path(__file__).resolve().parent.parent))

import leader  # noqa: E402


class SessionStorageErrorTest(unittest.TestCase):
    def test_save_failure_is_one_line_leader_error(self):
        with tempfile.TemporaryDirectory() as tmp:
            blocker = Path(tmp) / "blocker"
            blocker.write_text("not a directory", encoding="utf-8")
            session = leader.Session(
                {"account_id": "abc", "access_token": "secret-token"},
                blocker / "session.json",
            )
            with self.assertRaises(leader.LeaderError) as caught:
                session.save()
            message = str(caught.exception)
            self.assertIn("could not save the session file", message)
            self.assertNotIn("\n", message)
            self.assertNotIn("secret-token", message)

    def test_forget_failure_is_one_line_leader_error(self):
        with tempfile.TemporaryDirectory() as tmp:
            target = Path(tmp) / "session.json"
            target.mkdir()
            session = leader.Session({"account_id": "abc"}, target)
            with self.assertRaises(leader.LeaderError) as caught:
                session.forget()
            message = str(caught.exception)
            self.assertIn("could not delete the session file", message)
            self.assertNotIn("\n", message)

    def test_main_turns_oserror_into_one_clean_error_line(self):
        out, err = io.StringIO(), io.StringIO()
        with mock.patch.object(leader, "run", side_effect=OSError("disk full")):
            with redirect_stdout(out), redirect_stderr(err):
                code = leader.main(["login", "code"])
        self.assertEqual(code, 1)
        text = out.getvalue() + err.getvalue()
        self.assertIn("disk full", text)
        self.assertNotIn("Traceback", text)
        self.assertEqual(len(err.getvalue().strip().splitlines()), 1)


if __name__ == "__main__":
    unittest.main()
