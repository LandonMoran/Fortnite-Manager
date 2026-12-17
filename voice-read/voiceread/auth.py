"""Epic sign-in: one authorization code, then the refresh token.

No function in this file prints a token. Tokens only travel into the private
session file and into request headers.
"""

from __future__ import annotations

import base64
import os
import time
from urllib.parse import quote

from . import net, routes
from .errors import AuthError, VoiceReadError
from .session import Session, session_from_token_reply

CLIENT_ID = "ec684b8c687f479fadea3cb2ad83f5c6"
# Epic's public Fortnite client secret. It ships inside the game and is already
# published in this repository's FortniteCloudSettingsSync.py, so it is not a
# private value. Set EPIC_CLIENT_SECRET to use a different client.
CLIENT_SECRET = "e1f31c211f28413186262d37a13fc84d"
TOKEN_TYPE = "eg1"
LOGIN_URL = "https://www.epicgames.com/id/login"
REDIRECT_URL = ("https://www.epicgames.com/id/api/redirect"
                f"?clientId={CLIENT_ID}&responseType=code")


def sign_in_url() -> str:
    """The address that shows the sign-in code once Epic is signed in."""
    return f"{LOGIN_URL}?redirectUrl={quote(REDIRECT_URL, safe='')}"


class Auth:
    """Talks to Epic's token endpoint only."""

    def __init__(self, clock=time.time, secret: str | None = None,
                 token_url: str = routes.TOKEN_URL) -> None:
        self.clock = clock
        self.secret = secret or os.environ.get("EPIC_CLIENT_SECRET", "").strip() or CLIENT_SECRET
        self.token_url = token_url

    def _basic(self) -> str:
        raw = f"{CLIENT_ID}:{self.secret}".encode("utf-8")
        return "basic " + base64.b64encode(raw).decode("ascii")

    def _token(self, form: dict) -> dict:
        reply = net.request_json(
            self.token_url,
            method="POST",
            headers={"Authorization": self._basic(),
                     "Content-Type": "application/x-www-form-urlencoded"},
            form=form,
        )
        token = reply.get("access_token") if isinstance(reply, dict) else None
        if not isinstance(token, str) or not token.strip():
            raise AuthError("Epic did not return a token.")
        return reply

    def login_with_code(self, code: str) -> Session:
        code = (code or "").strip()
        if not code:
            raise AuthError("There is no sign-in code.")
        try:
            reply = self._token({"grant_type": "authorization_code", "code": code,
                                 "token_type": TOKEN_TYPE})
        except VoiceReadError as err:
            raise AuthError(f"Epic refused the sign-in code, so ask for a new one. {err}",
                            status=err.status) from None
        return session_from_token_reply(reply, now=self.clock())

    def refresh(self, session: Session) -> Session:
        if not isinstance(session.refresh_token, str) or not session.refresh_token.strip():
            raise AuthError("There is no saved sign-in. Run login again.")
        try:
            reply = self._token({"grant_type": "refresh_token",
                                 "refresh_token": session.refresh_token,
                                 "token_type": TOKEN_TYPE})
        except VoiceReadError as err:
            raise AuthError(f"Epic refused the saved sign-in, so run login again. {err}",
                            status=err.status) from None
        return session_from_token_reply(reply, previous=session, now=self.clock())
