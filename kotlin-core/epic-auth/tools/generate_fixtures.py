#!/usr/bin/env python3
"""Record the Epic sign-in fixtures with the real Python modules.

Run it from anywhere, with `requests` installed:

    python3 kotlin-core/epic-auth/tools/generate_fixtures.py

What it writes
--------------
`kotlin-core/epic-auth/src/test/resources/fixtures/epic/`:

* `signin_cases.json.gz`   the exact answers of `epic_signin_backend.py` for whole page sequences
* `parse_cases.json.gz`    `fa11y_epic/epic_redirect.py` answers for page text and source
* `url_cases.json.gz`      `safe_url` and the URL predicates
* `failure_cases.json.gz`  `describe_failure` sentences
* `http_cases.json.gz`     the raw bytes of every `EpicGamesAuth` request, and the scripted reply

The HTTP cases run the real `fortnite_cloud_sync_backend.EpicGamesAuth` against a local raw
socket server. The server records the request bytes exactly, so the Kotlin test can compare its
own request bytes, header order and body with Python's. The local port is replaced by `PORT`
before it is stored, because the test uses a different free port each run.

`kotlin-core/epic-auth/src/main/resources/com/fortnitecloud/epic/html_entities_1.json.gz` and
`html_entities_2.json.gz` hold Python's HTML5 entity table, its invalid numeric references and
its invalid code points, so the Kotlin `Html.unescape` makes the same text. The table is split
and gzipped to keep each file small; `gunzip` shows the JSON.
"""
from __future__ import annotations

import base64
import gzip
import html
import html.entities
import json
import pathlib
import socket
import sys
import threading
import time

REPO = pathlib.Path(__file__).resolve().parents[3]
# The Python reference the app was ported from. It lives with the fixtures now, not in the app.
PYTHON = REPO / "kotlin-core" / "fixtures" / "python-reference"
sys.path.insert(0, str(PYTHON))

import epic_signin_backend as signin  # noqa: E402
import fa11y_epic.epic_redirect as redirect  # noqa: E402
import fortnite_cloud_sync_backend as backend  # noqa: E402

FIXTURES = REPO / "kotlin-core" / "epic-auth" / "src" / "test" / "resources" / "fixtures" / "epic"
MAIN_RESOURCES = REPO / "kotlin-core" / "epic-auth" / "src" / "main" / "resources" / "com" / "fortnitecloud" / "epic"


def dump(path: pathlib.Path, value) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    data = (json.dumps(value, ensure_ascii=False, separators=(",", ":")) + "\n").encode("utf-8")
    with gzip.open(str(path) + ".gz", "wb", compresslevel=9) as handle:
        handle.write(data)


# The raw stub server -------------------------------------------------------------------------

def read_request(conn: socket.socket) -> bytes:
    data = b""
    conn.settimeout(10)
    while b"\r\n\r\n" not in data:
        chunk = conn.recv(65536)
        if not chunk:
            break
        data += chunk
    head, _, rest = data.partition(b"\r\n\r\n")
    length = 0
    for line in head.split(b"\r\n")[1:]:
        if line.lower().startswith(b"content-length:"):
            length = int(line.split(b":", 1)[1])
    while len(rest) < length:
        chunk = conn.recv(65536)
        if not chunk:
            break
        rest += chunk
    return head + b"\r\n\r\n" + rest[:length]


class Stub:
    """Serves one scripted HTTP response per connection and records every request byte."""

    def __init__(self) -> None:
        self.sock = socket.socket()
        self.sock.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
        self.sock.bind(("127.0.0.1", 0))
        self.sock.listen(8)
        self.sock.settimeout(0.2)
        self.port = self.sock.getsockname()[1]
        self.script: list[bytes] = []
        self.requests: list[bytes] = []
        self.thread = threading.Thread(target=self._serve, daemon=True)

    def start(self, script: list[bytes]) -> "Stub":
        self.script = [item.replace(b"{PORT}", str(self.port).encode()) for item in script]
        self.thread.start()
        return self

    def _serve(self) -> None:
        deadline = time.time() + 15
        while len(self.requests) < len(self.script) and time.time() < deadline:
            try:
                conn, _ = self.sock.accept()
            except socket.timeout:
                continue
            except OSError:
                return
            try:
                self.requests.append(read_request(conn))
                response = self.script[len(self.requests) - 1]
                conn.sendall(response)
            finally:
                conn.close()

    def stop(self) -> None:
        try:
            self.sock.close()
        except OSError:
            pass
        self.thread.join(timeout=2)

    def normalize(self, data: bytes) -> bytes:
        return data.replace(f"127.0.0.1:{self.port}".encode(), b"127.0.0.1:PORT")


