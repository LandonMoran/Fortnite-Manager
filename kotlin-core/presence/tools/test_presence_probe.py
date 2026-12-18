"""Self-test for presence_probe.py. No network.

Run from this folder:

    python3 -m unittest -v
"""

import io
import unittest
from contextlib import redirect_stderr, redirect_stdout
from unittest import mock

import presence_probe as probe

ACCOUNT = "0123456789abcdef0123456789abcdef"
CODE = "abcdef0123456789abcdef0123456789"
DEPLOYMENT = "62a9473a2dca46b29ccf17577fcf42d7"


class TokenBodyTest(unittest.TestCase):
    def test_body_is_the_exact_live_string(self):
        self.assertEqual(
            "grant_type=exchange_code&exchange_code=abcdef0123456789abcdef0123456789",
            probe.token_body(CODE),
        )

    def test_the_body_has_no_token_type_field(self):
        self.assertNotIn("token_type", probe.token_body(CODE))

    def test_the_code_is_form_escaped(self):
        self.assertEqual("grant_type=exchange_code&exchange_code=a+b%2Bc", probe.token_body("a b+c"))

    def test_basic_auth_is_the_desktop_client(self):
        self.assertEqual(
            "basic Yzg1ZjRjNjIzOGIwNGQzMzk5YmMwMDgwZTgzYjgzZmI6Yjc3NGUyMDctNmE0Ni00MjM4LWFlNzAtMWRjZDQ5YjE2MWQ3",
            probe.basic_auth(),
        )

    def test_the_calls_have_the_proven_addresses(self):
        self.assertEqual(
            "https://account-public-service-prod.ol.epicgames.com/account/api/oauth/exchange",
            probe.EXCHANGE_URL,
        )
        self.assertEqual(
            "https://account-public-service-prod03.ol.epicgames.com/account/api/oauth/token",
            probe.TOKEN_URL,
        )

    def test_the_presence_url_asks_for_both_circles(self):
        self.assertEqual(
            "https://presence-public-service-prod.ol.epicgames.com"
            "/presence/api/v1/_/" + ACCOUNT + "/presence?circle=self&circle=friends",
            probe.presence_rest_url(ACCOUNT),
        )


def answer(self_count="s49", include_self_count=True):
    self_props = {"RichPresence": "sAthenaGameWithPlayers", "EOS_Platform": "XBL"}
    if include_self_count:
        self_props["Event_PlayersAlive"] = self_count
    return [
        {
            "circle": "self",
            "presences": [
                {
                    "accountId": ACCOUNT,
                    "perNs": [{"ns": DEPLOYMENT, "props": self_props}],
                }
            ],
        },
        {
            "circle": "friends",
            "presences": [
                {
                    "accountId": "fedcba9876543210fedcba9876543210",
                    "perNs": [{"ns": DEPLOYMENT, "props": {"Event_PlayersAlive": "s12"}}],
                }
            ],
        },
    ]


class AnswerTest(unittest.TestCase):
    def test_the_self_record_gives_the_number(self):
        self.assertEqual(49, probe.players_left(probe.self_props(answer())))

    def test_a_friends_number_is_never_read(self):
        self.assertEqual(49, probe.players_left(probe.self_props(answer())))

    def test_a_friends_only_answer_has_no_self_record(self):
        document = [answer()[1]]
        self.assertIsNone(probe.self_props(document))
        self.assertIsNone(probe.players_left(probe.self_props(document)))

    def test_no_prop_means_no_number(self):
        self.assertIsNone(probe.players_left(probe.self_props(answer(include_self_count=False))))

    def test_another_game_namespace_gives_no_props(self):
        document = answer()
        document[0]["presences"][0]["perNs"][0]["ns"] = "a1b2c3d4e5f64789a0b1c2d3e4f56789"
        self.assertIsNone(probe.self_props(document))

    def test_the_prefixes_are_stripped(self):
        self.assertEqual("49", probe.typed_value("s49"))
        self.assertEqual("49", probe.typed_value("i49"))
        self.assertEqual("true", probe.typed_value("btrue"))
        self.assertIsNone(probe.typed_value("m{\"players\":4}"))
        self.assertEqual("49", probe.typed_value(49))

    def test_json_booleans_stay_booleans(self):
        self.assertEqual("true", probe.typed_value(True))
        self.assertEqual("false", probe.typed_value(False))

    def test_players_left_ignores_props_that_are_not_an_object(self):
        self.assertIsNone(probe.players_left([]))
        self.assertIsNone(probe.players_left("not a map"))

    def test_wrong_field_types_raise_a_value_error(self):
        for document in (
            5,
            {"circle": "self", "presences": 5},
            {"circle": "self", "presences": None},
            [{"circle": "self", "presences": [5]}],
            [{"circle": "self", "presences": [{"perNs": {}}]}],
            [{"circle": "self", "presences": [{"perNs": None}]}],
            [{"circle": "self", "presences": [{"perNs": [{"ns": DEPLOYMENT, "props": []}]}]}],
            [{"circle": "self", "presences": [{"perNs": [{"ns": DEPLOYMENT, "props": None}]}]}],
        ):
            with self.assertRaises(ValueError):
                probe.self_props(document)


