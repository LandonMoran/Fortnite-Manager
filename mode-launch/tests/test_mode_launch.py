"""Tests for the spoken mode control.

A local fake server answers every request, so this suite makes no Epic calls.
A socket guard fails any lookup that is not localhost.
Run everything with: ``bash run_tests.sh``
"""

from __future__ import annotations

import io
import json
import os
import socket
import stat
import tempfile
import time
import unittest
from contextlib import redirect_stderr, redirect_stdout
from pathlib import Path
from unittest import mock

from modelaunch import cli, modes, speak
from modelaunch.errors import ModeLaunchError, redact
from modelaunch.session import Session, load_session, save_session
from tests import mock_epic

FOLDER = Path(__file__).resolve().parent.parent

# -- the socket guard ----------------------------------------------------
# It records every address the suite looks up, and refuses anything that is
# not this machine. The last test proves the guard works.
NETWORK = {"local": [], "blocked": []}
_REAL_GETADDRINFO = socket.getaddrinfo


def _guarded_getaddrinfo(host, port, *args, **kwargs):
    name = str(host or "")
    if name in ("127.0.0.1", "localhost", "::1"):
        NETWORK["local"].append(f"{name}:{port}")
        return _REAL_GETADDRINFO(host, port, *args, **kwargs)
    NETWORK["blocked"].append(f"{name}:{port}")
    raise OSError(101, f"the test suite may not leave localhost: {name}")


socket.getaddrinfo = _guarded_getaddrinfo

LIST_LINES = [
    "Five modes can be set.",
    "Zero Build solo is confirmed and ready.",
    "Plain Battle Royale is confirmed and ready.",
    "Hype Whale is confirmed and ready.",
    "Mash Squads Legacy is unverified, because we have not run it yet.",
    "Respawn Alt Mini Mobile is unverified, because we have not run it yet.",
]

QUEUED_SENTENCE = "Fortnite will open in Zero Build solo next time you launch it."
NOTIFIED_SENTENCE = ("Fortnite is running, so it was told now to open Zero Build solo; "
                     "restart it if that does not happen.")
CLEAR_SENTENCE = ("Plain Battle Royale is set, so Fortnite will open in plain Battle Royale "
                  "next time you launch it.")
EMPTY_SENTENCE = "Nothing is set, so Fortnite will open the usual way."


def run_cli(argv):
    out, err = io.StringIO(), io.StringIO()
    with redirect_stdout(out), redirect_stderr(err):
        code = cli.main(argv)
    return code, out.getvalue(), err.getvalue()


class ServerCase(unittest.TestCase):
    """Points the tool at the fake server and a throw-away session path."""

    def setUp(self) -> None:
        self.epic = mock_epic.MockEpic().start()
        self.addCleanup(self.epic.stop)
        self.folder = tempfile.TemporaryDirectory()
        self.addCleanup(self.folder.cleanup)
        self.session_path = Path(self.folder.name) / "session.json"
        os.environ["MODE_LAUNCH_HOSTS"] = json.dumps(self.epic.hosts())
        os.environ["MODE_LAUNCH_SESSION"] = str(self.session_path)
        self.addCleanup(self._clear_env)

    def _clear_env(self) -> None:
        for name in ("MODE_LAUNCH_HOSTS", "MODE_LAUNCH_SESSION", "MODE_LAUNCH_MODES"):
            os.environ.pop(name, None)

    def sign_in(self):
        code, out, err = run_cli(["login", "--code", mock_epic.VALID_CODE])
        self.assertEqual(code, 0, err)
        return out, err

    def write_session(self, expires_in: int = 3600,
                      access: str = "eg1~old-access-token-000000") -> None:
        save_session(Session(refresh_token=mock_epic.FRESH_REFRESH,
                             access_token=access,
                             account_id=mock_epic.ACCOUNT_ID,
                             display_name="Owner",
                             expires_at=time.time() + expires_in),
                     self.session_path)


class ListTests(ServerCase):
    def test_list_says_every_mode_one_per_line(self) -> None:
        code, out, err = run_cli(["list"])
        self.assertEqual(code, 0, err)
        self.assertEqual(out.strip().splitlines(), LIST_LINES)

    def test_list_says_unverified_out_loud(self) -> None:
        _, out, _ = run_cli(["list"])
        lines = out.strip().splitlines()
        self.assertEqual(sum("unverified" in line for line in lines), 2)
        self.assertIn("Mash Squads Legacy", out)
        self.assertIn("Respawn Alt Mini Mobile", out)

    def test_list_needs_no_sign_in_and_no_network(self) -> None:
        before = len(NETWORK["local"])
        code, out, err = run_cli(["list"])
        self.assertEqual(code, 0, err)
        self.assertTrue(out.strip())
        self.assertEqual(len(NETWORK["local"]), before)
        self.assertEqual(self.epic.token_requests, [])

    def test_every_list_line_is_one_short_sentence(self) -> None:
        for line in LIST_LINES:
            self.assertLess(speak.words(line), speak.MAX_WORDS, line)
            self.assertTrue(line.endswith("."), line)
            self.assertEqual(line[0], line[0].upper(), line)


