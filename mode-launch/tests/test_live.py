"""Tests for ``mode live``.

A local fake party server answers every call, so this suite makes no Epic
calls. The existing socket guard in ``test_mode_launch`` records every lookup.
Run everything with: ``bash run_tests.sh``
"""

from __future__ import annotations

import io
import json
import os
import re
import tempfile
import time
import unittest
from contextlib import redirect_stderr, redirect_stdout
from datetime import datetime, timezone
from pathlib import Path
from unittest import mock

from modelaunch import cli, live, modes, party, routes, speak
from modelaunch.errors import ModeError
from modelaunch.launch import Launcher
from modelaunch.live import LiveResult
from modelaunch.session import Session, save_session
from tests import mock_party

NOT_ALONE = "You are not alone in your party, so I will not do this."
SUCCESS = "Fortnite is now on Zero Build solo."
FAILURE = "That did not work; your lobby kept its own mode."
TAKEN_BACK = ("Fortnite took its own mode back after three tries. "
              "That did not work; your lobby kept its own mode.")
MEMBER_META_PATH = (f"/party/api/v1/Fortnite/parties/{mock_party.PARTY_ID}"
                    f"/members/{mock_party.ACCOUNT_ID}/meta")


class Clock:
    """A fake clock, so a poll costs no real time."""

    def __init__(self) -> None:
        self.now_value = 0.0

    def now(self) -> float:
        return self.now_value

    def sleep(self, seconds: float) -> None:
        self.now_value += seconds


def run_cli(argv):
    out, err = io.StringIO(), io.StringIO()
    with redirect_stdout(out), redirect_stderr(err):
        code = cli.main(argv)
    return code, out.getvalue(), err.getvalue()


class PartyCase(unittest.TestCase):
    """Points the tool at the fake party service and a throw-away session."""

    scenario = "success"

    def setUp(self) -> None:
        self.party = mock_party.MockParty(self.scenario).start()
        self.addCleanup(self.party.stop)
        self.folder = tempfile.TemporaryDirectory()
        self.addCleanup(self.folder.cleanup)
        self.session_path = Path(self.folder.name) / "session.json"
        self.log_path = Path(self.folder.name) / "live.log"
        save_session(Session(refresh_token="eg1~mock-refresh-token",
                             access_token=mock_party.ACCESS,
                             account_id=mock_party.ACCOUNT_ID,
                             display_name="Owner",
                             expires_at=time.time() + 3600), self.session_path)
        self.hosts = dict(routes.DEFAULT_HOSTS)
        self.hosts["party"] = self.party.base
        os.environ["MODE_LAUNCH_HOSTS"] = json.dumps({"party": self.party.base})
        os.environ["MODE_LAUNCH_SESSION"] = str(self.session_path)
        os.environ["MODE_LAUNCH_LOG"] = str(self.log_path)
        self.addCleanup(self._clear_env)

    def _clear_env(self) -> None:
        for name in ("MODE_LAUNCH_HOSTS", "MODE_LAUNCH_SESSION",
                     "MODE_LAUNCH_LOG", "MODE_LAUNCH_MODES"):
            os.environ.pop(name, None)

    def launcher(self) -> Launcher:
        return Launcher(session_path=self.session_path, hosts=self.hosts)

    def run_live(self, name: str = "Zero Build Solo", **kwargs) -> LiveResult:
        self.clock = Clock()
        self.log = live.LiveLog(self.log_path)
        return live.run_live(self.launcher(), modes.resolve(name),
                             clock=self.clock.now, sleep=self.clock.sleep,
                             log=self.log, **kwargs)

    def log_text(self) -> str:
        return self.log_path.read_text(encoding="utf-8") if self.log_path.exists() else ""


