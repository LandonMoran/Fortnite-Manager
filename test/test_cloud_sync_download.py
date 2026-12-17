"""Tests for the cloud settings sync download message. No GUI and no network."""

import json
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

    def test_pasted_json_with_non_string_fields_is_refused(self):
        app = object.__new__(sync.FortniteCloudApp)
        self.assertIsNone(app.extract_code_from_url('{"authorizationCode": 123}'))
        self.assertIsNone(app.extract_code_from_url('{"authorizationCode": ["x"]}'))
        self.assertIsNone(app.extract_code_from_url('{"redirectUrl": 123}'))
        self.assertIsNone(app.extract_code_from_url('{"redirectUrl": {"code=": 1}}'))
        self.assertIsNone(app.extract_code_from_url(12345))
        self.assertEqual(
            app.extract_code_from_url(json.dumps({"authorizationCode": "A" * 30})),
            "A" * 30,
        )
        self.assertEqual(
            app.extract_code_from_url(json.dumps({
                "redirectUrl": "https://example.com/?code=ABCDEFGHIJKLMNOPQRSTUVWXYZ"
            })),
            "ABCDEFGHIJKLMNOPQRSTUVWXYZ",
        )

    def test_file_names_cannot_escape_the_chosen_folder(self):
        auth = sync.EpicGamesAuth()
        auth.access_token = "test-token"
        auth.account_id = "test-account"
        cloud = sync.FortniteCloudStorage(auth)
        self.assertTrue(cloud.is_file_allowed("ClientSettings.sav"))
        for name in ("../ClientSettings.sav", "..", ".", "sub/ClientSettings.sav",
                     "sub\\ClientSettings.sav", "", 123):
            self.assertFalse(cloud.is_file_allowed(name), name)
        with tempfile.TemporaryDirectory() as folder:
            target = os.path.join(folder, "evil.sav")
            with mock.patch.object(sync.requests, "get", create=True) as get:
                ok, message = cloud.download_file("../evil.sav", target)
            self.assertFalse(ok)
            self.assertIn("restricted", message)
            get.assert_not_called()

    def test_every_request_uses_a_timeout(self):
        auth = sync.EpicGamesAuth()
        auth.access_token = "test-token"
        auth.account_id = "test-account"
        cloud = sync.FortniteCloudStorage(auth)
        response = mock.Mock()
        response.status_code = 200
        response.raise_for_status.return_value = None
        response.json.return_value = {
            "access_token": "test-token",
            "account_id": "test-account",
            "files": [],
        }
        response.content = b"hello"
        with tempfile.TemporaryDirectory() as folder:
            target = os.path.join(folder, "ClientSettings.sav")
            source = os.path.join(folder, "source.sav")
            with open(source, "wb") as handle:
                handle.write(b"hello")
            with mock.patch.object(sync.requests, "post", create=True, return_value=response) as post, \
                    mock.patch.object(sync.requests, "get", create=True, return_value=response) as get, \
                    mock.patch.object(sync.requests, "put", create=True, return_value=response) as put, \
                    mock.patch.object(sync.requests, "delete", create=True, return_value=response) as delete:
                auth.exchange_code_login("code")
                auth.verify_token()
                cloud.list_files()
                cloud.download_file("ClientSettings.sav", target)
                with mock.patch.object(cloud, "list_files", return_value=(True, "Found 0 files", [])):
                    cloud.upload_file(source, "ClientSettings.sav")
                cloud.delete_file("ClientSettings.sav")
        for call in (post, get, put, delete):
            self.assertTrue(call.called, call)
            for entry in call.call_args_list:
                self.assertEqual(entry.kwargs.get("timeout"), sync.REQUEST_TIMEOUT)

    def test_a_timed_out_request_is_a_failed_download(self):
        auth = sync.EpicGamesAuth()
        auth.access_token = "test-token"
        auth.account_id = "test-account"
        cloud = sync.FortniteCloudStorage(auth)
        with tempfile.TemporaryDirectory() as folder:
            target = os.path.join(folder, "ClientSettings.sav")
            with mock.patch.object(sync.requests, "get", create=True,
                                   side_effect=sync.requests.RequestException("timed out")):
                ok, message = cloud.download_file("ClientSettings.sav", target)
            self.assertFalse(ok)
            self.assertIn("Download failed", message)

    def test_colon_and_control_characters_are_not_allowed_in_names(self):
        auth = sync.EpicGamesAuth()
        auth.access_token = "test-token"
        auth.account_id = "test-account"
        cloud = sync.FortniteCloudStorage(auth)
        for name in ("C:evil.sav", "a\x00b.sav", "line\nbreak.sav", "tab\tname.sav"):
            self.assertFalse(cloud.is_file_allowed(name), repr(name))
        with tempfile.TemporaryDirectory() as folder:
            target = os.path.join(folder, "evil.sav")
            with mock.patch.object(sync.requests, "get", create=True) as get:
                ok, message = cloud.download_file("C:evil.sav", target)
            self.assertFalse(ok)
            self.assertIn("restricted", message)
            get.assert_not_called()

    def test_a_failed_save_keeps_the_old_file_and_leaves_no_temp_file(self):
        auth = sync.EpicGamesAuth()
        auth.access_token = "test-token"
        auth.account_id = "test-account"
        cloud = sync.FortniteCloudStorage(auth)
        response = mock.Mock()
        response.content = b"new contents"
        response.raise_for_status.return_value = None
        with tempfile.TemporaryDirectory() as folder:
            target = os.path.join(folder, "ClientSettings.sav")
            with open(target, "wb") as handle:
                handle.write(b"old contents")
            with mock.patch.object(sync.requests, "get", return_value=response), \
                    mock.patch.object(sync.os, "replace", side_effect=OSError("disk full")):
                ok, message = cloud.download_file("ClientSettings.sav", target)
            self.assertFalse(ok)
            self.assertIn("Failed to save", message)
            with open(target, "rb") as handle:
                self.assertEqual(handle.read(), b"old contents")
            self.assertEqual(os.listdir(folder), ["ClientSettings.sav"])

    def test_download_all_skips_unsafe_names_without_crashing(self):
        auth = sync.EpicGamesAuth()
        auth.access_token = "test-token"
        auth.account_id = "test-account"
        app = object.__new__(sync.FortniteCloudApp)
        app.cloud = sync.FortniteCloudStorage(auth)
        app.cloud_files = [
            {"uniqueFilename": "ok.sav"},
            {"uniqueFilename": "C:evil.sav"},
            {"uniqueFilename": "../escape.sav"},
            {"uniqueFilename": "bad\x00name.sav"},
        ]
        with tempfile.TemporaryDirectory() as folder:
            with mock.patch.object(sync.wx, "CallAfter", create=True) as call_after, \
                    mock.patch.object(app.cloud, "download_file",
                                      return_value=(True, "ok")) as download:
                app.do_download_all_files(folder)
            called_paths = [call.args[1] for call in download.call_args_list]
            self.assertEqual(called_paths, [os.path.join(folder, "ok.sav")])
            final = [call.args for call in call_after.call_args_list if call.args and call.args[0] == app.after_download_all]
            self.assertEqual(final, [(app.after_download_all, 4, 1, 3)])