def response(status: int, headers=None, body: bytes = b"", reason: str = "OK") -> bytes:
    lines = [f"HTTP/1.1 {status} {reason}"]
    names = {name.lower() for name, _ in (headers or [])}
    for name, value in headers or []:
        lines.append(f"{name}: {value}")
    if "content-length" not in names and "transfer-encoding" not in names:
        lines.append(f"Content-Length: {len(body)}")
    lines.append("Connection: close")
    return ("\r\n".join(lines) + "\r\n\r\n").encode("latin-1") + body


def json_response(status: int, value, extra_headers=None) -> bytes:
    body = json.dumps(value).encode()
    headers = [["Content-Type", "application/json"]] + (extra_headers or [])
    return response(status, headers, body)


PORT = "{PORT}"


def absolute(path: str) -> str:
    return f"http://127.0.0.1:{PORT}{path}"


# Page-path fixtures --------------------------------------------------------------------------

def page_cases() -> list[dict]:
    redirect_url = signin.REDIRECT_URL
    fnauth = signin.FNAUTH_URL
    code_url = fnauth + "?code=FROM_URL_123"

    def call(url, text="", source=""):
        return {"fn": "read_page", "url": url, "text": text, "source": source}

    def case(name, calls):
        signin.reset()
        outputs = []
        for item in calls:
            if item["fn"] == "start_urls":
                outputs.append(signin.start_urls())
            else:
                outputs.append(signin.read_page(item["url"], item["text"], item["source"]))
        return {"name": name, "calls": calls, "outputs": outputs}

    entity_json = '<pre>{&quot;authorizationCode&quot;:&quot;CODE 456&quot;,&quot;redirectUrl&quot;:null}</pre>'
    plain_json = '{"authorizationCode":"CODE123","redirectUrl":null}'
    string_json = json.dumps(plain_json)
    login_url = "https://www.epicgames.com/id/login"
    accounts_login = "https://accounts.epicgames.com/auth/login"
    account_url = "https://www.epicgames.com/account/personal"
    return [
        case("start_urls", [{"fn": "start_urls"}]),
        case("code_on_fnauth_url", [call(code_url)]),
        case("redirect_plain_json", [call(redirect_url, plain_json)]),
        case("redirect_html_source", [call(redirect_url, "", entity_json)]),
        case("redirect_html_text", [call(redirect_url, entity_json)]),
        case("redirect_json_string", [call(redirect_url, string_json)]),
        case("redirect_braces_dropped", [call(redirect_url, '"authorizationCode": "NOBRACE"')]),
        case("redirect_null_code_redirect_url", [call(
            redirect_url,
            '{"authorizationCode":null,"redirectUrl":"https://accounts.epicgames.com/fnauth?code=XYZ"}')]),
        case("redirect_epic_destination", [call(
            redirect_url,
            '{"authorizationCode":null,"redirectUrl":"https://www.epicgames.com/id/login"}')]),
        case("redirect_evil_destination", [call(
            redirect_url,
            '{"authorizationCode":null,"redirectUrl":"https://evil.example/x"}')]),
        case("redirect_twice_stops", [
            call(redirect_url, '{"authorizationCode":null,"redirectUrl":null}'),
            call(redirect_url, '{"authorizationCode":null,"redirectUrl":null}'),
        ]),
        case("redirect_unreadable_waits", [call(redirect_url, '{"weird":', "<html>")]),
        case("fnauth_page_asks_for_code", [call(fnauth)]),
        case("account_page_asks_for_code", [call(account_url)]),
        case("store_page_asks_for_code", [call("https://store.epicgames.com/en-US/")]),
        case("launcher_store_page_asks_for_code", [call("https://launcher.store.epicgames.com/x")]),
        case("login_page_waits", [call(login_url)]),
        case("accounts_login_page_waits", [call(accounts_login)]),
        case("unknown_page_waits", [call("https://example.com/x")]),
        case("empty_inputs_wait", [call("")]),
        case("fnauth_twice_waits", [call(fnauth), call(fnauth)]),
        case("the_code_page_is_read_after_the_sign_in_pages", [
            call(account_url),                # ask for the code
            call(account_url),                # the ask is spent: wait, not another ask
            call(redirect_url, plain_json),   # the code page still gives the code
        ]),
        case("the_code_page_is_followed_after_the_ask_is_spent", [
            call(fnauth),                     # ask for the code
            call(redirect_url, '{"authorizationCode":null,"redirectUrl":"https://store.epicgames.com/x"}'),
            call(redirect_url, '{"authorizationCode":null,"redirectUrl":"https://store.epicgames.com/x"}'),
        ]),
        case("a_sign_in_page_arms_the_ask_again", [
            call(fnauth),
            call(login_url),
            call(fnauth),
        ]),
        case("after_stop_two_asks_still_work", [
            call(fnauth),
            call(login_url),
            call(fnauth),
            call(redirect_url, '{"authorizationCode":null,"redirectUrl":null}'),
            call(fnauth),
        ]),
    ]


