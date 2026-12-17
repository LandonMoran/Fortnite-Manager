"""Tests for the read-only voice helper.

A local fake server answers every request, so this suite makes no Epic calls.
Run everything with: ``bash run_tests.sh``
"""

from __future__ import annotations

import base64
import io
import json
import os
import stat
import tempfile
import time
import unittest
from contextlib import redirect_stderr, redirect_stdout
from datetime import datetime, timezone
from pathlib import Path
from unittest import mock

from tests import mock_epic
from voiceread import auth, cli, parse, speak
from voiceread.errors import VoiceReadError, redact
from voiceread.session import Session, load_session, save_session

FIXTURES = Path(__file__).resolve().parent / "fixtures"
FOLDER = Path(__file__).resolve().parent.parent

FRIENDS_SENTENCE = "You have four friends and two favourites: Sam and Alex."
PRESENCE_SENTENCE = ("Three friends online: Sam is in a lobby, Jordan is in the menu "
                     "and Alex is in a match.")
PARTY_SENTENCE = "Your party has 2 of 16 members and is invite only; Sam is ready."
SHOP_SENTENCE = "The item shop has four items and refreshes in three hours."
LIVE_SENTENCE = "Two things are live: Winterfest and Winterfest Challenges."


def fixture(name: str):
    return json.loads((FIXTURES / name).read_text(encoding="utf-8"))


def named(rows):
    for row in rows:
        row["name"] = mock_epic.NAMES.get(row["account_id"], "a friend")
    return rows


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
        os.environ["VOICE_READ_HOSTS"] = json.dumps(self.epic.hosts())
        os.environ["VOICE_READ_SESSION"] = str(self.session_path)
        self.addCleanup(self._clear_env)

    def _clear_env(self) -> None:
        os.environ.pop("VOICE_READ_HOSTS", None)
        os.environ.pop("VOICE_READ_SESSION", None)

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


class LoginTests(ServerCase):
    def test_login_saves_a_private_session(self) -> None:
        out, err = self.sign_in()
        self.assertIn("Signed in as Owner", out)
        self.assertTrue(self.session_path.exists())
        self.assertEqual(stat.S_IMODE(self.session_path.stat().st_mode), 0o600)
        session = load_session(self.session_path)
        self.assertEqual(session.refresh_token, mock_epic.ROTATED_REFRESH)
        self.assertTrue(session.access_token)
        self.assertEqual(session.account_id, mock_epic.ACCOUNT_ID)
        for token in (mock_epic.FRESH_ACCESS, mock_epic.FRESH_REFRESH,
                      mock_epic.ROTATED_ACCESS, mock_epic.ROTATED_REFRESH):
            self.assertNotIn(token, out + err)

    def test_login_uses_the_proven_request(self) -> None:
        self.sign_in()
        request = self.epic.token_requests[-1]
        self.assertEqual(request["form"]["grant_type"], "authorization_code")
        self.assertEqual(request["form"]["token_type"], "eg1")
        self.assertEqual(request["form"]["code"], mock_epic.VALID_CODE)
        encoded = request["authorization"].split()[-1]
        self.assertEqual(base64.b64decode(encoded).decode("utf-8"),
                         f"{auth.CLIENT_ID}:{auth.CLIENT_SECRET}")

    def test_the_sign_in_address_uses_the_client_id(self) -> None:
        address = auth.sign_in_url()
        self.assertTrue(address.startswith("https://www.epicgames.com/id/login?redirectUrl="))
        self.assertIn(auth.CLIENT_ID, address)

    def test_a_bad_code_is_refused_without_leaking_the_token(self) -> None:
        code, out, err = run_cli(["login", "--code", "bad-code"])
        self.assertEqual(code, 1)
        self.assertIn("[redacted]", err)
        self.assertNotIn(mock_epic.FRESH_REFRESH, err)
        self.assertNotIn("eg1~", err)
        self.assertFalse(self.session_path.exists())

    def test_login_without_a_code_explains_the_next_step(self) -> None:
        code, out, err = run_cli(["login"])
        self.assertEqual(code, 2)
        self.assertIn("python3 -m voiceread.main login --code CODE", out)


