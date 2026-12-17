"""Truncated HTTP replies become one clear error, with no traceback."""

import http.client
import unittest
import urllib.error
import urllib.request
from unittest import mock

from modelaunch import net
from modelaunch.errors import ModeLaunchError


class _TruncatedReply:
    def __enter__(self):
        return self

    def __exit__(self, *args):
        return False

    def read(self):
        raise http.client.IncompleteRead(b"partial")


class _TruncatedHTTPError(urllib.error.HTTPError):
    def read(self):
        raise http.client.IncompleteRead(b"partial")


class TruncatedReplyTest(unittest.TestCase):
    def test_a_truncated_success_reply_is_one_line(self):
        with mock.patch.object(urllib.request, "urlopen", return_value=_TruncatedReply()):
            with self.assertRaises(ModeLaunchError) as found:
                net.request_json("https://example.test/path")
        message = str(found.exception)
        self.assertIn("Epic could not be reached", message)
        self.assertNotIn("\n", message)
        self.assertNotIn("Traceback", message)

    def test_a_truncated_error_reply_is_still_the_http_status(self):
        error = _TruncatedHTTPError("https://example.test/path", 500, "bad", {}, None)
        with mock.patch.object(urllib.request, "urlopen", side_effect=error):
            with self.assertRaises(ModeLaunchError) as found:
                net.request_json("https://example.test/path")
        message = str(found.exception)
        self.assertIn("code 500", message)
        self.assertNotIn("\n", message)


if __name__ == "__main__":
    unittest.main()
