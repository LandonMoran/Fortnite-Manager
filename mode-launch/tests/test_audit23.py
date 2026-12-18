"""Focused tests for the Audit 23 fixes in mode-launch."""

from __future__ import annotations

import os
import tempfile
import unittest
import urllib.request
from pathlib import Path

from modelaunch import live, net, party


class TimestampTest(unittest.TestCase):
    def test_superscript_digit_is_not_a_number(self):
        self.assertIsNone(party.parse_timestamp("\u00b2"))

    def test_one_second_later_returns_none_on_overflow(self):
        self.assertIsNone(party.one_second_later("9999-12-31T23:59:59.500Z"))


class LiveLogSymlinkTest(unittest.TestCase):
    def test_symlink_log_is_not_followed_or_chmodded(self):
        with tempfile.TemporaryDirectory() as tmp:
            target = Path(tmp) / "real.log"
            target.write_text("keep", encoding="utf-8")
            os.chmod(target, 0o644)
            link = Path(tmp) / "live.log"
            link.symlink_to(target)
            live.LiveLog(link)("one line")
            self.assertEqual(target.read_text(encoding="utf-8"), "keep")
            self.assertEqual(os.stat(target).st_mode & 0o777, 0o644)


class RedirectMalformedPortTest(unittest.TestCase):
    def test_malformed_port_refuses_redirect(self):
        handler = net._SafeRedirectHandler()
        req = urllib.request.Request("https://a.example/x", headers={"Authorization": "Bearer s"})
        self.assertIsNone(
            handler.redirect_request(req, None, 302, "Found", {}, "https://a.example:bad/y")
        )


if __name__ == "__main__":
    unittest.main()
