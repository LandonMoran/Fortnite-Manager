"""Focused tests for the Audit 22 redirect fix in modetest."""

import urllib.request

from modetest import select_island as tool


def _redirect(old_url, new_url):
    handler = tool._SafeRedirectHandler()
    req = urllib.request.Request(old_url, headers={"Authorization": "Bearer secret"})
    return handler.redirect_request(req, None, 302, "Found", {}, new_url)


def _has_auth(request):
    return any(key.lower() == "authorization" for key in request.headers)


def test_authorization_is_kept_only_on_the_same_origin():
    assert _has_auth(_redirect("https://a.example/x", "https://a.example/y"))
    assert not _has_auth(_redirect("https://a.example/x", "https://b.example/y"))
    assert not _has_auth(_redirect("https://a.example/x", "https://a.example:8443/y"))


def test_https_to_http_is_refused():
    assert _redirect("https://a.example/x", "http://a.example/y") is None
