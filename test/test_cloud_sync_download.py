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

    def test_a_non_string_date_is_unknown(self):
        app = object.__new__(sync.FortniteCloudApp)
        self.assertEqual(app.format_date(12345), "Unknown")
        self.assertEqual(app.format_date(None), "Unknown")
        self.assertEqual(app.format_date("2026-01-01T12:00:00.000Z"),
                         "2026-01-01 12:00:00")

    def test_bad_lengths_do_not_crash_the_file_list(self):
        class FakeList:
            def __init__(self):
                self.items = []

            def DeleteAllItems(self):
                self.items = []

            def InsertItem(self, index, text):
                self.items.append([text])
                return index

            def SetItem(self, index, column, text):
                while len(self.items[index]) <= column:
                    self.items[index].append("")
                self.items[index][column] = text

        app = object.__new__(sync.FortniteCloudApp)
        app.files_list = FakeList()
        app.update_files_list([
            {"uniqueFilename": "a.sav", "length": None, "lastModified": 123},
            {"uniqueFilename": "b.sav", "length": "bad",
             "lastModified": "2026-01-01T12:00:00.000Z"},
            {"uniqueFilename": "c.sav", "length": -5},
        ])
        self.assertEqual([row[1] for row in app.files_list.items],
                         ["0 bytes", "0 bytes", "0 bytes"])
        self.assertEqual(app.files_list.items[0][2], "Unknown")
        self.assertEqual(app.files_list.items[1][2], "2026-01-01 12:00:00")

    def test_a_malformed_list_reply_is_a_failed_list(self):
        auth = sync.EpicGamesAuth()
        auth.access_token = "test-token"
        auth.account_id = "test-account"
        cloud = sync.FortniteCloudStorage(auth)
        response = mock.Mock()
        response.raise_for_status.return_value = None
        response.json.return_value = {"unexpected": []}

        with mock.patch.object(sync.requests, "get", return_value=response):
            ok, message, files = cloud.list_files()
        self.assertFalse(ok)
        self.assertIn("Unexpected", message)
        self.assertEqual(files, [])

    def test_upload_fails_when_the_file_list_fails(self):
        auth = sync.EpicGamesAuth()
        auth.access_token = "test-token"
        auth.account_id = "test-account"
        cloud = sync.FortniteCloudStorage(auth)
        with tempfile.TemporaryDirectory() as folder:
            source = os.path.join(folder, "ClientSettings.sav")
            with open(source, "wb") as handle:
                handle.write(b"hello")
            with mock.patch.object(cloud, "list_files",
                                   return_value=(False, "Failed to list cloud storage files", [])):
                with mock.patch.object(sync.requests, "put", create=True) as put:
                    ok, message = cloud.upload_file(source, "ClientSettings.sav")
            self.assertFalse(ok)
            self.assertIn("could not be checked", message)
            put.assert_not_called()

    def test_upload_fails_on_a_malformed_list_reply(self):
        auth = sync.EpicGamesAuth()
        auth.access_token = "test-token"
        auth.account_id = "test-account"
        cloud = sync.FortniteCloudStorage(auth)
        response = mock.Mock()
        response.raise_for_status.return_value = None
        response.json.return_value = {"files": [{"not_a_name": 1}]}
        with tempfile.TemporaryDirectory() as folder:
            source = os.path.join(folder, "ClientSettings.sav")
            with open(source, "wb") as handle:
                handle.write(b"hello")
            with mock.patch.object(sync.requests, "get", return_value=response):
                with mock.patch.object(sync.requests, "put", create=True) as put:
                    ok, message = cloud.upload_file(source, "ClientSettings.sav")
            self.assertFalse(ok)
            self.assertIn("could not be checked", message)
            put.assert_not_called()

    def test_upload_reports_a_replacement_when_the_list_succeeds(self):
        auth = sync.EpicGamesAuth()
        auth.access_token = "test-token"
        auth.account_id = "test-account"
        cloud = sync.FortniteCloudStorage(auth)
        response = mock.Mock()
        response.status_code = 204
        response.raise_for_status.return_value = None
        with tempfile.TemporaryDirectory() as folder:
            source = os.path.join(folder, "ClientSettings.sav")
            with open(source, "wb") as handle:
                handle.write(b"hello")
            with mock.patch.object(cloud, "list_files",
                                   return_value=(True, "Found 1 files", [{"uniqueFilename": "ClientSettings.sav"}])):
                with mock.patch.object(sync.requests, "put", create=True, return_value=response):
                    ok, message = cloud.upload_file(source, "ClientSettings.sav")
            self.assertTrue(ok, message)
            self.assertIn("Replaced", message)


if __name__ == "__main__":
    unittest.main()