class BadReplyTest(unittest.TestCase):
    def run_probe(self, replies):
        out, err = io.StringIO(), io.StringIO()
        argv = ["--token", "session-token", "--account", ACCOUNT]
        with mock.patch.object(probe, "http_request", side_effect=replies):
            with redirect_stdout(out), redirect_stderr(err):
                code = probe.main(argv)
        return code, out.getvalue(), err.getvalue()

    def test_a_non_json_exchange_reply_is_reported_cleanly(self):
        code, out, err = self.run_probe([(200, b"<html>not json")])
        self.assertEqual(code, 1)
        self.assertIn("not JSON", err)
        self.assertNotIn("Traceback", out + err)
        self.assertEqual(out, "")

    def test_a_non_json_token_reply_is_reported_cleanly(self):
        code, out, err = self.run_probe([
            (200, b'{"code":"abcdef0123456789"}'),
            (200, b"<html>not json"),
        ])
        self.assertEqual(code, 1)
        self.assertIn("not JSON", err)
        self.assertNotIn("Traceback", out + err)

    def test_a_non_object_json_reply_is_reported_cleanly(self):
        code, out, err = self.run_probe([(200, b"[]")])
        self.assertEqual(code, 1)
        self.assertIn("JSON object", err)
        self.assertNotIn("Traceback", out + err)

    def test_a_non_string_exchange_code_is_reported_cleanly(self):
        code, out, err = self.run_probe([(200, b'{"code": 123}')])
        self.assertEqual(code, 1)
        self.assertIn("exchange code", err)
        self.assertNotIn("Traceback", out + err)

    def test_a_non_string_access_token_is_reported_cleanly(self):
        code, out, err = self.run_probe([
            (200, b'{"code":"abcdef0123456789"}'),
            (200, b'{"access_token": 123}'),
        ])
        self.assertEqual(code, 1)
        self.assertIn("access token", err)
        self.assertNotIn("Traceback", out + err)

    def test_a_non_string_scope_is_reported_cleanly(self):
        code, out, err = self.run_probe([
            (200, b'{"code":"abcdef0123456789"}'),
            (200, b'{"access_token":"token","scope": 5}'),
        ])
        self.assertEqual(code, 1)
        self.assertIn("invalid scope", err)
        self.assertNotIn("Traceback", out + err)

    def test_wrong_presence_field_types_are_reported_cleanly(self):
        bodies = (
            b'{"circle":"self","presences":5}',
            b'[{"circle":"self","presences":[5]}]',
            b'[{"circle":"self","presences":[{"perNs":{}}]}]',
            b'[{"circle":"self","presences":[{"perNs":[{"ns":"62a9473a2dca46b29ccf17577fcf42d7","props":[]}]}]}]',
            b'[5]',
        )
        for body in bodies:
            code, out, err = self.run_probe([
                (200, b'{"code":"abcdef0123456789"}'),
                (200, b'{"access_token":"token","scope":"basic"}'),
                (200, body),
            ])
            self.assertEqual(code, 1, body)
            self.assertIn("expected format", err, body)
            self.assertNotIn("Traceback", out + err, body)


if __name__ == "__main__":
    unittest.main()
