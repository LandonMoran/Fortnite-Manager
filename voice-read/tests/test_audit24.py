"""Focused tests for the Audit 24 fixes in voice-read."""

import unittest

from voiceread import parse
from voiceread.errors import VoiceReadError
from voiceread.session import session_from_token_reply


class ExpiresInOverflowTest(unittest.TestCase):
    def test_non_finite_and_overflow_expiry_does_not_raise(self):
        for value in (float("inf"), float("-inf"), float("nan"), 10 ** 400,
                      "Infinity", "1e400", "nan", True):
            session = session_from_token_reply(
                {"access_token": "a", "account_id": "id", "expires_in": value},
                now=100,
            )
            self.assertEqual(session.expires_at, 0.0, repr(value))
        ok = session_from_token_reply(
            {"access_token": "a", "account_id": "id", "expires_in": 3600}, now=100
        )
        self.assertEqual(ok.expires_at, 3700.0)


class FavouriteTypeTest(unittest.TestCase):
    def _friends(self, value):
        row = {"accountId": "account-1"}
        if value is not ...:
            row["favorite"] = value
        return parse.friends([row])["friends"][0]["favourite"]

    def test_only_clear_boolean_values_are_accepted(self):
        for value, expected in (
            (True, True), (False, False), (1, True), (0, False),
            ("true", True), ("false", False), ("1", True), ("0", False),
        ):
            self.assertEqual(self._friends(value), expected, repr(value))
        self.assertFalse(self._friends(...))

    def test_malformed_favourite_is_refused_not_turned_into_true(self):
        for value in ("yes", "", "no", "maybe", 2, -1, None, [], {}):
            with self.assertRaises(VoiceReadError, msg=repr(value)):
                self._friends(value)


class PresentNullMemberMetaTest(unittest.TestCase):
    def test_present_null_member_meta_is_malformed(self):
        payload = {"current": [{
            "id": "party-1",
            "members": [{"account_id": "me", "meta": None}],
        }]}
        with self.assertRaises(VoiceReadError):
            parse.party(payload, "me")

    def test_missing_member_meta_is_absent(self):
        payload = {"current": [{
            "id": "party-1",
            "members": [{"account_id": "me"}],
        }]}
        self.assertEqual(parse.party(payload, "me")["size"], 1)


if __name__ == "__main__":
    unittest.main()