def parse_cases() -> list[dict]:
    texts = [
        [""],
        ['{"authorizationCode":"A","redirectUrl":"https://accounts.epicgames.com/fnauth?code=B"}'],
        ['{"authorizationCode":null,"redirectUrl":"https://accounts.epicgames.com/fnauth?code=B"}'],
        ['{"authorizationCode":"  A  ","redirectUrl":"  "}'],
        ['<pre>{&quot;authorizationCode&quot;:&quot;C&quot;}</pre>'],
        ['<pre>{ "authorizationCode" : "D" }</pre>'],
        [json.dumps('{"authorizationCode":"E"}')],
        ['"authorizationCode": "F"'],
        ['{}', '{"authorizationCode":"G"}'],
        ['<html>{"foo":1}</html>', '{"authorizationCode":"H"}'],
        ['{"authorizationCode":"A\\nB"}'],
        ['{"authorizationCode":"A\\qB"}'],
        ['{"authorizationCode":"emoji \\ud83d\\ude00"}'],
        ['{"authorizationCode":null,"redirectUrl":"https://x.test/cb?code=Q&amp;state=1"}'],
        ['{"authorizationCode":"  ","redirectUrl":"https://x.test/cb?x=1"}'],
    ]
    cases = []
    for group in texts:
        reply = redirect.parse_redirect_response(*group)
        cases.append({
            "texts": group,
            "reply": None if reply is None else [reply.code, reply.destination],
        })
    return cases


def url_cases() -> list[dict]:
    urls = [
        "",
        "https://www.epicgames.com/id/api/redirect?clientId=x&responseType=code",
        "https://www.epicgames.com/id/api/redirect/",
        "HTTPS://WWW.EPICGAMES.COM/id/api/redirect",
        "https://www.epicgames.com.evil.test/id/api/redirect",
        "https://accounts.epicgames.com/fnauth?code=ABC",
        "https://accounts.epicgames.com/fnauth/?code=ABC+DEF",
        "https://accounts.epicgames.com/fnauth?code=",
        "https://accounts.epicgames.com/fnauth?x=1&code=A&code=B",
        "https://accounts.epicgames.com/fnauth",
        "https://accounts.epicgames.com/auth/login?x=1",
        "https://www.epicgames.com/id/login",
        "http://www.epicgames.com/id/login",
        "https://store.epicgames.com/en-US/",
        "https://www.epicgames.com/account/personal?x=1",
        "https://evil.test/id/login",
        "not a url",
        "https://www.epicgames.com/id/redirect",
    ]
    return [{
        "url": url,
        "safe": redirect.safe_url(url),
        "redirect": redirect.is_redirect_endpoint(url),
        "fnauth": redirect.is_fnauth_page(url),
        "login": redirect.is_login_page(url),
        "code": redirect.code_from_auth_url(url),
    } for url in urls]


