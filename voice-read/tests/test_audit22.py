"""Focused tests for the Audit 22 fixes in voice-read."""

import unittest
import urllib.request
from unittest import mock

from voiceread import api, auth, net
from voiceread.errors import AuthError, VoiceReadError
from voiceread.session import Session, session_from_token_reply


class SessionTrimTest(unittest.TestCase):
    def test_reply_token_fields_are_trimmed_and_blank_is_missing(self):
        previous = Session(refresh_token="old-refresh", account_id="old-account")
        session = session_from_token_reply(
            {
                "refresh_token": "   ",
                "access_token": "  access  ",
                "account_id": "  ",
            },
            previous=previous,
        )
        self.assertEqual(session.access_token, "access")
        self.assertEqual(session.refresh_token, "old-refresh")
        self.assertEqual(session.account_id, "old-account")


class AuthBlankTokenTest(unittest.TestCase):
    def test_a_blank_access_token_reply_is_refused(self):
        client = auth.Auth(secret="secret")
        with mock.patch.object(auth.net, "request_json", return_value={"access_token": "   "}):
            with self.assertRaises(AuthError):
                client._token({"grant_type": "authorization_code"})

    def test_a_blank_saved_refresh_token_is_missing(self):
        client = auth.Auth(secret="secret")
        with self.assertRaises(AuthError):
            client.refresh(Session(refresh_token="   "))


class NamesForContinueTest(unittest.TestCase):
    def _reader(self, get):
        reader = object.__new__(api.Reader)
        reader._names = {}
        reader.hosts = {"account": "https://account.test"}
        reader._get = get
        return reader

    def test_a_non_list_batch_does_not_stop_later_batches(self):
        ids = [f"id{i}" for i in range(101)]
        calls = []

        def get(url):
            calls.append(url)
            if len(calls) == 1:
                return 42
            return [{"id": "id100", "displayName": "Last"}]

        names = self._reader(get).names_for(ids)
        self.assertEqual(len(calls), 2)
        self.assertEqual(names["id100"], "Last")

    def test_a_failed_batch_does_not_stop_later_batches(self):
        ids = [f"id{i}" for i in range(101)]
        calls = []

        def get(url):
            calls.append(url)
            if len(calls) == 1:
                raise VoiceReadError("failed")
            return [{"id": "id100", "displayName": "Last"}]

        names = self._reader(get).names_for(ids)
        self.assertEqual(len(calls), 2)
        self.assertEqual(names["id100"], "Last")


class RedirectTest(unittest.TestCase):
    def _redirect(self, old_url, new_url):
        handler = net._SafeRedirectHandler()
        req = urllib.request.Request(old_url, headers={"Authorization": "Bearer secret"})
        return handler.redirect_request(req, None, 302, "Found", {}, new_url)

    def test_authorization_is_kept_only_on_the_same_origin(self):
        kept = self._redirect("https://a.example/x", "https://a.example/y")
        self.assertTrue(any(k.lower() == "authorization" for k in kept.headers))
        stripped = self._redirect("https://a.example/x", "https://b.example/y")
        self.assertFalse(any(k.lower() == "authorization" for k in stripped.headers))

    def test_https_to_http_is_refused(self):
        self.assertIsNone(self._redirect("https://a.example/x", "http://a.example/y"))


if __name__ == "__main__":
    unittest.main()