class SetTests(ServerCase):
    def test_set_zero_build_says_it_opens_next_launch(self) -> None:
        self.sign_in()
        code, out, err = run_cli(["set", "Zero Build solo"])
        self.assertEqual(code, 0, err)
        self.assertEqual(out.strip(), QUEUED_SENTENCE)
        self.assertEqual(self.epic.pushes, ["playlist_blastberrynobuildsolo"])
        self.assertEqual(self.epic.record["linkCode"], "playlist_blastberrynobuildsolo")

    def test_set_checks_the_code_with_the_links_service_first(self) -> None:
        self.sign_in()
        run_cli(["set", "zero build"])
        links = [path for method, path in self.epic.reads
                 if path.startswith("/links/api/fn/mnemonic/")]
        self.assertEqual(links, ["/links/api/fn/mnemonic/playlist_blastberrynobuildsolo"])
        record_reads = [path for method, path in self.epic.reads
                        if path == "/api/content/v2/launch-data"]
        self.assertEqual(len(record_reads), 1)

    def test_a_running_game_is_told_now_not_next_launch(self) -> None:
        self.sign_in()
        self.epic.launch_status = "notified"
        code, out, err = run_cli(["set", "zero build solo"])
        self.assertEqual(code, 0, err)
        self.assertEqual(out.strip(), NOTIFIED_SENTENCE)
        self.assertNotEqual(out.strip(), QUEUED_SENTENCE)

    def test_an_unverified_mode_says_unverified(self) -> None:
        self.sign_in()
        code, out, err = run_cli(["set", "Respawn Alt Mini Mobile"])
        self.assertEqual(code, 0, err)
        self.assertEqual(out.strip(),
                         "Fortnite will open in Respawn Alt Mini Mobile next time you "
                         "launch it, and this mode is unverified.")
        self.assertEqual(self.epic.pushes, ["playlist_respawn_alt_minimobile"])

    def test_an_unverified_mode_says_unverified_when_the_game_is_running(self) -> None:
        self.sign_in()
        self.epic.launch_status = "notified"
        code, out, err = run_cli(["set", "respawn alt"])
        self.assertIn("unverified", out)
        self.assertIn("running", out)

    def test_an_unknown_name_changes_nothing(self) -> None:
        self.sign_in()
        code, out, err = run_cli(["set", "trios"])
        self.assertEqual(code, 1)
        self.assertIn("There is no mode called trios", err)
        self.assertIn("mode list", err)
        self.assertEqual(self.epic.pushes, [])
        self.assertEqual(self.epic.record, {})
        self.assertFalse(out.strip())

    def test_a_code_the_links_service_rejects_changes_nothing(self) -> None:
        self.sign_in()
        code, out, err = run_cli(["set", "Mash Squads Legacy"])
        self.assertEqual(code, 1)
        self.assertIn("404", err)
        self.assertIn("Nothing was set", err)
        self.assertEqual(self.epic.pushes, [])
        self.assertEqual(self.epic.record, {})
        self.assertFalse(out.strip())

    def test_a_code_of_the_wrong_type_changes_nothing(self) -> None:
        self.sign_in()
        extra = Path(self.folder.name) / "modes.json"
        extra.write_text(json.dumps({"modes": [
            {"name": "A game", "code": "playlist_wrong_type", "status": "unverified"}]}),
            encoding="utf-8")
        os.environ["MODE_LAUNCH_MODES"] = str(extra)
        code, out, err = run_cli(["set", "A game"])
        self.assertEqual(code, 1)
        self.assertIn("ol:game", err)
        self.assertEqual(self.epic.pushes, [])
        self.assertFalse(out.strip())

    def test_set_needs_a_session(self) -> None:
        code, out, err = run_cli(["set", "zero build"])
        self.assertEqual(code, 2)
        self.assertIn("no session", err.lower())
        self.assertEqual(self.epic.pushes, [])
        self.assertFalse(self.session_path.exists())

    def test_a_failed_read_after_the_push_says_the_link_may_be_set(self) -> None:
        self.sign_in()
        self.epic.record_fails = True
        code, out, err = run_cli(["set", "zero build solo"])
        self.assertEqual(code, 1)
        self.assertIn("may be set", out)
        self.assertNotIn("Traceback", out + err)
        self.assertEqual(self.epic.pushes, ["playlist_blastberrynobuildsolo"])


