"""Focused tests for the Audit 24 fixes in endpoint-leader."""

import json
import sys
import time
import unittest
import urllib.parse
from pathlib import Path
from unittest import mock

sys.path.insert(0, str(Path(__file__).resolve().parent.parent))

import leader  # noqa: E402


class _TokenSession:
    def __init__(self):
        self.data = {
            "access_token": "test-token",
            "account_id": "account-1",
            "party_id": "party-1",
            "expires_at": time.time() + 3600,
        }
        self.display_name = "Test"

    @property
    def account_id(self):
        return self.data["account_id"]

    def save(self):
        pass


def _leader(account_id="account-1", party_id="party-1"):
    instance = object.__new__(leader.Leader)
    instance.session = _TokenSession()
    instance.session.data["account_id"] = account_id
    instance.session.data["party_id"] = party_id
    return instance


class CheckMnemonicTest(unittest.TestCase):
    def test_any_non_200_or_non_object_200_is_refused(self):
        instance = _leader()
        for status, payload in (
            (401, {"errorCode": "unauthorized"}),
            (403, {"errorCode": "forbidden"}),
            (500, {"errorCode": "server_error"}),
            (200, "not json"),
            (200, []),
            (200, None),
        ):
            with mock.patch.object(leader, "_request", return_value=(status, payload)):
                with self.assertRaises(leader.LeaderError):
                    instance.check_mnemonic("playlist_one")

    def test_a_200_object_is_accepted(self):
        instance = _leader()
        with mock.patch.object(
            leader, "_request", return_value=(200, {"metadata": {"title": "Mode"}})
        ):
            instance.check_mnemonic("playlist_one")

    def test_set_playlist_writes_nothing_when_the_check_fails(self):
        instance = _leader()
        writes = []
        instance.patch_member_meta = lambda u: writes.append(u)
        instance.patch_party_meta = lambda u: writes.append(u)
        with mock.patch.object(leader, "_request", return_value=(500, {})):
            with self.assertRaises(leader.LeaderError):
                instance.set_playlist("playlist_one")
        self.assertEqual(writes, [])


class PathQuotingTest(unittest.TestCase):
    def _capture(self, call):
        seen = []

        def request(method, url, **kwargs):
            seen.append(url)
            return 200, {"current": []}

        with mock.patch.object(leader, "_request", side_effect=request):
            call()
        return seen

    def test_account_and_party_ids_are_quoted_in_paths(self):
        account = "acc/ount?x#y"
        party = "par/ty?x#y"
        instance = _leader(account_id=account, party_id=party)

        self.assertEqual(
            self._capture(instance.get_my_party),
            ["%s/party/api/v1/Fortnite/user/%s"
             % (leader.PARTY_BASE, urllib.parse.quote(account, safe=""))],
        )

        def fake_party_request():
            def request(method, url, **kwargs):
                seen.append(url)
                return 200, {"id": party}
            return request

        seen = []
        with mock.patch.object(leader, "_request", side_effect=fake_party_request()):
            instance.get_party(party)
        self.assertEqual(
            seen,
            ["%s/party/api/v1/Fortnite/parties/%s"
             % (leader.PARTY_BASE, urllib.parse.quote(party, safe=""))],
        )

        # A blank party id is refused before any request.
        with mock.patch.object(leader, "_request") as request:
            with self.assertRaises(leader.LeaderError):
                instance.get_party("   ")
            request.assert_not_called()

    def test_invite_target_and_party_ids_are_quoted(self):
        account = "account-1"
        party = "par/ty"
        target = "friend/id?x#y"
        instance = _leader(account_id=account, party_id=party)
        instance.require_party = lambda: {"id": party}
        seen, payloads = [], []

        def request(method, url, **kwargs):
            seen.append(url)
            payloads.append(kwargs.get("body"))
            return 204, {}

        with mock.patch.object(leader, "_request", side_effect=request):
            instance.invite(target)
        self.assertEqual(
            seen,
            ["%s/party/api/v1/Fortnite/parties/%s/invites/%s?sendPing=true"
             % (leader.PARTY_BASE,
                urllib.parse.quote(party, safe=""),
                urllib.parse.quote(target, safe=""))],
        )

    def test_patch_and_leave_paths_quote_ids(self):
        account = "acc/ount"
        party = "par/ty"
        instance = _leader(account_id=account, party_id=party)
        instance.get_party = lambda party_id: {"id": party, "revision": 1, "config": {}}
        instance.my_member = lambda p: {
            "account_id": account, "revision": 1, "meta": {},
        }
        seen = []

        def request(method, url, **kwargs):
            seen.append((method, url))
            return 204, {}

        with mock.patch.object(leader, "_request", side_effect=request):
            instance.patch_member_meta({"k": "v"})
            instance.patch_party_meta({"k": "v"})
            instance.leave()

        q_party = urllib.parse.quote(party, safe="")
        q_account = urllib.parse.quote(account, safe="")
        self.assertEqual(
            seen,
            [
                ("PATCH", "%s/party/api/v1/Fortnite/parties/%s/members/%s/meta"
                 % (leader.PARTY_BASE, q_party, q_account)),
                ("PATCH", "%s/party/api/v1/Fortnite/parties/%s"
                 % (leader.PARTY_BASE, q_party)),
                ("DELETE", "%s/party/api/v1/Fortnite/parties/%s/members/%s"
                 % (leader.PARTY_BASE, q_party, q_account)),
            ],
        )


if __name__ == "__main__":
    unittest.main()