class RefreshTests(ServerCase):
    def test_refresh_two_minutes_before_the_access_token_ends(self) -> None:
        self.write_session(expires_in=60)
        code, out, err = run_cli(["friends"])
        self.assertEqual(code, 0, err)
        grants = [request["form"]["grant_type"] for request in self.epic.token_requests]
        self.assertEqual(grants, ["refresh_token"])
        self.assertEqual(out.strip(), FRIENDS_SENTENCE)
        session = load_session(self.session_path)
        self.assertEqual(session.access_token, mock_epic.ROTATED_ACCESS)
        self.assertEqual(session.refresh_token, mock_epic.ROTATED_REFRESH)
        self.assertEqual(stat.S_IMODE(self.session_path.stat().st_mode), 0o600)

    def test_a_fresh_access_token_is_used_without_a_refresh(self) -> None:
        self.write_session(expires_in=3600, access=mock_epic.FRESH_ACCESS)
        code, out, err = run_cli(["friends"])
        self.assertEqual(code, 0, err)
        self.assertEqual(self.epic.token_requests, [])
        self.assertEqual(out.strip(), FRIENDS_SENTENCE)

    def test_a_refused_access_token_is_refreshed_once(self) -> None:
        self.write_session(expires_in=3600, access="eg1~expired-access-token-0000")
        code, out, err = run_cli(["presence"])
        self.assertEqual(code, 0, err)
        grants = [request["form"]["grant_type"] for request in self.epic.token_requests]
        self.assertEqual(grants, ["refresh_token"])
        reads = [path for _, path in self.epic.reads if path.startswith("/presence/")]
        self.assertEqual(len(reads), 2)
        self.assertEqual(out.strip(), PRESENCE_SENTENCE)


class CommandTests(ServerCase):
    EXPECTED = {
        "friends": FRIENDS_SENTENCE,
        "presence": PRESENCE_SENTENCE,
        "party": PARTY_SENTENCE,
        "shop": SHOP_SENTENCE,
        "live": LIVE_SENTENCE,
    }

    def test_each_command_says_one_short_sentence(self) -> None:
        self.sign_in()
        for command, expected in self.EXPECTED.items():
            code, out, err = run_cli([command])
            self.assertEqual(code, 0, err)
            self.assertEqual(out.strip(), expected, command)
            self.assertLess(speak.words(expected), speak.MAX_WORDS, command)

    def test_brief_says_party_then_friends_then_live(self) -> None:
        self.sign_in()
        code, out, err = run_cli(["brief"])
        self.assertEqual(code, 0, err)
        self.assertEqual(out.strip().splitlines(),
                         [PARTY_SENTENCE, PRESENCE_SENTENCE, LIVE_SENTENCE])

    def test_json_output_carries_the_sentence_and_the_data(self) -> None:
        self.sign_in()
        code, out, err = run_cli(["presence", "--json"])
        self.assertEqual(code, 0, err)
        payload = json.loads(out)
        self.assertEqual(payload["command"], "presence")
        self.assertEqual(payload["spoken"], PRESENCE_SENTENCE)
        self.assertEqual(payload["data"]["count"], 3)

    def test_brief_json_has_three_sections(self) -> None:
        self.sign_in()
        code, out, err = run_cli(["brief", "--json"])
        self.assertEqual(code, 0, err)
        payload = json.loads(out)
        self.assertEqual(payload["spoken"],
                         [PARTY_SENTENCE, PRESENCE_SENTENCE, LIVE_SENTENCE])
        self.assertTrue(payload["party"]["in_party"])
        self.assertEqual(payload["live"]["count"], 2)

    def test_no_command_without_a_session(self) -> None:
        for command in ("friends", "presence", "party", "shop", "live", "brief"):
            code, out, err = run_cli([command])
            self.assertEqual(code, 2, command)
            self.assertIn("no session", err.lower())

    def test_no_token_in_any_output(self) -> None:
        collected = []
        for argv in ([["login", "--code", mock_epic.VALID_CODE]]
                     + [[command] for command in self.EXPECTED]
                     + [["brief"]]
                     + [[command, "--json"] for command in self.EXPECTED]
                     + [["brief", "--json"], ["login", "--code", "bad-code"]]):
            _, out, err = run_cli(argv)
            collected.extend([out, err])
        text = "\n".join(collected)
        for token in (mock_epic.FRESH_ACCESS, mock_epic.FRESH_REFRESH,
                      mock_epic.ROTATED_ACCESS, mock_epic.ROTATED_REFRESH):
            self.assertNotIn(token, text)
        self.assertNotIn("eg1~", text)


