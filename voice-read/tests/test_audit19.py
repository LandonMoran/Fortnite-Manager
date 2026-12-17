"""Audit 19: real displayName token field, safe lookup replies, quoted ids."""

import unittest

from voiceread import api, routes
from voiceread.session import Session, session_from_token_reply


class DisplayNameTest(unittest.TestCase):
    def test_camel_case_display_name_is_read(self):
        session = session_from_token_reply(
            {
                "access_token": "a",
                "account_id": "abc",
                "displayName": "RealName",
            }
        )
        self.assertEqual(session.display_name, "RealName")
        self.assertEqual(session.describe(), "RealName")

    def test_snake_case_display_name_still_works(self):
        session = session_from_token_reply(
            {"account_id": "abc", "display_name": "OldShape"}
        )
        self.assertEqual(session.display_name, "OldShape")

    def test_previous_display_name_is_kept_when_reply_has_none(self):
        previous = Session(account_id="abc", display_name="KeepMe")
        session = session_from_token_reply({"account_id": "abc"}, previous=previous)
        self.assertEqual(session.display_name, "KeepMe")


class NamesForTest(unittest.TestCase):
    def _reader(self, reply):
        reader = object.__new__(api.Reader)
        reader._names = {}
        reader.hosts = {"account": "https://account.test"}
        reader._get = lambda _url: reply
        return reader

    def test_truthy_non_list_lookup_reply_stops_cleanly(self):
        reader = self._reader(42)
        self.assertEqual(reader.names_for(["abc"]), {"abc": "a friend"})
        self.assertEqual(reader._names, {})

    def test_lookup_ids_are_url_encoded(self):
        seen = []
        reader = self._reader([])
        reader._get = lambda url: seen.append(url) or []
        reader.names_for(["a/b c?d"])
        self.assertEqual(len(seen), 1)
        self.assertIn("accountId=a%2Fb%20c%3Fd", seen[0])
        self.assertNotIn("accountId=a/b", seen[0])


class RoutesTest(unittest.TestCase):
    def test_account_ids_are_encoded_in_paths(self):
        hosts = {
            "friends": "https://friends.test",
            "presence": "https://presence.test",
            "party": "https://party.test",
        }
        raw = "a/b c?d#e"
        encoded = "a%2Fb%20c%3Fd%23e"
        self.assertEqual(
            routes.friends(hosts, raw),
            f"https://friends.test/friends/api/v1/{encoded}/friends",
        )
        self.assertEqual(
            routes.presence(hosts, raw),
            f"https://presence.test/presence/api/v1/_/{encoded}/presence?circle=friends",
        )
        self.assertEqual(
            routes.party(hosts, raw),
            f"https://party.test/party/api/v1/Fortnite/user/{encoded}",
        )


if __name__ == "__main__":
    unittest.main()
