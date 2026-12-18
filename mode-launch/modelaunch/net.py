"""One small HTTP helper.

It sends ``GET`` reads, the token ``POST``, and the one launch-link ``POST``.
It sends nothing else.
"""

from __future__ import annotations

import http.client
import json
import urllib.error
import urllib.parse
import urllib.request

from .errors import ModeLaunchError, redact

USER_AGENT = "mode-launch/1.0 (spoken Fortnite mode helper)"
TIMEOUT_SECONDS = 20


class _SafeRedirectHandler(urllib.request.HTTPRedirectHandler):
    """Keep Authorization only on the same origin, and never downgrade to HTTP."""

    def redirect_request(self, req, fp, code, msg, headers, newurl):
        old = urllib.parse.urlsplit(req.full_url)
        new = urllib.parse.urlsplit(newurl)
        if old.scheme.lower() == "https" and new.scheme.lower() != "https":
            return None
        redirected = super().redirect_request(req, fp, code, msg, headers, newurl)
        if redirected is None:
            return None

        def origin(parts):
            scheme = parts.scheme.lower()
            try:
                port = parts.port
            except ValueError:
                return None
            port = port or (443 if scheme == "https" else 80 if scheme == "http" else None)
            return (parts.hostname or "", port, scheme)

        old_origin = origin(old)
        new_origin = origin(new)
        if old_origin is None or new_origin is None:
            return None
        if old_origin != new_origin:
            for store in (redirected.headers, redirected.unredirected_hdrs):
                for key in list(store):
                    if key.lower() == "authorization":
                        del store[key]
        return redirected


def _install_safe_redirects() -> None:
    if not getattr(urllib.request, "_fortnite_safe_redirects", False):
        urllib.request.install_opener(urllib.request.build_opener(_SafeRedirectHandler()))
        urllib.request._fortnite_safe_redirects = True


_install_safe_redirects()


def request_json(url: str, *, method: str = "GET", headers: dict | None = None,
                 form: dict | None = None, json_body: dict | None = None,
                 timeout: int = TIMEOUT_SECONDS):
    """Send one request and return the decoded JSON body."""
    data = None
    all_headers = {"Accept": "application/json", "User-Agent": USER_AGENT}
    if form is not None:
        data = urllib.parse.urlencode(form).encode("utf-8")
        all_headers["Content-Type"] = "application/x-www-form-urlencoded"
    if json_body is not None:
        data = json.dumps(json_body).encode("utf-8")
        all_headers["Content-Type"] = "application/json"
    all_headers.update(headers or {})
    request = urllib.request.Request(url, data=data, headers=all_headers, method=method)
    try:
        with urllib.request.urlopen(request, timeout=timeout) as reply:
            body = reply.read().decode("utf-8", "replace")
    except urllib.error.HTTPError as err:
        try:
            detail = err.read().decode("utf-8", "replace")
        except (OSError, http.client.HTTPException):
            detail = ""
        raise ModeLaunchError(_message(method, err.code, detail), status=err.code) from None
    except urllib.error.URLError as err:
        raise ModeLaunchError(f"Epic could not be reached: {err.reason}") from None
    except OSError as err:
        raise ModeLaunchError(f"Epic could not be reached: {err}") from None
    except http.client.HTTPException as err:
        reason = " ".join(str(err).splitlines()) or err.__class__.__name__
        raise ModeLaunchError(f"Epic could not be reached: {reason}") from None
    if not body.strip():
        return {}
    try:
        return json.loads(body)
    except ValueError:
        raise ModeLaunchError(f"Epic sent a reply that is not JSON: {redact(body)[:200]}") from None


def _message(method: str, status: int, body: str) -> str:
    """The exact code, in plain words, then Epic's own detail."""
    detail = redact(body).strip()
    if len(detail) > 300:
        detail = detail[:300] + "..."
    label = "read" if method == "GET" else "change"
    hint = ""
    if status == 401:
        hint = " The sign-in has expired, so run login again."
    elif status == 403:
        hint = " Epic did not allow this for this sign-in."
    elif status == 404:
        hint = " Epic does not know it."
    elif status >= 500:
        hint = " Epic had a problem on its side."
    return f"Epic said no with code {status} to this {label}.{hint} {detail}".strip()