class ParserTests(unittest.TestCase):
    def test_friends(self) -> None:
        data = parse.friends(fixture("friends.json"))
        self.assertEqual(data["count"], 4)
        self.assertEqual(data["favourite_count"], 2)
        self.assertEqual([row["account_id"] for row in data["friends"]][:2],
                         ["b1c60df4f45a4b51b763eac539326664",
                          "94b1569506b04f9f8557af611e8c5e47"])
        self.assertEqual(data["friends"][1]["alias"], "Al")

    def test_presence_states_and_order(self) -> None:
        data = parse.presence(fixture("presence.json"))
        self.assertEqual(data["count"], 3)
        states = {row["account_id"]: row["state"] for row in data["online"]}
        self.assertEqual(states["b1c60df4f45a4b51b763eac539326664"], "in a lobby")
        self.assertEqual(states["94b1569506b04f9f8557af611e8c5e47"], "in a match")
        self.assertEqual(states["e66a9759664a416bb1bbb7ab28b3fae9"], "in the menu")
        self.assertEqual([row["account_id"] for row in data["online"]],
                         ["b1c60df4f45a4b51b763eac539326664",
                          "e66a9759664a416bb1bbb7ab28b3fae9",
                          "94b1569506b04f9f8557af611e8c5e47"])

    def test_presence_with_nobody_online(self) -> None:
        self.assertEqual(parse.presence([]), {"count": 0, "online": []})

    def test_presence_away_is_kept(self) -> None:
        payload = [{"circle": "friends", "presences": [
            {"accountId": "abc", "status": "away", "perNs": [{"props": {}}]}]}]
        data = parse.presence(payload)
        self.assertEqual(data["online"][0]["state"], "away")

    def test_presence_props_ignore_other_namespaces(self) -> None:
        payload = [{"circle": "friends", "presences": [
            {"accountId": "abc", "status": "online", "perNs": [
                {"ns": parse.FORTNITE_NAMESPACE,
                 "props": {"IslandCode": "playlist_defaultsolo",
                           "InUnJoinableMatch": "bfalse"}},
                {"ns": "another-namespace",
                 "props": {"IslandCode": "other-island",
                           "InUnJoinableMatch": "btrue"}},
            ]}]}]
        data = parse.presence(payload)
        self.assertEqual(data["online"][0]["island"], "playlist_defaultsolo")
        self.assertEqual(data["online"][0]["state"], "in a lobby")

    def test_wrong_shaped_answers_are_refused(self) -> None:
        with self.assertRaises(VoiceReadError):
            parse.friends({"friends": []})
        with self.assertRaises(VoiceReadError):
            parse.friends([5])
        for payload in (
            5,
            [5],
            [{"circle": "friends", "presences": 5}],
            [{"circle": "friends", "presences": [5]}],
            [{"circle": "friends", "presences": [
                {"accountId": "abc", "perNs": {}}]}],
        ):
            with self.assertRaises(VoiceReadError, msg=repr(payload)):
                parse.presence(payload)
        for payload in (
            5,
            {"current": {}},
            {"current": [5]},
            {"current": [{}]},
            {"current": [{"id": "", "members": []}]},
            {"current": [{"id": "p1", "members": {}}]},
            {"current": [{"id": "p1", "members": [5]}]},
            {"current": [{"id": "p1", "members": [
                {"account_id": "abc", "meta": "bad"}]}]},
        ):
            with self.assertRaises(VoiceReadError, msg=repr(payload)):
                parse.party(payload)
        for payload in (
            5,
            {"storefronts": {"a": 1}},
            {"storefronts": [5]},
            {"storefronts": [{"catalogEntries": {}}]},
            {"storefronts": [{"catalogEntries": [5]}]},
        ):
            with self.assertRaises(VoiceReadError, msg=repr(payload)):
                parse.shop(payload)
        for payload in (
            5,
            {},
            {"channels": {}},
            {"channels": {"client-events": {"states": {}}}},
            {"channels": {"client-events": {"states": [5]}}},
            {"channels": {"client-events": {"states": [{"activeEvents": {}}]}}},
            {"channels": {"client-events": {"states": [{"activeEvents": [5]}]}}},
        ):
            with self.assertRaises(VoiceReadError, msg=repr(payload)):
                parse.live(payload)

    def test_party(self) -> None:
        data = parse.party(fixture("party.json"), me=mock_epic.ACCOUNT_ID)
        self.assertTrue(data["in_party"])
        self.assertEqual(data["size"], 2)
        self.assertEqual(data["max_size"], 16)
        self.assertEqual(data["joinability"], "INVITE_AND_FORMER")
        self.assertEqual(data["privacy"], "invite only")
        self.assertEqual(data["ready_count"], 2)
        self.assertEqual(data["leader"], mock_epic.ACCOUNT_ID)
        self.assertTrue(all(member["ready"] is True for member in data["members"]))

    def test_empty_party(self) -> None:
        data = parse.party(fixture("party_empty.json"), me=mock_epic.ACCOUNT_ID)
        self.assertFalse(data["in_party"])
        self.assertEqual(data["members"], [])
        self.assertEqual(data["ready_count"], 0)

    def test_shop(self) -> None:
        now = datetime(2026, 1, 1, 12, 0, tzinfo=timezone.utc)
        data = parse.shop(fixture("storefront.json"), now=now)
        self.assertEqual(data["items"], 4)
        self.assertEqual(data["sections"], 2)
        self.assertEqual(data["refresh_hours"], 1)
        self.assertEqual(data["expires_in_minutes"], 180)

    def test_live(self) -> None:
        data = parse.live(fixture("calendar.json"))
        self.assertEqual(data["count"], 2)
        self.assertEqual([event["name"] for event in data["events"]],
                         ["Winterfest", "Winterfest Challenges"])
        self.assertEqual(data["current_time"], "2026-12-11T04:00:00.000Z")


