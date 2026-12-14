"""FA11y's Epic Games sign-in, for the app's in-app browser.

This copies FA11y's sign-in flow (``lib/guis/epic_browser_login.py``, FA11y's
``overhaul`` branch) instead of the old paste-a-code flow:

* The browser starts on Epic's sign-in page (``https://www.epicgames.com/id/login``). 1.0.50
  started on ``https://accounts.epicgames.com/fnauth`` instead, but that address answers with a
  redirect to the sign-in page and a different Epic client id, and it made the page blank in the
  app's browser.
* Once the user is signed in, the app asks Epic's redirect page
  (``https://www.epicgames.com/id/api/redirect?clientId=<id>&responseType=code``) for the code.
  That page answers with a small JSON document holding ``authorizationCode`` and ``redirectUrl``.
* The ask is a once-per-page rule (FA11y's ``_redirect_requested``), not a budget spent across the
  whole sign-in: the sign-in pages can never use up the try that the code page needs. It is armed
  again only when a sign-in page loads, and two automatic ways back (FA11y's
  ``MAX_AUTO_ATTEMPTS``) still stop a loop.
* A reply with a null code and an Epic redirect is followed once (FA11y's ``_followed``). A reply
  with a null code and no usable redirect means the browser is not signed in to Fortnite: the app
  says so and puts the sign-in page back (FA11y's ``_return_to_login_if_needed``), and the ask is
  held until the person is back on a sign-in page.

``fa11y_epic/epic_redirect.py`` is FA11y's ``lib/utilities/epic_redirect.py``. It reads Epic's
reply as page text, as page source (the JSON may sit inside ``<pre>`` or be formatted by the
browser), or as a code on Fortnite's own redirect.

The Kotlin side only loads URLs and hands each page back here, so all of the tricky reading stays
in the code that is tested on the desktop.
"""

from __future__ import annotations

import json
import urllib.parse
from typing import Optional

from fa11y_epic.epic_redirect import (FNAUTH_URL, code_from_auth_url, is_fnauth_page,
                                      is_login_page, is_redirect_endpoint,
                                      parse_redirect_response, safe_url)

CLIENT_ID = "ec684b8c687f479fadea3cb2ad83f5c6"
LOGIN_URL = "https://www.epicgames.com/id/login"
ACCOUNT_URL = "https://www.epicgames.com/account/personal"
REDIRECT_URL = f"https://www.epicgames.com/id/api/redirect?clientId={CLIENT_ID}&responseType=code"

# How long the browser keeps reading Epic's reply after asking for a code, and how long it waits
# for the page to report that it has loaded before reading it anyway (FA11y's timings).
REDIRECT_WAIT_SECONDS = 8.0
REDIRECT_LOADED_GRACE = 4.0

# Epic's pages can look signed in before the sign in is done, so only this many automatic ways
# back are made (the same limit as FA11y).
MAX_AUTO_ATTEMPTS = 2
NOT_SIGNED_IN = ("Epic says you are not signed in to Fortnite yet. Sign in on the page, "
                 "then try again.")

# The pages FA11y treats as "signed in" (``_is_logged_in_url``).
_LOGGED_IN_MARKERS = (
    "epicgames.com/account",
    "epicgames.com/store",
    "epicgames.com/id/logout",
    "fortnite.com",
    "store.epicgames.com",
    "launcher.store.epicgames.com",
)

_auto_attempts = 0
_auto_hold = False
_redirect_requested = False
_followed: set[str] = set()


def reset() -> None:
    """Start a new sign-in: forget the tries and the redirects already followed."""
    global _auto_attempts, _auto_hold, _redirect_requested
    _auto_attempts = 0
    _auto_hold = False
    _redirect_requested = False
    _followed.clear()