class LiveSuccessTests(PartyCase):
    def test_the_lobby_takes_the_new_mode(self) -> None:
        done = self.run_live()

        self.assertTrue(done.ok, done.reason)
        self.assertEqual(done.spoken, SUCCESS)
        self.assertEqual(done.exit_code, 0)

        member = self.party.requests.index(next(
            row for row in self.party.requests
            if row["method"] == "PATCH" and row["path"].endswith("/meta")))
        party = self.party.requests.index(next(
            row for row in self.party.requests
            if row["method"] == "PATCH" and "/parties/" in row["path"]
            and not row["path"].endswith("/meta")))
        delete = self.party.requests.index(next(
            row for row in self.party.requests if row["method"] == "DELETE"))
        self.assertLess(member, party)
        self.assertLess(party, delete)

        self.assertEqual(self.party.writes()[2]["method"], "DELETE")
        self.assertEqual(self.party.writes()[2]["path"],
                         f"/party/api/v1/Fortnite/parties/{mock_party.PARTY_ID}"
                         f"/members/{mock_party.ACCOUNT_ID}")
        self.assertEqual(len([row for row in self.party.requests
                              if row["method"] == "DELETE"]), 1)

    def test_the_member_meta_keeps_his_shape_and_gets_the_island_link(self) -> None:
        self.run_live()
        body = self.party.member_writes()[0]["body"]
        self.assertEqual(set(body), {"delete", "revision", "update"})
        self.assertEqual(body["delete"], [])
        self.assertEqual(body["revision"], 2)
        self.assertEqual(set(body["update"]), {"Default:MatchmakingInfo_j"})
        raw = body["update"]["Default:MatchmakingInfo_j"]
        self.assertIsInstance(raw, str)
        info = json.loads(raw)

        self.assertEqual(set(info), {"MatchmakingInfo"})
        record = info["MatchmakingInfo"]
        self.assertNotIn("islandSelection", info)
        selection = record["islandSelection"]
        self.assertIsInstance(selection["island"], str)
        island = json.loads(selection["island"])
        self.assertEqual(island["LinkId"], mock_party.TARGET)
        self.assertEqual(island["MatchmakingSettingsV2"]["Region"], "NAE")
        self.assertEqual(record["readyStatus"], "NotReady")
        self.assertEqual(record["playlistVersion"], -1)
        self.assertNotIn("timestamp", record)
        self.assertNotIn("matchmakingId", record)
        self.assertRegex(selection["matchmakingId"], r"^[0-9A-F]{32}$")
        self.assertIsInstance(selection["timestamp"], int)
        self.assertGreaterEqual(selection["timestamp"], int(time.time()) - 2)

    def test_the_party_meta_gets_his_exact_config(self) -> None:
        self.run_live()
        body = next(row for row in self.party.requests
                    if row["method"] == "PATCH" and "/parties/" in row["path"]
                    and not row["path"].endswith("/meta"))["body"]
        self.assertEqual(set(body), {"config", "revision", "meta"})
        self.assertEqual(body["config"], self.party._party()["config"] | {})
        self.assertEqual(set(body["meta"]), {"update"})
        raw = body["meta"]["update"]["Default:PartyMatchmakingInfo_j"]
        self.assertIsInstance(raw, str)
        info = json.loads(raw)
        self.assertEqual(info["PartyMatchmakingInfo"]["linkCode"], mock_party.TARGET)

    def test_the_race_log_holds_the_timestamp_in_milliseconds(self) -> None:
        self.run_live()
        text = self.log_text()
        self.assertIn("attempt 0:", text)
        self.assertIn(" ms)", text)
        self.assertRegex(text, r"\d{4}-\d\d-\d\dT\d\d:\d\d:\d\d\.\d{3}Z")
        self.assertNotIn(mock_party.ACCESS, text)

    def test_a_stale_revision_is_retried_once(self) -> None:
        self.party.scenario = "stale_once"
        done = self.run_live()
        self.assertTrue(done.ok, done.reason)
        self.assertEqual(len(self.party.member_writes()), 2)
        self.assertIn("409", self.log_text())

    def test_a_poll_error_speaks_one_failure_sentence(self) -> None:
        self.party.scenario = "poll_fails"
        code, out, err = run_cli(["live", "zero build solo"])

        self.assertEqual(code, 1)
        self.assertEqual(out.strip(), FAILURE)
        self.assertNotIn("Traceback", out + err)
        self.assertIn("500", self.log_text())

    def test_a_non_numeric_member_revision_speaks_one_failure_sentence(self) -> None:
        self.party.scenario = "bad_revision"
        code, out, err = run_cli(["live", "zero build solo"])

        self.assertEqual(code, 1)
        self.assertEqual(out.strip(), FAILURE)
        self.assertNotIn("Traceback", out + err)

    def test_a_non_numeric_party_revision_speaks_one_failure_sentence(self) -> None:
        self.party.scenario = "bad_party_revision"
        code, out, err = run_cli(["live", "zero build solo"])

        self.assertEqual(code, 1)
        self.assertEqual(out.strip(), FAILURE)
        self.assertNotIn("Traceback", out + err)