class SpeechTests(unittest.TestCase):
    def friends(self):
        data = parse.friends(fixture("friends.json"))
        named(data["friends"])
        return data

    def presence(self):
        data = parse.presence(fixture("presence.json"))
        named(data["online"])
        return data

    def party(self):
        data = parse.party(fixture("party.json"), me=mock_epic.ACCOUNT_ID)
        named(data["members"])
        return data

    def test_friends_sentence(self) -> None:
        self.assertEqual(speak.friends(self.friends()), FRIENDS_SENTENCE)

    def test_friends_sentence_without_favourites(self) -> None:
        data = self.friends()
        for row in data["friends"]:
            row["favourite"] = False
        self.assertEqual(speak.friends(data),
                         "You have four friends: Sam, Alex and Jordan.")

    def test_friends_sentence_when_empty(self) -> None:
        self.assertEqual(speak.friends({"count": 0, "friends": []}),
                         "Your friend list is empty.")

    def test_presence_sentence(self) -> None:
        self.assertEqual(speak.presence(self.presence()), PRESENCE_SENTENCE)

    def test_presence_sentence_for_one_friend(self) -> None:
        data = self.presence()
        data["online"] = data["online"][:1]
        self.assertEqual(speak.presence(data), "One friend is online: Sam is in a lobby.")

    def test_presence_sentence_when_nobody_is_online(self) -> None:
        self.assertEqual(speak.presence({"online": []}),
                         "No friends are online right now.")

    def test_presence_sentence_keeps_four_friends_short(self) -> None:
        data = {"online": [{"account_id": str(index), "name": name,
                            "state": "in a match"}
                           for index, name in enumerate(["Sam", "Alex", "Jordan", "Riley"])]}
        sentence = speak.assert_short(speak.presence(data))
        self.assertIn("and one more", sentence)

    def test_party_sentence(self) -> None:
        self.assertEqual(speak.party(self.party()), PARTY_SENTENCE)

    def test_party_sentence_when_alone(self) -> None:
        data = self.party()
        data["members"] = [member for member in data["members"]
                           if member["account_id"] == mock_epic.ACCOUNT_ID]
        data["size"] = 1
        self.assertEqual(speak.party(data),
                         "Your party is invite only and nobody else has joined yet.")

    def test_party_sentence_when_nobody_is_ready(self) -> None:
        data = self.party()
        for member in data["members"]:
            member["ready"] = False
        self.assertEqual(speak.party(data),
                         "Your party has 2 of 16 members and is invite only; "
                         "nobody is ready yet.")

    def test_party_sentence_when_he_is_not_ready(self) -> None:
        data = self.party()
        for member in data["members"]:
            if member["account_id"] != mock_epic.ACCOUNT_ID:
                member["ready"] = False
        self.assertEqual(speak.party(data),
                         "Your party has 2 of 16 members and is invite only; "
                         "nobody is ready yet.")

    def test_party_sentence_when_the_ready_state_is_missing(self) -> None:
        data = self.party()
        for member in data["members"]:
            member["ready"] = None
        self.assertEqual(speak.party(data),
                         "Your party has 2 of 16 members and is invite only; "
                         "the ready state is not shown yet.")

    def test_party_sentence_with_ready_and_unknown_does_not_say_the_rest_are_not(self) -> None:
        data = self.party()
        data["members"].append({"account_id": "unknown-1", "name": "Alex", "ready": None})
        data["size"] = 3
        sentence = speak.party(data)
        self.assertEqual(
            sentence,
            "Your party has 3 of 16 members and is invite only; Sam is ready, "
            "and not all ready states are shown yet.",
        )
        self.assertNotIn("the rest are not", sentence)
        self.assertLess(speak.words(sentence), speak.MAX_WORDS, sentence)

    def test_party_sentence_with_ready_and_waiting_says_the_rest_are_not(self) -> None:
        data = self.party()
        data["members"].append({"account_id": "waiting-1", "name": "Alex", "ready": False})
        data["size"] = 3
        self.assertEqual(
            speak.party(data),
            "Your party has 3 of 16 members and is invite only; Sam is ready, the rest are not.",
        )

    def test_party_sentence_with_waiting_and_unknown_says_nobody_is_shown_ready(self) -> None:
        data = self.party()
        for member in data["members"]:
            if member["account_id"] != mock_epic.ACCOUNT_ID:
                member["ready"] = False
        data["members"].append({"account_id": "unknown-1", "name": "Alex", "ready": None})
        data["size"] = 3
        self.assertEqual(
            speak.party(data),
            "Your party has 3 of 16 members and is invite only; nobody is shown as ready yet.",
        )

    def test_party_sentence_when_not_in_a_party(self) -> None:
        data = parse.party(fixture("party_empty.json"), me=mock_epic.ACCOUNT_ID)
        self.assertEqual(speak.party(data), "You are not in a party right now.")

    def test_shop_sentence(self) -> None:
        now = datetime(2026, 1, 1, 12, 0, tzinfo=timezone.utc)
        data = parse.shop(fixture("storefront.json"), now=now)
        self.assertEqual(speak.shop(data), SHOP_SENTENCE)

    def test_shop_sentence_about_to_refresh(self) -> None:
        self.assertEqual(speak.shop({"items": 4, "expires_in_minutes": 0}),
                         "The item shop has four items and is about to refresh.")

    def test_shop_sentence_when_empty(self) -> None:
        self.assertEqual(speak.shop({"items": 0}),
                         "The item shop looks empty right now.")

    def test_live_sentence(self) -> None:
        self.assertEqual(speak.live(parse.live(fixture("calendar.json"))), LIVE_SENTENCE)

    def test_live_sentence_when_nothing_is_live(self) -> None:
        self.assertEqual(speak.live({"events": []}),
                         "Nothing special is live right now.")

    def test_brief_sentences(self) -> None:
        lines = speak.brief(self.party(), self.presence(),
                            parse.live(fixture("calendar.json")))
        self.assertEqual(lines, [PARTY_SENTENCE, PRESENCE_SENTENCE, LIVE_SENTENCE])

    def test_every_sentence_is_under_twenty_five_words(self) -> None:
        lines = speak.brief(self.party(), self.presence(),
                            parse.live(fixture("calendar.json")))
        lines += [speak.friends(self.friends()), speak.shop({"items": 0})]
        for line in lines:
            self.assertLess(speak.words(line), speak.MAX_WORDS, line)
            self.assertTrue(line.endswith("."), line)
            self.assertEqual(line[0], line[0].upper(), line)