def start_urls() -> str:
    """Where to start, and the page that answers with the code.

    The start page is Epic's sign-in page: it is the page ``fnauth`` sends a signed-out browser
    to, so the browser ends there anyway, and it is the page with the form to fill in.
    """
    reset()
    return json.dumps({"ok": True, "login": LOGIN_URL, "redirect": REDIRECT_URL,
                       "fnauth": FNAUTH_URL})


def _epic_url(url: str) -> bool:
    parsed = urllib.parse.urlparse(url or "")
    host = parsed.hostname or ""
    return parsed.scheme == "https" and (host == "epicgames.com" or host.endswith(".epicgames.com"))


def is_logged_in_url(url: str) -> bool:
    """True on a page that shows the browser is signed in (FA11y's ``_is_logged_in_url``)."""
    if is_fnauth_page(url):
        return True
    lowered = (url or "").lower()
    if "epicgames.com/id/login" in lowered:
        return False
    return any(marker in lowered for marker in _LOGGED_IN_MARKERS)


def _reply(url: str, text: str, source: str) -> str:
    """One finished page: what the app should do next."""
    global _auto_attempts, _auto_hold, _redirect_requested

    page = safe_url(url)

    # 1. A code in Fortnite's own redirect is the sign-in itself.
    code = code_from_auth_url(url)
    if code:
        return json.dumps({"ok": True, "action": "code", "code": code, "page": page})

    # 2. Epic's redirect page: read the reply before deciding anything else.
    if is_redirect_endpoint(url):
        reply = parse_redirect_response(text or "", source or "")
        if reply is None:
            # Nothing readable yet. The page may fill the answer in late, so keep reading it.
            return json.dumps({"ok": True, "action": "wait", "page": page})
        if reply.code:
            return json.dumps({"ok": True, "action": "code", "code": reply.code, "page": page})
        destination = (reply.destination or "").strip()
        if destination and _epic_url(destination) and destination not in _followed:
            # An intermediate redirect may still reuse the saved browser session, and a
            # browser signed in on Epic's site alone is sent back to the sign-in page.
            _followed.add(destination)
            return json.dumps({"ok": True, "action": "load", "url": destination,
                               "message": NOT_SIGNED_IN, "page": page})
        # Epic answered, and it named no usable code: the browser is not signed in to Fortnite.
        _auto_hold = True
        return json.dumps({"ok": True, "action": "stop", "message": NOT_SIGNED_IN,
                           "url": LOGIN_URL, "page": page})

    # 3. Back on a sign-in page: whatever signed-in page comes next is a real sign in.
    if is_login_page(url):
        _auto_hold = False
        _auto_attempts = 0
        _redirect_requested = False
        return json.dumps({"ok": True, "action": "wait", "page": page})

    # 4. A page that shows the browser is signed in: ask for the code, once for this page.
    if is_logged_in_url(url):
        if _auto_hold or _redirect_requested or _auto_attempts >= MAX_AUTO_ATTEMPTS:
            return json.dumps({"ok": True, "action": "wait", "page": page})
        _redirect_requested = True
        _auto_attempts += 1
        return json.dumps({"ok": True, "action": "load", "url": REDIRECT_URL, "page": page})

    # 5. Every other page, including the sign-in page, waits for the person.
    return json.dumps({"ok": True, "action": "wait", "page": page})


def read_page(url: str, text: str, source: str) -> str:
    """A page the browser finished loading: take the code, go on, or wait.

    ``action`` is ``code`` (sign in with ``code``), ``load`` (go to ``url``),
    ``wait`` (let the user carry on), or ``stop`` (say ``message`` and go back to ``url``).
    """
    try:
        return _reply(url, text, source)
    except Exception:  # noqa: BLE001 - a broken page must not break sign-in
        return json.dumps({"ok": True, "action": "wait", "page": safe_url(url)})


def describe_failure(detail: Optional[str] = None) -> str:
    """The sentence to show when Epic refuses the code."""
    reason = (detail or "").strip()
    if not reason:
        return "Epic did not give a sign-in code. Try again."
    return f"Epic refused the sign-in code: {reason}"