class _FakeButton:
    def __init__(self):
        self.enabled = True

    def Enable(self, *_args):
        self.enabled = True

    def Disable(self):
        self.enabled = False


class _FakeList:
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


def _app_for_auth_tests():
    auth = sync.EpicGamesAuth()
    auth.access_token = "new-token"
    auth.account_id = "new-account"
    app = object.__new__(sync.FortniteCloudApp)
    app.auth = auth
    app.cloud = sync.FortniteCloudStorage(auth)
    app.cloud_files = [{"uniqueFilename": "old.sav"}]
    app._file_list_generation = 5
    app.files_list = _FakeList()
    app.download_btn = _FakeButton()
    app.download_all_btn = _FakeButton()
    app.delete_btn = _FakeButton()
    app.refresh_btn = _FakeButton()
    app.upload_btn = _FakeButton()
    app.log_status = lambda _message: None
    return app


class AccountSwitchFileListTest(unittest.TestCase):
    def test_new_sign_in_clears_old_files_and_disables_actions(self):
        app = _app_for_auth_tests()
        app.on_refresh_files = mock.Mock()
        app.after_authenticate(True, "ok")
        self.assertEqual(app.cloud_files, [])
        self.assertEqual(app.files_list.items, [])
        self.assertFalse(app.download_btn.enabled)
        self.assertFalse(app.download_all_btn.enabled)
        self.assertFalse(app.delete_btn.enabled)
        self.assertEqual(app._file_list_generation, 6)
        app.on_refresh_files.assert_called_once_with(None)

    def test_starting_a_new_sign_in_clears_the_old_list_before_auth(self):
        app = _app_for_auth_tests()
        app.auth_code_input = mock.Mock()
        app.auth_code_input.GetValue.return_value = "A" * 30
        with mock.patch.object(sync.threading, "Thread") as thread_cls:
            app.on_authenticate(None)
        self.assertEqual(app.cloud_files, [])
        self.assertEqual(app.files_list.items, [])
        self.assertEqual(app._file_list_generation, 6)
        self.assertFalse(app.delete_btn.enabled)
        self.assertFalse(app.download_btn.enabled)
        self.assertFalse(app.download_all_btn.enabled)
        thread_cls.assert_called_once()

    def test_old_list_result_is_discarded_after_auth_change(self):
        app = _app_for_auth_tests()
        logs = []
        app.log_status = logs.append
        # The auth change already cleared the list and advanced the generation.
        app._clear_file_list_for_auth_change()
        app.after_list_files(
            True, "Found 1 files", [{"uniqueFilename": "old.sav"}],
            generation=5, account="new-account",
        )
        self.assertEqual(app.cloud_files, [])
        self.assertEqual(app.files_list.items, [])
        self.assertEqual(logs, [])

    def test_list_result_for_another_account_is_discarded(self):
        app = _app_for_auth_tests()
        logs = []
        app.log_status = logs.append
        app.cloud_files = []
        app.files_list.items = []
        app.after_list_files(
            True, "Found 1 files", [{"uniqueFilename": "old.sav"}],
            generation=5, account="old-account",
        )
        self.assertEqual(app.cloud_files, [])
        self.assertEqual(logs, [])

    def test_old_account_workers_stop_after_auth_switch(self):
        app = _app_for_auth_tests()
        app.cloud = mock.Mock()
        app.cloud.is_file_allowed.return_value = True
        app.cloud_files = [{"uniqueFilename": "old.sav"}]
        with tempfile.TemporaryDirectory() as folder:
            source = os.path.join(folder, "old.sav")
            with open(source, "wb") as handle:
                handle.write(b"old")
            with mock.patch.object(sync.wx, "CallAfter", create=True) as call_after:
                app.do_download_file("old.sav", os.path.join(folder, "old.sav"), 5, "old-account")
                app.do_download_all_files(folder, 5, "old-account")
                app.do_upload_files([source], 5, "old-account")
                app.do_delete_file("old.sav", 5, "old-account")
            app.cloud.download_file.assert_not_called()
            app.cloud.upload_file.assert_not_called()
            app.cloud.delete_file.assert_not_called()
            call_after.assert_not_called()

    def test_list_worker_tags_its_result_with_generation_and_account(self):
        app = _app_for_auth_tests()
        app.filter_restricted = True
        app.cloud = mock.Mock()
        app.cloud.list_files.return_value = (
            True, "Found 1 files", [{"uniqueFilename": "a.sav"}],
        )
        with mock.patch.object(sync.wx, "CallAfter", create=True) as call_after:
            app.do_list_files()
        call_after.assert_called_once_with(
            app.after_list_files, True, "Found 1 files",
            [{"uniqueFilename": "a.sav"}], 5, "new-account",
        )


if __name__ == "__main__":
    unittest.main()