class SessionFileTests(ServerCase):
    def test_a_bad_expires_at_is_a_clean_error(self) -> None:
        self.session_path.write_text(json.dumps({
            "refresh_token": "x", "access_token": "x", "account_id": "owner",
            "expires_at": "not-a-number"}), encoding="utf-8")
        code, out, err = run_cli(["friends"])
        self.assertEqual(code, 1)
        self.assertIn("damaged", err.lower())
        self.assertNotIn("Traceback", out + err)

    def test_non_object_session_json_is_a_clean_error(self) -> None:
        self.session_path.write_text(json.dumps(["not", "an", "object"]), encoding="utf-8")
        code, out, err = run_cli(["friends"])
        self.assertEqual(code, 1)
        self.assertIn("damaged", err.lower())
        self.assertNotIn("Traceback", out + err)

    def test_a_failed_temp_file_is_a_clean_error(self) -> None:
        with mock.patch(
            "voiceread.session.tempfile.mkstemp",
            side_effect=OSError("No space left on device"),
        ):
            with self.assertRaises(VoiceReadError) as caught:
                save_session(Session(access_token="x"), self.session_path)
        self.assertIn("cannot be saved", str(caught.exception))
        self.assertFalse(self.session_path.exists())


class RedactionTests(unittest.TestCase):
    def test_access_token_is_removed(self) -> None:
        self.assertEqual(redact("got eg1~abcdef123456 back"), "got [redacted] back")

    def test_refresh_token_field_is_removed(self) -> None:
        text = redact('{"refresh_token": "eg1~abcdef123456"}')
        self.assertIn("[redacted]", text)
        self.assertNotIn("eg1~", text)

    def test_bearer_header_is_removed(self) -> None:
        self.assertEqual(redact("bearer abcdef123456"), "bearer [redacted]")

    def test_form_field_is_removed(self) -> None:
        self.assertEqual(redact("refresh_token=abc123&token_type=eg1"),
                         "refresh_token=[redacted]&token_type=eg1")

    def test_the_session_folder_is_git_ignored(self) -> None:
        text = (FOLDER / ".gitignore").read_text(encoding="utf-8")
        self.assertIn(".session/", text)


if __name__ == "__main__":
    unittest.main()
