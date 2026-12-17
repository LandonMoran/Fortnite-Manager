"""A local fake Epic server for the tests.

It answers the Links mnemonic route, the two content-service launch routes and
the token endpoint on 127.0.0.1. Nothing here talks to Epic: the tests point
``MODE_LAUNCH_HOSTS`` at this server instead.
"""

from __future__ import annotations

import json
import threading
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import parse_qs, unquote, urlparse

ACCOUNT_ID = "5f38c3127c8f44f9b59ae33b095d60b0"

FRESH_ACCESS = "eg1~mock-access-token-000000000000000000"
FRESH_REFRESH = "eg1~mock-refresh-token-0000000000000000000"
ROTATED_ACCESS = "eg1~mock-access-token-rotated-000000000000"
ROTATED_REFRESH = "eg1~mock-refresh-token-rotated-0000000000"

VALID_CODE = "good-code"

# What the fake Links service knows, and the type of each link.
LINK_TYPES = {
    "playlist_blastberrynobuildsolo": "BR:Playlist",
    "experience_br": "valkyrie:application",
    "playlist_hypewhale": "BR:Playlist",
    "playlist_respawn_alt_minimobile": "BR:Playlist",
    "playlist_wrong_type": "ol:game",
}


class MockEpic:
    """A tiny HTTP server that behaves like the launch routes."""

    def __init__(self) -> None:
        self.access_token = FRESH_ACCESS
        self.refresh_token = FRESH_REFRESH
        self.token_requests: list = []
        self.reads: list = []
        self.pushes: list = []
        self.launch_status = "queued"
        self.record: dict = {}
        self.record_fails = False
        self._server = None

    # -- setup ------------------------------------------------------------
    def start(self) -> "MockEpic":
        self._server = ThreadingHTTPServer(("127.0.0.1", 0), self._handler())
        threading.Thread(target=self._server.serve_forever,
                         kwargs={"poll_interval": 0.02}, daemon=True).start()
        return self

    def stop(self) -> None:
        if self._server is not None:
            self._server.shutdown()
            self._server.server_close()
            self._server = None

    @property
    def base(self) -> str:
        host, port = self._server.server_address
        return f"http://{host}:{port}"

    def hosts(self) -> dict:
        return {"account": self.base, "links": self.base, "content": self.base}

    # -- requests ---------------------------------------------------------
    def _handler(self):
        epic = self

        class Handler(BaseHTTPRequestHandler):
            def log_message(self, *args):  # keep the test output clean
                pass

            def do_GET(self):
                epic._get(self)

            def do_POST(self):
                epic._post(self)

        return Handler

    def _get(self, handler) -> None:
        url = urlparse(handler.path)
        self.reads.append(("GET", handler.path))
        if not self._signed_in(handler):
            return
        path = url.path
        if path.startswith("/links/api/fn/mnemonic/"):
            code = unquote(path.rsplit("/", 1)[-1])
            kind = LINK_TYPES.get(code)
            if kind is None:
                self._send(handler, 404, {
                    "errorCode": "errors.com.epicgames.links.no_mnemonic",
                    "errorMessage": f"no link for {code}"})
                return
            self._send(handler, 200, {"namespace": "fn", "mnemonic": code,
                                      "linkType": kind, "active": True})
        elif path == "/api/content/v2/launch-data":
            if self.record_fails:
                self._send(handler, 500, {"errorCode": "errors.com.epicgames.common.server_error"})
            else:
                self._send(handler, 200, self.record)
        else:
            self._send(handler, 404, {"errorCode": "errors.com.epicgames.common.not_found"})

    def _post(self, handler) -> None:
        length = int(handler.headers.get("Content-Length") or 0)
        raw = handler.rfile.read(length).decode("utf-8") if length else ""
        path = urlparse(handler.path).path
        if path == "/account/api/oauth/token":
            self._token(handler, raw)
            return
        if not self._signed_in(handler):
            return
        if path.startswith("/api/content/v2/launch/link/"):
            code = unquote(path.rsplit("/", 1)[-1])
            if code not in LINK_TYPES:
                self._send(handler, 404, {"errorCode": "errors.com.epicgames.links.no_mnemonic"})
                return
            if raw.strip() not in ("", "{}"):
                self._send(handler, 400, {"errorCode": "errors.com.epicgames.common.bad_request"})
                return
            self.pushes.append(code)
            self.record = {"$op": "LAUNCH_LINK_CODE", "$ver": 1, "linkCode": code}
            self._send(handler, 200, {"status": self.launch_status})
            return
        self._send(handler, 404, {"errorCode": "errors.com.epicgames.common.not_found"})

    def _signed_in(self, handler) -> bool:
        if handler.headers.get("Authorization", "") == f"bearer {self.access_token}":
            return True
        self._send(handler, 401, {
            "errorCode": "errors.com.epicgames.common.oauth.invalid_token",
            "errorMessage": "Sorry the authorization is invalid"})
        return False

    def _token(self, handler, raw: str) -> None:
        form = {key: values[0] for key, values in parse_qs(raw).items()}
        self.token_requests.append({"form": form,
                                    "authorization": handler.headers.get("Authorization", "")})
        grant = form.get("grant_type")
        if form.get("token_type") != "eg1":
            self._send(handler, 400, {
                "errorCode": "errors.com.epicgames.account.oauth.invalid_grant",
                "errorMessage": "the token type is not eg1"})
            return
        if grant == "authorization_code" and form.get("code") != VALID_CODE:
            # The body carries a token on purpose, to prove the tool hides it.
            self._send(handler, 400, {
                "errorCode": "errors.com.epicgames.account.oauth.invalid_grant",
                "errorMessage": f"code {form.get('code')} is not valid, "
                                f"refresh_token {self.refresh_token} is still in use"})
            return
        if grant == "refresh_token" and form.get("refresh_token") != self.refresh_token:
            self._send(handler, 401, {
                "errorCode": "errors.com.epicgames.account.oauth.invalid_grant",
                "errorMessage": f"refresh_token {form.get('refresh_token')} is not valid"})
            return
        if grant not in ("authorization_code", "refresh_token"):
            self._send(handler, 400, {
                "errorCode": "errors.com.epicgames.account.oauth.unsupported_grant_type",
                "errorMessage": f"grant {grant} is not supported"})
            return
        self._rotate()
        self._send(handler, 200, {
            "access_token": self.access_token,
            "expires_in": 7200,
            "token_type": "bearer",
            "refresh_token": self.refresh_token,
            "account_id": ACCOUNT_ID,
            "display_name": "Owner",
        })

    def _rotate(self) -> None:
        if self.access_token == FRESH_ACCESS:
            self.access_token = ROTATED_ACCESS
            self.refresh_token = ROTATED_REFRESH

    @staticmethod
    def _send(handler, status: int, payload) -> None:
        body = json.dumps(payload).encode("utf-8")
        handler.send_response(status)
        handler.send_header("Content-Type", "application/json")
        handler.send_header("Content-Length", str(len(body)))
        handler.end_headers()
        handler.wfile.write(body)