class ClearTests(ServerCase):
    def test_clear_sets_plain_battle_royale(self) -> None:
        self.sign_in()
        run_cli(["set", "zero build"])
        code, out, err = run_cli(["clear"])
        self.assertEqual(code, 0, err)
        self.assertEqual(out.strip(), CLEAR_SENTENCE)
        self.assertEqual(self.epic.pushes[-1], "experience_br")
        self.assertEqual(self.epic.record["linkCode"], "experience_br")

    def test_clear_says_when_the_game_is_running(self) -> None:
        self.sign_in()
        self.epic.launch_status = "notified"
        code, out, err = run_cli(["clear"])
        self.assertEqual(code, 0, err)
        self.assertIn("running", out)
        self.assertIn("Plain Battle Royale", out)
        self.assertEqual(self.epic.pushes, ["experience_br"])

    def test_clear_needs_a_session(self) -> None:
        code, out, err = run_cli(["clear"])
        self.assertEqual(code, 2)
        self.assertIn("no session", err.lower())
        self.assertEqual(self.epic.pushes, [])

    def test_a_failed_read_after_clear_says_the_link_may_be_set(self) -> None:
        self.sign_in()
        self.epic.record_fails = True
        code, out, err = run_cli(["clear"])
        self.assertEqual(code, 1)
        self.assertIn("may be set", out)
        self.assertNotIn("Traceback", out + err)
        self.assertEqual(self.epic.pushes, ["experience_br"])


class StatusTests(ServerCase):
    def test_status_says_nothing_is_set(self) -> None:
        self.sign_in()
        code, out, err = run_cli(["status"])
        self.assertEqual(code, 0, err)
        self.assertEqual(out.strip(), EMPTY_SENTENCE)
        self.assertEqual(self.epic.pushes, [])

    def test_status_says_the_mode_that_was_set(self) -> None:
        self.sign_in()
        run_cli(["set", "zero build"])
        code, out, err = run_cli(["status"])
        self.assertEqual(code, 0, err)
        self.assertEqual(out.strip(), "Zero Build solo is set for your next launch.")

    def test_status_says_a_code_that_is_not_in_the_list(self) -> None:
        self.sign_in()
        self.epic.record = {"$op": "LAUNCH_LINK_CODE", "$ver": 1,
                            "linkCode": "playlist_not_in_list"}
        code, out, err = run_cli(["status"])
        self.assertEqual(code, 0, err)
        self.assertIn("playlist_not_in_list", out)
        self.assertIn("not in your mode list", out)

    def test_status_needs_a_session(self) -> None:
        code, out, err = run_cli(["status"])
        self.assertEqual(code, 2)
        self.assertIn("no session", err.lower())


class SessionTests(ServerCase):
    def test_login_saves_a_private_session_and_prints_no_token(self) -> None:
        out, err = self.sign_in()
        self.assertIn("Signed in as Owner", out)
        self.assertEqual(stat.S_IMODE(self.session_path.stat().st_mode), 0o600)
        session = load_session(self.session_path)
        self.assertEqual(session.refresh_token, mock_epic.ROTATED_REFRESH)
        for token in (mock_epic.FRESH_ACCESS, mock_epic.FRESH_REFRESH,
                      mock_epic.ROTATED_ACCESS, mock_epic.ROTATED_REFRESH):
            self.assertNotIn(token, out + err)

    def test_login_uses_the_proven_request(self) -> None:
        self.sign_in()
        request = self.epic.token_requests[-1]
        self.assertEqual(request["form"]["grant_type"], "authorization_code")
        self.assertEqual(request["form"]["token_type"], "eg1")

    def test_a_bad_code_is_refused_without_leaking_the_token(self) -> None:
        code, out, err = run_cli(["login", "--code", "bad-code"])
        self.assertEqual(code, 1)
        self.assertIn("[redacted]", err)
        self.assertNotIn(mock_epic.FRESH_REFRESH, err)
        self.assertNotIn("eg1~", err)
        self.assertFalse(self.session_path.exists())

    def test_the_access_token_is_refreshed_once_when_old(self) -> None:
        self.write_session(expires_in=60)
        code, out, err = run_cli(["status"])
        self.assertEqual(code, 0, err)
        grants = [request["form"]["grant_type"] for request in self.epic.token_requests]
        self.assertEqual(grants, ["refresh_token"])
        self.assertEqual(out.strip(), EMPTY_SENTENCE)

    def test_the_session_file_is_git_ignored(self) -> None:
        text = (FOLDER / ".gitignore").read_text(encoding="utf-8")
        self.assertIn(".session/", text)

    def test_a_bad_expires_at_is_a_clean_error(self) -> None:
        self.session_path.write_text(json.dumps({
            "refresh_token": "x", "access_token": "x", "account_id": "owner",
            "expires_at": "not-a-number"}), encoding="utf-8")
        code, out, err = run_cli(["status"])
        self.assertEqual(code, 1)
        self.assertIn("damaged", err.lower())
        self.assertNotIn("Traceback", out + err)

    def test_non_object_session_json_is_a_clean_error(self) -> None:
        self.session_path.write_text(json.dumps(["not", "an", "object"]), encoding="utf-8")
        code, out, err = run_cli(["status"])
        self.assertEqual(code, 1)
        self.assertIn("damaged", err.lower())
        self.assertNotIn("Traceback", out + err)

    def test_a_failed_temp_file_is_a_clean_error(self) -> None:
        with mock.patch(
            "modelaunch.session.tempfile.mkstemp",
            side_effect=OSError("No space left on device"),
        ):
            with self.assertRaises(ModeLaunchError) as caught:
                save_session(Session(access_token="x"), self.session_path)
        self.assertIn("cannot be saved", str(caught.exception))
        self.assertFalse(self.session_path.exists())


