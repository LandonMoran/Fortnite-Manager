"""Focused tests for the Audit 23 fixes in modetest."""

import json
import urllib.request

import pytest

from modetest import launch_mode as lm
from modetest import select_island as tool


def _redirect(handler_cls, old_url, new_url):
    handler = handler_cls()
    req = urllib.request.Request(old_url, headers={"Authorization": "Bearer secret"})
    return handler.redirect_request(req, None, 302, "Found", {}, new_url)


def _has_auth(request):
    return any(key.lower() == "authorization" for key in request.headers)


def test_launch_mode_redirect_keeps_and_strips_authorization():
    kept = _redirect(lm._SafeRedirectHandler, "https://a.example/x", "https://a.example/y")
    assert _has_auth(kept)
    stripped = _redirect(lm._SafeRedirectHandler, "https://a.example/x", "https://b.example/y")
    assert not _has_auth(stripped)
    assert _redirect(lm._SafeRedirectHandler, "https://a.example/x", "http://a.example/y") is None


def test_launch_mode_refuses_redirect_with_malformed_port():
    assert _redirect(lm._SafeRedirectHandler, "https://a.example/x", "https://a.example:bad/y") is None


def test_stale_revision_prefers_current_number_not_numeric_error_code():
    body = json.dumps(
        {
            "errorCode": "errors.com.epicgames.social.party.stale_revision",
            "errorMessage": "Provided revision [7] does not match the current one [12].",
            "numericErrorCode": 51018,
            "originatingService": "party",
            "intent": "prod",
        }
    )
    assert tool._revision_from_error(body) == 12


def test_stale_revision_reads_json_revision_and_ignores_51018_only_body():
    body = json.dumps(
        {
            "errorCode": "errors.com.epicgames.social.party.stale_revision",
            "numericErrorCode": 51018,
            "revision": 9,
        }
    )
    assert tool._revision_from_error(body) == 9
    only_code = json.dumps(
        {
            "errorCode": "errors.com.epicgames.social.party.stale_revision",
            "numericErrorCode": 51018,
        }
    )
    assert tool._revision_from_error(only_code) is None


def test_validate_party_refuses_non_finite_revisions():
    for value in (float("inf"), float("-inf"), float("nan")):
        with pytest.raises(tool.ToolError):
            tool._validate_party({"id": "p1", "revision": value})


def test_select_island_refuses_redirect_with_malformed_port():
    assert _redirect(tool._SafeRedirectHandler, "https://a.example/x", "https://a.example:bad/y") is None


def test_present_null_current_and_members_are_refused_not_absent():
    with pytest.raises(tool.ToolError):
        tool.summarise({"current": None}, "me")
    with pytest.raises(tool.ToolError):
        tool.summarise({"current": [{"id": "p1", "revision": 1, "members": None}]}, "me")
    # A missing key is still absent.
    assert tool.summarise({}, "me") == (None, [])


def test_path_ids_are_quoted_and_blank_is_refused():
    assert tool._quote_path("a/b?c#d", "id") == "a%2Fb%3Fc%23d"
    with pytest.raises(tool.ToolError):
        tool._quote_path("   ", "id")
    with pytest.raises(tool.ToolError):
        tool._quote_path(None, "id")