def failure_cases() -> list[str]:
    return [signin.describe_failure(detail) for detail in (None, "", "   ", "invalid code", "  spaced  ")]


def html_cases() -> list[dict]:
    inputs = [
        "&amp;", "&amp", "&#65;", "&#x41;", "&#0;", "&#128;", "&#146;",
        "&#xD800;", "&#x110000;", "&#x1F600;", "&#xFDD0;", "&NotEqualTilde;",
        "&notin", "&unknown;", "a & b", "<p>&quot;x&quot;</p>", "&amp;quot;",
    ]
    return [{"input": text, "output": html.unescape(text)} for text in inputs]


# HTTP fixtures -------------------------------------------------------------------------------

def make_case(name, script, auth, action, exact=True, note=""):
    stub = Stub().start(script)
    backend.ACCOUNT_BASE_URL = f"http://127.0.0.1:{stub.port}"
    time.sleep(0.05)
    try:
        if action == "clear":
            auth.clear_session()
            result = None
        elif action == "verify":
            result = auth.verify_token()
        else:
            result = auth.exchange_code_login(action)
        time.sleep(0.1)
    finally:
        stub.stop()
        backend.ACCOUNT_BASE_URL = backend.__dict__.get("_ORIGINAL_ACCOUNT_BASE_URL", backend.ACCOUNT_BASE_URL)

    return {
        "name": name,
        "kind": "verify" if action == "verify" else ("clear" if action == "clear" else "exchange"),
        "code": action if action not in ("verify", "clear") else None,
        "initial": {
            "access": auth.__dict__.get("_initial_access"),
            "account": auth.__dict__.get("_initial_account"),
            "refresh": auth.__dict__.get("_initial_refresh"),
        },
        "responses_b64": [base64.b64encode(stub.normalize(item)).decode() for item in stub.script],
        "requests_b64": [base64.b64encode(stub.normalize(item)).decode() for item in stub.requests],
        "result": result,
        "tokens": {
            "access": auth.access_token,
            "account": auth.account_id,
            "refresh": auth.refresh_token,
        },
        "exact_message": exact,
        "note": note,
    }


def new_auth(access=None, account=None, refresh=None):
    auth = backend.EpicGamesAuth()
    auth.access_token = access
    auth.account_id = account
    auth.refresh_token = refresh
    auth.__dict__["_initial_access"] = access
    auth.__dict__["_initial_account"] = account
    auth.__dict__["_initial_refresh"] = refresh
    return auth


