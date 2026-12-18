"""Focused tests for the Audit 23 fixes in voice-read."""

import unittest
import urllib.request

from voiceread import net


class RedirectMalformedPortTest(unittest.TestCase):
    def test_malformed_port_refuses_redirect(self):
        handler = net._SafeRedirectHandler()
        req = urllib.request.Request("https://a.example/x", headers={"Authorization": "Bearer s"})
        self.assertIsNone(
            handler.redirect_request(req, None, 302, "Found", {}, "https://a.example:bad/y")
        )


if __name__ == "__main__":
    unittest.main()