class LiveRetryTests(PartyCase):
    def test_one_second_more_than_the_client_wins(self) -> None:
        self.party.scenario = "rewrite_once"
        done = self.run_live()

        self.assertTrue(done.ok, done.reason)
        self.assertEqual(done.spoken, SUCCESS)
        writes = self.party.member_writes()
        self.assertEqual(len(writes), 2)
        self.assertEqual(writes[1]["body"]["delete"], [])
        retry = json.loads(writes[1]["body"]["update"]["Default:MatchmakingInfo_j"])
        retry_selection = retry["MatchmakingInfo"]["islandSelection"]
        self.assertEqual(retry_selection["timestamp"], mock_party.CLIENT_SECONDS + 1)
        retry_island = json.loads(retry_selection["island"])
        self.assertEqual(retry_island["LinkId"], mock_party.TARGET)
        self.assertIn("MatchmakingSettingsV2", retry_island)
        self.assertRegex(retry_selection["matchmakingId"], r"^[0-9A-F]{32}$")

        text = self.log_text()
        self.assertIn("timestamp=2026-12-11T00:00:05.000Z", text)
        self.assertIn("timestamp=2026-12-11T00:00:06.000Z", text)
        self.assertIn("retry 1:", text)

    def test_three_tries_then_it_says_the_client_took_it_back(self) -> None:
        self.party.scenario = "rewrite_always"
        done = self.run_live()

        self.assertFalse(done.ok)
        self.assertEqual(done.spoken, TAKEN_BACK)
        self.assertEqual(done.exit_code, 1)
        self.assertEqual(len(self.party.member_writes()), 4)

        text = self.log_text()
        self.assertIn("retry 3:", text)
        for when in ("00:00:05.000Z", "00:00:07.000Z", "00:00:09.000Z",
                     "00:00:11.000Z"):
            self.assertIn(f"timestamp=2026-12-11T{when}", text)
        self.assertIn("stop: the client took its own value back after 3 tries", text)

    def test_no_client_timestamp_fails_plainly(self) -> None:
        self.party.scenario = "no_timestamp"
        done = self.run_live()

        self.assertFalse(done.ok)
        self.assertEqual(done.spoken, FAILURE)
        self.assertEqual(done.exit_code, 1)
        self.assertEqual(len(self.party.member_writes()), 1)
        self.assertIn("no usable client timestamp", self.log_text())

    def test_no_rejoin_fails_plainly(self) -> None:
        self.party.scenario = "no_rejoin"
        done = self.run_live(rejoin_timeout=4.0)

        self.assertFalse(done.ok)
        self.assertEqual(done.spoken, FAILURE)
        self.assertEqual(done.exit_code, 1)
        self.assertEqual(len(self.party.writes()), 3)


class LiveRefusalTests(PartyCase):
    def test_a_party_of_two_is_refused_before_any_write(self) -> None:
        self.party.scenario = "two_member"
        done = self.run_live()

        self.assertFalse(done.ok)
        self.assertEqual(done.spoken, NOT_ALONE)
        self.assertEqual(done.exit_code, 2)
        self.assertEqual(self.party.writes(), [])
        self.assertEqual(len(self.party.requests), 1)

    def test_matchmaking_is_refused_before_any_write(self) -> None:
        self.party.scenario = "matchmaking"
        done = self.run_live()

        self.assertFalse(done.ok)
        self.assertEqual(done.exit_code, 2)
        self.assertIn("matchmaking", done.spoken)
        self.assertEqual(self.party.writes(), [])

    def test_a_match_in_progress_is_refused_before_any_write(self) -> None:
        self.party.scenario = "in_match"
        done = self.run_live()

        self.assertFalse(done.ok)
        self.assertEqual(done.exit_code, 2)
        self.assertIn("IN_MATCH", done.spoken)
        self.assertEqual(self.party.writes(), [])

    def test_a_failed_removal_is_not_retried(self) -> None:
        self.party.scenario = "removal_fails"
        done = self.run_live()

        self.assertFalse(done.ok)
        self.assertEqual(done.spoken, FAILURE)
        self.assertEqual(done.exit_code, 1)
        self.assertEqual(len([row for row in self.party.requests
                              if row["method"] == "DELETE"]), 1)
        self.assertIn("member removal: 403", self.log_text())

    def test_the_party_itself_is_never_deleted(self) -> None:
        self.run_live()
        for row in self.party.requests:
            if row["method"] == "DELETE":
                self.assertTrue(row["path"].endswith(
                    f"/members/{mock_party.ACCOUNT_ID}"), row["path"])