def http_cases() -> list[dict]:
    success = {"access_token": "eg1~access", "account_id": "account-1", "refresh_token": "eg1~refresh"}
    cases = []

    cases.append(make_case(
        "token_success", [json_response(200, success)],
        new_auth(), "abc+/= .~%41",
        note="The code is unquoted, then form-encoded in the dict's order."))

    cases.append(make_case(
        "token_success_missing_account", [json_response(200, {"access_token": "eg1~access"})],
        new_auth(), "code-2"))

    cases.append(make_case(
        "token_success_gzip", [response(
            200, [["Content-Type", "application/json"], ["Content-Encoding", "gzip"]],
            gzip.compress(json.dumps(success).encode()))],
        new_auth(), "code-gzip"))

    cases.append(make_case(
        "token_bad_code_json",
        [json_response(400, {
            "errorCode": "errors.com.epicgames.account.oauth.authorization_code_invalid",
            "errorMessage": "Sorry the authorization code is invalid",
        })],
        new_auth(), "bad-code"))

    cases.append(make_case(
        "token_bad_code_no_error_code",
        [json_response(400, {"errorMessage": "That code is not valid"})],
        new_auth(), "bad-code-2"))

    cases.append(make_case(
        "token_error_text",
        [response(400, [["Content-Type", "text/plain"]], b"denied by Epic")],
        new_auth(), "bad-code-3"))

    cases.append(make_case(
        "token_server_error_json",
        [json_response(500, {"errorCode": "errors.com.epicgames.common.server_error",
                             "errorMessage": "Internal server error"})],
        new_auth(), "code-500"))

    cases.append(make_case(
        "token_redirect_302",
        [response(302, [["Location", absolute("/after")]], b"", "Found"),
         json_response(200, success)],
        new_auth(), "code-302",
        note="requests follows a 302 from POST as a GET and drops the body."))

    cases.append(make_case(
        "token_redirect_307",
        [response(307, [["Location", absolute("/after")]], b"", "Temporary Redirect"),
         json_response(200, success)],
        new_auth(), "code-307",
        note="requests keeps the POST and its body across a 307."))

    cases.append(make_case(
        "token_redirect_ftp_refused",
        [response(302, [["Location", "ftp://example.invalid/x"]], b"", "Found")],
        new_auth(), "code-ftp", exact=False,
        note="requests refuses a scheme it has no adapter for; the app now says one plain sentence."))

    cases.append(make_case(
        "verify_ok", [json_response(200, {"access_token": "eg1~access"})],
        new_auth("eg1~access", "account-1", "eg1~refresh"), "verify"))

    cases.append(make_case(
        "verify_expired_token", [json_response(401, {
            "errorCode": "errors.com.epicgames.account.auth_token.invalid_token",
            "errorMessage": "Invalid token"})],
        new_auth("eg1~old", "account-1", "eg1~refresh"), "verify",
        note="Python does not refresh on 401: one request, result false, tokens unchanged."))

    cases.append(make_case(
        "verify_server_error", [json_response(500, {"errorMessage": "nope"})],
        new_auth("eg1~old", "account-1", "eg1~refresh"), "verify"))

    cases.append(make_case(
        "verify_redirect_302",
        [response(302, [["Location", absolute("/verify-again")]], b"", "Found"),
         json_response(200, {"access_token": "eg1~access"})],
        new_auth("eg1~access", "account-1", None), "verify"))

    cases.append(make_case(
        "clear_session",
        [],
        new_auth("eg1~access", "account-1", "eg1~refresh"), "clear",
        note="No request: the session fields are dropped."))

    return cases


# Entry point ---------------------------------------------------------------------------------

def write_entities() -> None:
    entries = list(html.entities.html5.items())
    half = len(entries) // 2
    first = {
        "entities": dict(entries[:half]),
        "invalid_charrefs": {str(key): item for key, item in html._invalid_charrefs.items()},
        "invalid_codepoints": sorted(html._invalid_codepoints),
    }
    second = {"entities": dict(entries[half:])}
    MAIN_RESOURCES.mkdir(parents=True, exist_ok=True)
    for name, value in (("html_entities_1.json.gz", first), ("html_entities_2.json.gz", second)):
        data = (json.dumps(value, ensure_ascii=False, separators=(",", ":")) + "\n").encode("utf-8")
        with gzip.open(MAIN_RESOURCES / name, "wb", compresslevel=9) as handle:
            handle.write(data)


def main() -> None:
    backend._ORIGINAL_ACCOUNT_BASE_URL = backend.ACCOUNT_BASE_URL
    FIXTURES.mkdir(parents=True, exist_ok=True)
    for old in list(FIXTURES.glob("*.json")) + list(FIXTURES.glob("*.json.gz")):
        old.unlink()
    signin.reset()

    pages = page_cases()
    http = http_cases()
    dump(FIXTURES / "signin_cases.json", {"cases": pages})
    dump(FIXTURES / "parse_cases.json", {"cases": parse_cases()})
    dump(FIXTURES / "url_cases.json", {"cases": url_cases()})
    dump(FIXTURES / "failure_cases.json", {"cases": failure_cases()})
    dump(FIXTURES / "html_cases.json", {"cases": html_cases()})
    dump(FIXTURES / "http_cases.json", {"cases": http})
    write_entities()

    total = sum(1 for _ in FIXTURES.glob("*.json.gz"))
    print(f"wrote {total} fixture files and 2 html entity files")
    print(f"sign-in cases: {len(pages)}")
    print(f"http cases: {len(http)}")


if __name__ == "__main__":
    main()
