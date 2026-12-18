"""Audit 23 tests for mode_experiments redirect handling."""

import importlib.util
import json
import unittest
import urllib.request
from pathlib import Path
from unittest import mock

ROOT = Path(__file__).resolve().parent.parent


def _load(name, relative):
    spec = importlib.util.spec_from_file_location(name, ROOT / relative)
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


ME = _load("mode_experiments_audit23", "test/mode_experiments.py")


class RedirectMalformedPortTest(unittest.TestCase):
    def test_malformed_port_refuses_redirect(self):
        handler = ME._SafeRedirectHandler()
        req = urllib.request.Request("https://a.example/x", headers={"Authorization": "Bearer s"})
        self.assertIsNone(
            handler.redirect_request(req, None, 302, "Found", {}, "https://a.example:bad/y")
        )


class Audit24ModeExperimentsTest(unittest.TestCase):
    def _party(self, meta, config=None, members=None):
        party = {"id": "p1", "revision": 1, "meta": meta}
        if config is not None:
            party["config"] = config
        if members is not None:
            party["revision"] = 1
            party["members"] = members
        return party

    def test_present_null_current_members_config_are_refused(self):
        with mock.patch.object(ME, "call", return_value=(200, '{"current": null}')):
            with self.assertRaises(SystemExit):
                ME.get_party("token", "me")
        body = '{"current":[{"id":"p1","revision":1,"members":null}]}'
        with mock.patch.object(ME, "call", return_value=(200, body)):
            with self.assertRaises(SystemExit):
                ME.get_party("token", "me")
        with self.assertRaises(SystemExit):
            ME._party_config({"config": None})
        self.assertEqual(ME._party_config({}), {})

    def test_url_path_ids_are_quoted(self):
        self.assertEqual(
            ME.member_url({"id": "p/1?x#y"}, "a/b"),
            "/party/api/v1/Fortnite/parties/p%2F1%3Fx%23y/members/a%2Fb/meta",
        )
        seen = []

        def fake_call(token, method, path, body=None):
            seen.append(path)
            return 200, json.dumps({"current": [{
                "id": "p/1",
                "revision": 1,
                "members": [{"account_id": "a/b?c#d"}],
            }]})

        with mock.patch.object(ME, "call", side_effect=fake_call):
            ME.get_party("token", "a/b?c#d")
        self.assertEqual(
            seen,
            ["/party/api/v1/Fortnite/user/a%2Fb%3Fc%23d"],
        )

    def test_playlist_revision_must_be_a_present_whole_number(self):
        args = type("Args", (), {"link": "playlist_x", "region": "NA", "live": True})()
        session = {"access_token": "t", "account_id": "me"}
        bad_values = (..., True, False, float("inf"), float("nan"), 1.5, "3", None)
        for value in bad_values:
            info = {"playlistName": "old", "playlistRevision": 0}
            if value is ...:
                del info["playlistRevision"]
            else:
                info["playlistRevision"] = value
            party = self._party({
                ME.PMI: json.dumps({"PartyMatchmakingInfo": info}),
            }, config={})
            with mock.patch.object(ME, "get_party", return_value=party), \
                    mock.patch.object(ME, "print_state", lambda *a, **k: None), \
                    mock.patch.object(ME, "patch") as patch:
                with self.assertRaises(SystemExit, msg=repr(value)):
                    ME.cmd_party_matchmaking(args, session)
                patch.assert_not_called()

        info = {"playlistName": "old", "playlistRevision": 2}
        party = self._party({
            ME.PMI: json.dumps({"PartyMatchmakingInfo": info}),
        }, config={})
        calls = []
        with mock.patch.object(ME, "get_party", return_value=party), \
                mock.patch.object(ME, "print_state", lambda *a, **k: None), \
                mock.patch.object(ME, "watch", lambda *a, **k: None), \
                mock.patch.object(ME, "patch",
                                  side_effect=lambda token, url, body: calls.append((url, body)) or True):
            ME.cmd_party_matchmaking(args, session)
        self.assertEqual(len(calls), 1)
        self.assertEqual(calls[0][0], "/party/api/v1/Fortnite/parties/p1")
        sent = json.loads(calls[0][1]["meta"]["update"][ME.PMI])
        self.assertEqual(sent["PartyMatchmakingInfo"]["playlistRevision"], 3)


if __name__ == "__main__":
    unittest.main()