class ModesTests(unittest.TestCase):
    def test_a_name_and_an_alias_resolve(self) -> None:
        table = modes.load()
        self.assertEqual(modes.resolve("Zero Build solo", table).code,
                         "playlist_blastberrynobuildsolo")
        self.assertEqual(modes.resolve("br", table).code, "experience_br")
        self.assertEqual(modes.resolve("playlist_hypewhale", table).name, "Hype Whale")

    def test_the_confirmed_and_unverified_marks(self) -> None:
        table = modes.load()
        confirmed = {mode.code for mode in table if mode.confirmed}
        self.assertEqual(confirmed, {"playlist_blastberrynobuildsolo",
                                     "experience_br", "playlist_hypewhale"})
        unverified = {mode.code for mode in table if not mode.confirmed}
        self.assertEqual(unverified, {"playlist_mash_squads_legacy",
                                      "playlist_respawn_alt_minimobile"})

    def test_by_code_finds_the_mode_and_misses_cleanly(self) -> None:
        table = modes.load()
        self.assertEqual(modes.by_code("experience_br", table).name, "plain Battle Royale")
        self.assertIsNone(modes.by_code("playlist_nope", table))


class SpeechTests(unittest.TestCase):
    def test_every_sentence_is_short_and_tidy(self) -> None:
        table = modes.load()
        lines = [speak.set_sentence(table[0], "queued"),
                 speak.set_sentence(table[3], "notified"),
                 speak.clear_sentence("queued"),
                 speak.clear_sentence("notified"),
                 speak.status_sentence("", table),
                 speak.status_sentence("experience_br", table),
                 speak.status_sentence("playlist_nope", table)]
        for line in lines:
            self.assertLess(speak.words(line), speak.MAX_WORDS, line)
            self.assertTrue(line.endswith("."), line)

    def test_a_saved_code_that_differs_is_said_out_loud(self) -> None:
        table = modes.load()
        line = speak.set_sentence(table[0], "queued", saved="playlist_hypewhale")
        self.assertIn("playlist_hypewhale", line)
        self.assertIn("may not be set", line)

    def test_redaction_removes_a_token(self) -> None:
        self.assertEqual(redact("got eg1~abcdef123456 back"), "got [redacted] back")
        self.assertNotIn("eg1~", redact('{"access_token": "eg1~abcdef123456"}'))

    def test_readback_failure_sentence_is_short_and_says_may_be_set(self) -> None:
        table = modes.load()
        for mode in table:
            line = speak.readback_failed_sentence(mode.name)
            self.assertIn("may be set", line)
            self.assertLess(speak.words(line), speak.MAX_WORDS, line)
            self.assertTrue(line.endswith("."), line)


class ZZNetworkGuardTests(unittest.TestCase):
    """Runs last: proves that the suite only used this machine."""

    def test_the_suite_never_used_a_network_address(self) -> None:
        self.assertEqual(NETWORK["blocked"], [])
        self.assertGreater(len(NETWORK["local"]), 0)

    def test_the_guard_blocks_the_outside(self) -> None:
        with self.assertRaises(OSError):
            socket.create_connection(("example.com", 443), timeout=1)
        self.assertTrue(NETWORK["blocked"])
        NETWORK["blocked"].clear()


if __name__ == "__main__":
    unittest.main()
