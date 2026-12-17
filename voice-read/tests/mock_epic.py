"""A local fake Epic server for the tests.

It answers the same five read routes the tool uses, plus the token endpoint and
the name lookup, from small JSON files in ``tests/fixtures``. Nothing here
talks to Epic: the tests point ``VOICE_READ_HOSTS`` at this server instead.
"""

from __future__ import annotations

import json
import threading
from datetime import datetime, timedelta, timezone
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from urllib.parse import parse_qs, urlparse

FIXTURES = Path(__file__).resolve().parent / "fixtures"

ACCOUNT_ID = "5f38c3127c8f44f9b59ae33b095d60b0"

FRESH_ACCESS = "eg1~mock-access-token-000000000000000000"
FRESH_REFRESH = "eg1~mock-refresh-token-0000000000000000000"
ROTATED_ACCESS = "eg1~mock-access-token-rotated-000000000000"
ROTATED_REFRESH = "eg1~mock-refresh-token-rotated-0000000000"

VALID_CODE = "good-code"

# The names the fake account service knows. Everything else stays unnamed.
NAMES = {
    ACCOUNT_ID: "Owner",
    "b1c60df4f45a4b51b763eac539326664": "Sam",
    "94b1569506b04f9f8557af611e8c5e47": "Alex",
    "e66a9759664a416bb1bbb7ab28b3fae9": "Jordan",
    "edba7de104fa4069a2bbcc97b7be0c35": "Riley",
}


class MockEpic:
    """A tiny HTTP server that behaves like Epic's read routes."""

    def __init__(self) -> None:
        self.access_token = FRESH_ACCESS
        self.refresh_token = FRESH_REFRESH
        self.token_requests: list[dict] = []
        self.reads: list[tuple[str, str]] = []
        self.party_fixture = "party.json"
        self._server = None

    # -- setup ------------------------------------------------------------
    def start(self) -> "MockEpic":
        self._server = ThreadingHTTPServer(("127.0.0.1", 0), self._handler())
        threading.Thread(target=self._server.serve_forever, daemon=True).start()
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
        base = self.base
        return {"account": base, "friends": base, "presence": base,
                "party": base, "game": base}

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
        if handler.headers.get("Authorization", "") != f"bearer {self.access_token}":
            self._send(handler, 401, {"errorCode": "errors.com.epicgames.common.oauth.invalid_token",
                                      "errorMessage": "Sorry the authorization is invalid"})
            return
        path = url.path
        if path == f"/friends/api/v1/{ACCOUNT_ID}/friends":
            self._send(handler, 200, self._fixture("friends.json"))
        elif path == f"/presence/api/v1/_/{ACCOUNT_ID}/presence":
            self._send(handler, 200, self._fixture("presence.json"))
        elif path == f"/party/api/v1/Fortnite/user/{ACCOUNT_ID}":
            self._send(handler, 200, self._fixture(self.party_fixture))
        elif path == "/fortnite/api/storefront/v2/catalog":
            self._send(handler, 200, self._shop_payload())
        elif path == "/fortnite/api/calendar/v1/timeline":
            self._send(handler, 200, self._fixture("calendar.json"))
        elif path == "/account/api/public/account":
            wanted = parse_qs(url.query).get("accountId", [])
            self._send(handler, 200, [{"id": value, "displayName": NAMES.get(value, ""),
                                       "externalAuths": {}} for value in wanted])
        else:
            self._send(handler, 404, {"errorCode": "errors.com.epicgames.common.not_found"})

    def _post(self, handler) -> None:
        length = int(handler.headers.get("Content-Length") or 0)
        raw = handler.rfile.read(length).decode("utf-8")
        form = {key: values[0] for key, values in parse_qs(raw).items()}
        self.token_requests.append({"form": form,
                                    "authorization": handler.headers.get("Authorization", "")})
        grant = form.get("grant_type")
        if form.get("token_type") != "eg1":
            self._send(handler, 400, {"errorCode": "errors.com.epicgames.account.oauth.invalid_grant",
                                      "errorMessage": "the token type is not eg1"})
            return
        if grant == "authorization_code":
            if form.get("code") != VALID_CODE:
                # The body carries a token on purpose, to prove the tool hides it.
                self._send(handler, 400, {
                    "errorCode": "errors.com.epicgames.account.oauth.invalid_grant",
                    "errorMessage": f"code {form.get('code')} is not valid, "
                                    f"refresh_token {self.refresh_token} is still in use"})
                return
        elif grant == "refresh_token":
            if form.get("refresh_token") != self.refresh_token:
                self._send(handler, 401, {
                    "errorCode": "errors.com.epicgames.account.oauth.invalid_grant",
                    "errorMessage": f"refresh_token {form.get('refresh_token')} is not valid"})
                return
        else:
            self._send(handler, 400, {"errorCode": "errors.com.epicgames.account.oauth.unsupported_grant_type",
                                      "errorMessage": f"grant {grant} is not supported"})
            return
        self._rotate()
        self._send(handler, 200, {
            "access_token": self.access_token,
            "expires_in": 7200,
            "expires_at": "2099-01-01T00:00:00.000Z",
            "token_type": "bearer",
            "refresh_token": self.refresh_token,
            "refresh_expires_in": 28800,
            "account_id": ACCOUNT_ID,
            "displayName": "Owner",
        })

    def _rotate(self) -> None:
        if self.access_token == FRESH_ACCESS:
            self.access_token = ROTATED_ACCESS
            self.refresh_token = ROTATED_REFRESH

    # -- payloads ---------------------------------------------------------
    def _fixture(self, name: str):
        return json.loads((FIXTURES / name).read_text(encoding="utf-8"))

    def _shop_payload(self) -> dict:
        payload = self._fixture("storefront.json")
        soon = datetime.now(timezone.utc) + timedelta(minutes=210)
        payload["expiration"] = soon.strftime("%Y-%m-%dT%H:%M:%S.000Z")
        return payload

    @staticmethod
    def _send(handler, status: int, payload) -> None:
        body = json.dumps(payload).encode("utf-8")
        handler.send_response(status)
        handler.send_header("Content-Type", "application/json")
        handler.send_header("Content-Length", str(len(body)))
        handler.end_headers()
        handler.wfile.write(body)
