"""Focused tests for the Audit 21 fixes in mode-launch."""

from __future__ import annotations

import os
import stat
import unittest

from modelaunch import live
from tests.test_live import PartyCase


class RaceLogPrivacyTests(PartyCase):
    def test_the_log_does_not_hold_the_raw_account_id(self) -> None:
        done = self.run_live()
        self.assertTrue(done.ok, done.reason)
        text = self.log_text()
        self.assertIn("account=present", text)
        self.assertNotIn(self.launcher().session.account_id, text)

    def test_the_log_is_created_with_private_permissions(self) -> None:
        live.LiveLog(self.log_path)("hello")
        mode = stat.S_IMODE(os.stat(self.log_path).st_mode)
        self.assertEqual(mode, 0o600)
