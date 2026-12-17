"""Tests for the cloud settings sync download message. No GUI and no network."""

import os
import sys
import tempfile
import types
import unittest
from pathlib import Path
from unittest import mock

ROOT = Path(__file__).resolve().parent.parent
if str(ROOT) not in sys.path:
    sys.path.insert(0, str(ROOT))

# The sync tool imports wx for its GUI. The download method does not need it.
if "wx" not in sys.modules:
    try:
        import wx  # noqa: F401
    except ImportError:
        stub = types.ModuleType("wx")

        class Frame:
            pass

        stub.Frame = Frame
        sys.modules["wx"] = stub

if "requests" not in sys.modules:
    try:
        import requests  # noqa: F401
    except ImportError:
        requests_stub = types.ModuleType("requests")

        class RequestException(Exception):
            pass

        requests_stub.RequestException = RequestException
        requests_stub.get = lambda *args, **kwargs: None
        sys.modules["requests"] = requests_stub

import FortniteCloudSettingsSync as sync  # noqa: E402


class DownloadMessageTest(unittest.TestCase):
    def test_a_small_download_reports_its_byte_count(self):
        auth = sync.EpicGamesAuth()
        auth.access_token = "test-token"
        auth.account_id = "test-account"
        cloud = sync.FortniteCloudStorage(auth)
        response = mock.Mock()
        response.content = b"hello"
        response.raise_for_status.return_value = None

        with tempfile.TemporaryDirectory() as folder:
            target = os.path.join(folder, "ClientSettings.sav")
            with mock.patch.object(sync.requests, "get", return_value=response):
                ok, message = cloud.download_file("ClientSettings.sav", target)
            self.assertTrue(ok, message)
            self.assertIn("5 bytes", message)
            with open(target, "rb") as handle:
                self.assertEqual(handle.read(), b"hello")


if __name__ == "__main__":
    unittest.main()
