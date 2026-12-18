"""Audit 23 tests for mode_experiments redirect handling."""

import importlib.util
import unittest
import urllib.request
from pathlib import Path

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


if __name__ == "__main__":
    unittest.main()