class LiveCommandTests(PartyCase):
    def test_live_needs_a_session(self) -> None:
        self.session_path.unlink()
        code, out, err = run_cli(["live", "zero build solo"])

        self.assertEqual(code, 2)
        self.assertIn("no session", err.lower())
        self.assertFalse(out.strip())
        self.assertEqual(self.party.requests, [])

    def test_the_command_says_the_sentence_and_returns_the_code(self) -> None:
        done = LiveResult(ok=True, spoken=SUCCESS, exit_code=0,
                          log_path=str(self.log_path))
        with mock.patch("modelaunch.cli.run_live", return_value=done):
            code, out, err = run_cli(["live", "zero build solo"])

        self.assertEqual(code, 0)
        self.assertEqual(out.strip(), SUCCESS)
        self.assertEqual(err, "")

    def test_a_failed_live_run_points_at_the_race_log(self) -> None:
        done = LiveResult(ok=False, spoken=FAILURE, exit_code=1,
                          reason="the removal failed", log_path=str(self.log_path))
        with mock.patch("modelaunch.cli.run_live", return_value=done):
            code, out, err = run_cli(["live", "zero build solo"])

        self.assertEqual(code, 1)
        self.assertEqual(out.strip(), FAILURE)
        self.assertIn(str(self.log_path), err)

    def test_a_party_of_two_says_the_exact_sentence(self) -> None:
        self.party.scenario = "two_member"
        code, out, err = run_cli(["live", "zero build solo"])

        self.assertEqual(code, 2)
        self.assertEqual(out.strip(), NOT_ALONE)
        self.assertEqual(self.party.writes(), [])


class LivePartyIdTests(PartyCase):
    scenario = "new_party_rewrite"

    def test_a_retry_writes_to_the_party_that_came_back(self) -> None:
        done = self.run_live()

        self.assertTrue(done.ok, done.reason)
        last = self.party.member_writes()[-1]
        self.assertIn("/parties/party-2/members/", last["path"])

    def test_still_ours_is_false_when_the_member_or_link_is_missing(self) -> None:
        class FakeLauncher:
            hosts = dict(routes.DEFAULT_HOSTS)

            def __init__(self, user):
                self.user = user

            def call(self, url, method="GET", json_body=None):
                return self.user

        clock = Clock()
        logs = []
        missing_member = {"current": [{"id": "party-1", "members": []}]}
        kept, _ = live._still_ours(
            FakeLauncher(missing_member), mock_party.ACCOUNT_ID, mock_party.TARGET,
            clock.now, clock.sleep, 0.1, 1, logs.append
        )
        self.assertFalse(kept)

        no_link = {"current": [{"id": "party-1", "members": [{
            "account_id": mock_party.ACCOUNT_ID, "revision": 1, "meta": {}
        }]}]}
        kept, _ = live._still_ours(
            FakeLauncher(no_link), mock_party.ACCOUNT_ID, mock_party.TARGET,
            clock.now, clock.sleep, 0.1, 1, logs.append
        )
        self.assertFalse(kept)

        info = json.dumps({"MatchmakingInfo": {
            "islandSelection": {
                "island": json.dumps({"LinkId": mock_party.TARGET}),
                "timestamp": mock_party.CLIENT_SECONDS,
                "matchmakingId": "A" * 32,
                "bUsingGracefulUpgrade": True,
            }
        }})
        ours = {"current": [{"id": "party-1", "members": [{
            "account_id": mock_party.ACCOUNT_ID, "revision": 1,
            "meta": {"Default:MatchmakingInfo_j": info}
        }]}]}
        kept, _ = live._still_ours(
            FakeLauncher(ours), mock_party.ACCOUNT_ID, mock_party.TARGET,
            clock.now, clock.sleep, 0.1, 1, logs.append
        )
        self.assertTrue(kept)


