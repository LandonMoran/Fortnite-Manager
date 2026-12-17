"""Focused tests for the Audit 22 fixes in endpoint-leader."""

import json
import os
import stat
import sys
import tempfile
import unittest
import urllib.request
from pathlib import Path
from unittest import mock

sys.path.insert(0, str(Path(__file__).resolve().parent.parent))

import leader  # noqa: E402


class RevisionTest(unittest.TestCase):
    def test_bad_revisions_are_refused(self):
        for value in (True, False, 3.5, float("inf"), float("nan"), "3"):
            with self.assertRaises(leader.LeaderError):
                leader._revision_of(value, "party reply")
        self.assertEqual(leader._revision_of(7.0, "party reply"), 7)
        self.assertEqual(leader._revision_of(None, "party reply"), 0)
        self.assertEqual(leader._revision_of("", "party reply"), 0)


class TokenFieldsTest(unittest.TestCase):
    def test_blank_token_fields_are_refused(self):
        bad = [
            {"access_token": "   ", "account_id": "a"},
            {"access_token": "a", "account_id": " "},
            {"access_token": "a", "account_id": "a", "refresh_token": " "},
        ]
        for payload in bad:
            with self.assertRaises(leader.LeaderError):
                leader._session_from_token(payload)
        good = leader._session_from_token(
            {"access_token": "a", "account_id": "a", "refresh_token": "r"}
        )
        self.assertEqual(good["access_token"], "a")
        self.assertEqual(good["account_id"], "a")
        self.assertEqual(good["refresh_token"], "r")


class SetPlaylistMalformedTest(unittest.TestCase):
    def _instance(self, member_meta):
        member = {"account_id": "me", "meta": member_meta}
        party = {
            "id": "party-1",
            "meta": {"Default:PartyMatchmakingInfo_j": json.dumps({"PartyMatchmakingInfo": {}})},
        }
        instance = object.__new__(leader.Leader)
        session = object.__new__(leader.Session)
        session.data = {"account_id": "me", "party_id": "party-1"}
        instance.session = session
        updates = []
        instance.check_mnemonic = lambda mnemonic: None
        instance.require_party = lambda: party
        instance.my_member = lambda p: member
        instance.get_party = lambda party_id: party
        instance.print_party = lambda p, title=None: None
        instance.patch_member_meta = lambda update: updates.append(update) or party
        instance.patch_party_meta = lambda update: party
        return instance, updates

    def test_present_malformed_shapes_raise_without_a_write(self):
        bad_meta = [
            {"Default:MatchmakingInfo_j": "not json"},
            {"Default:MatchmakingInfo_j": "[]"},
            {"Default:MatchmakingInfo_j": json.dumps({"other": 1})},
            {"Default:MatchmakingInfo_j": json.dumps({"MatchmakingInfo": "bad"})},
            {"Default:MatchmakingInfo_j": json.dumps({"MatchmakingInfo": {"islandSelection": "bad"}})},
            {
                "Default:MatchmakingInfo_j": json.dumps(
                    {"MatchmakingInfo": {"islandSelection": {"island": "bad"}}}
                )
            },
        ]
        for meta in bad_meta:
            instance, updates = self._instance(meta)
            with self.assertRaises(leader.LeaderError):
                instance.set_playlist("playlist_one")
            self.assertEqual(updates, [])

    def test_a_legacy_island_selection_object_is_kept(self):
        meta = {
            "Default:MatchmakingInfo_j": json.dumps(
                {
                    "islandSelection": {
                        "island": json.dumps({"LinkId": "old"}),
                        "timestamp": 1,
                        "bUsingGracefulUpgrade": True,
                        "matchmakingId": "A" * 32,
                    }
                }
            )
        }
        instance, updates = self._instance(meta)
        instance.set_playlist("playlist_one")
        self.assertEqual(len(updates), 1)
        record = json.loads(updates[0]["Default:MatchmakingInfo_j"])
        island = json.loads(record["MatchmakingInfo"]["islandSelection"]["island"])
        self.assertEqual(island["LinkId"], "playlist_one")


class SessionSaveTest(unittest.TestCase):
    def test_saved_file_is_private_and_leaves_no_temp(self):
        with tempfile.TemporaryDirectory() as tmp:
            target = Path(tmp) / "session.json"
            leader.Session({"account_id": "a", "access_token": "t"}, target).save()
            self.assertEqual(stat.S_IMODE(target.stat().st_mode), 0o600)
            self.assertEqual(sorted(p.name for p in Path(tmp).iterdir()), ["session.json"])

    def test_a_chmod_failure_fails_before_replace(self):
        with tempfile.TemporaryDirectory() as tmp:
            target = Path(tmp) / "session.json"
            target.write_text("old", encoding="utf-8")
            with mock.patch.object(leader.os, "fchmod", side_effect=OSError("no chmod")):
                with self.assertRaises(leader.LeaderError):
                    leader.Session({"account_id": "a", "access_token": "t"}, target).save()
            self.assertEqual(target.read_text(encoding="utf-8"), "old")
            self.assertEqual(sorted(p.name for p in Path(tmp).iterdir()), ["session.json"])


class RedirectTest(unittest.TestCase):
    def _redirect(self, old_url, new_url):
        handler = leader._SafeRedirectHandler()
        req = urllib.request.Request(old_url, headers={"Authorization": "Bearer secret"})
        return handler.redirect_request(req, None, 302, "Found", {}, new_url)

    def _has_auth(self, request):
        return any(key.lower() == "authorization" for key in request.headers)

    def test_authorization_is_kept_on_the_same_origin(self):
        redirected = self._redirect("https://a.example/x", "https://a.example/y")
        self.assertTrue(self._has_auth(redirected))

    def test_authorization_is_removed_on_host_port_or_scheme_change(self):
        self.assertFalse(self._has_auth(self._redirect("https://a.example/x", "https://b.example/y")))
        self.assertFalse(
            self._has_auth(self._redirect("https://a.example/x", "https://a.example:8443/y"))
        )
        self.assertFalse(
            self._has_auth(self._redirect("http://a.example/x", "https://a.example/y"))
        )

    def test_https_to_http_is_refused(self):
        self.assertIsNone(self._redirect("https://a.example/x", "http://a.example/y"))


if __name__ == "__main__":
    unittest.main()
