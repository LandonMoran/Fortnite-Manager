"""Focused tests for the Audit 22 fixes in mode-launch."""

from __future__ import annotations

import unittest
import urllib.request
from unittest import mock

from modelaunch import auth, live, net
from modelaunch.errors import AuthError, ModeLaunchError
from modelaunch.session import Session, session_from_token_reply


class SessionTrimTest(unittest.TestCase):
    def test_reply_token_fields_are_trimmed_and_blank_is_missing(self):
        previous = Session(refresh_token="old-refresh", account_id="old-account")
        session = session_from_token_reply(
            {
                "refresh_token": "   ",
                "access_token": "  access  ",
                "account_id": "  ",
                "displayName": "Name",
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
        with mock.patch.object(auth.net, "request_json", return_value={"access_token": "ok"}):
            self.assertEqual(client._token({"grant_type": "authorization_code"})["access_token"], "ok")

    def test_a_blank_saved_refresh_token_is_missing(self):
        client = auth.Auth(secret="secret")
        with self.assertRaises(AuthError):
            client.refresh(Session(refresh_token="   "))


class RevisionTest(unittest.TestCase):
    def test_bad_revisions_raise_clean_errors(self):
        for value in (True, False, 3.5, float("inf"), float("nan"), "3"):
            with self.assertRaises(ModeLaunchError):
                live._revision(value)
        self.assertEqual(live._revision(7.0), 7)
        self.assertEqual(live._revision(None), 0)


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