class LiveNameTests(unittest.TestCase):
    def test_live_uses_the_same_names_as_set(self) -> None:
        table = modes.load()
        self.assertEqual(modes.resolve("zero build solo", table).island_code,
                         mock_party.TARGET)
        self.assertEqual(modes.resolve("playlist_blastberrynobuildsolo", table).code,
                         "playlist_blastberrynobuildsolo")
        self.assertEqual(modes.resolve("playlist_blastberrynobuildsolo", table)
                         .island_code, mock_party.TARGET)

    def test_any_playlist_code_resolves(self) -> None:
        mode = modes.resolve("playlist_something_new")
        self.assertEqual(mode.code, "playlist_something_new")
        self.assertEqual(mode.island_code, "playlist_something_new")

    def test_a_name_that_is_not_a_code_is_still_refused(self) -> None:
        with self.assertRaises(ModeError):
            modes.resolve("ranked reload madness")


class MemberRecordTests(unittest.TestCase):
    def test_the_real_fixture_record_reads_and_writes_the_wrapped_shape(self) -> None:
        fixture = (Path(__file__).resolve().parents[2] / "modetest" / "fixtures" /
                   "member_record.json")
        stored = fixture.read_text(encoding="utf-8")
        member = {
            "account_id": mock_party.ACCOUNT_ID,
            "revision": 7,
            "meta": {"Default:MatchmakingInfo_j": stored},
        }

        self.assertEqual(party.link_id(member), "playlist_defaultsolo")
        self.assertEqual(party.member_timestamp(member), 1796967000)
        info = party.decode_matchmaking_info(member)
        self.assertNotIn("MatchmakingInfo", info)
        self.assertEqual(info["readyStatus"], "NotReady")

        built = party.build_matchmaking_info(
            member,
            "playlist_defaultsquad",
            when=datetime(2026, 12, 11, 0, 0, 6, tzinfo=timezone.utc),
        )
        self.assertEqual(set(built), {"MatchmakingInfo"})
        record = built["MatchmakingInfo"]
        selection = record["islandSelection"]
        self.assertIsInstance(selection["island"], str)
        island = json.loads(selection["island"])
        self.assertEqual(island["LinkId"], "playlist_defaultsquad")
        self.assertEqual(island["MatchmakingSettingsV2"]["Region"], "NAE")
        self.assertEqual(island["MatchmakingSettingsV2"]["TeamSize"], 1)
        self.assertEqual(record["readyStatus"], "NotReady")
        self.assertEqual(record["playlistVersion"], -1)
        self.assertEqual(selection["timestamp"], 1796947206)
        self.assertRegex(selection["matchmakingId"], r"^[0-9A-F]{32}$")
        self.assertTrue(selection["bUsingGracefulUpgrade"])
        self.assertNotIn("timestamp", record)
        self.assertNotIn("matchmakingId", record)


class LiveSpeechTests(unittest.TestCase):
    def test_the_live_sentences_are_short_and_tidy(self) -> None:
        mode = modes.resolve("zero build solo")
        lines = [speak.live_success_sentence(mode),
                 speak.live_failure_sentence(),
                 speak.live_taken_back_sentence(1),
                 speak.live_taken_back_sentence(3),
                 NOT_ALONE]
        for line in lines:
            self.assertLess(speak.words(line), speak.MAX_WORDS, line)
            self.assertTrue(line.endswith("."), line)
            self.assertEqual(line[0], line[0].upper(), line)

    def test_the_exact_sentences(self) -> None:
        self.assertEqual(speak.live_success_sentence(modes.resolve("zero build solo")),
                         SUCCESS)
        self.assertEqual(speak.live_failure_sentence(), FAILURE)


if __name__ == "__main__":
    unittest.main()


class MalformedPartyTests(unittest.TestCase):
    def test_non_list_current_is_a_clean_error(self) -> None:
        from modelaunch import party
        from modelaunch.errors import ModeLaunchError

        for bad in ({"current": "party"}, {"current": {"id": "p"}}, {"current": 5}):
            with self.assertRaises(ModeLaunchError):
                party.current_party(bad)

    def test_non_list_members_is_a_clean_error(self) -> None:
        from modelaunch import party
        from modelaunch.errors import ModeLaunchError

        for bad in ({"members": "me"}, {"members": {"a": 1}}, {"members": 5}):
            with self.assertRaises(ModeLaunchError):
                party.members(bad)
