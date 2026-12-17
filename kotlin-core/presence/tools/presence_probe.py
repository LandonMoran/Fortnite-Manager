#!/usr/bin/env python3
"""One check for Epic presence, without the app.

It prints only two things on stdout:

  1. the `scope` string Epic granted, and then
  2. the presence JSON it reads.

Everything else, including every error, goes to stderr, so the two lines on
stdout are all he has to listen to.

The two token calls are the exact calls proven live on 2026-12-12 at 00:50. The
client is `egs-desktop-mac`: the only client kind that holds the root permission
`presence:_:{accountId} READ`. The game clients do not hold it.

Usage:
    python3 presence_probe.py --token <eg1 token> --account <account id>
    EPIC_SESSION_TOKEN=... EPIC_ACCOUNT_ID=... python3 presence_probe.py

Exit codes: 0 when both lines printed, 1 on a network or Epic error, 2 when the
token or the account id is missing.
"""

import base64
import http.client
import json
import os
import sys
import urllib.parse

ACCOUNT_BASE_URL = "https://account-public-service-prod.ol.epicgames.com"
TOKEN_BASE_URL = "https://account-public-service-prod03.ol.epicgames.com"
EXCHANGE_URL = ACCOUNT_BASE_URL + "/account/api/oauth/exchange"
TOKEN_URL = TOKEN_BASE_URL + "/account/api/oauth/token"
PRESENCE_BASE_URL = "https://presence-public-service-prod.ol.epicgames.com"

CLIENT_ID = "c85f4c6238b04d3399bc0080e83b83fb"
CLIENT_SECRET = "b774e207-6a46-4238-ae70-1dcd49b161d7"
DEPLOYMENT_ID = "62a9473a2dca46b29ccf17577fcf42d7"
CIRCLES = "circle=self&circle=friends"
PROP_PLAYERS_ALIVE = "Event_PlayersAlive"
OPEN_TIMEOUT_SECONDS = 20


# The exact strings ------------------------------------------------------------


def token_body(code):
    """The token form body, field for field as the live call sent it.

    Two fields only. No `token_type` field is needed for this grant. The code is
    the only value that needs escaping.
    """
    return "grant_type=exchange_code&exchange_code=" + urllib.parse.quote_plus(code)


def basic_auth():
    """`basic`, then the base64 credential of egs-desktop-mac."""
    raw = (CLIENT_ID + ":" + CLIENT_SECRET).encode("ascii")
    return "basic " + base64.b64encode(raw).decode("ascii")


def presence_rest_url(account):
    """The read that answers 200: namespace `_`, both circles."""
    return PRESENCE_BASE_URL + "/presence/api/v1/_/" + urllib.parse.quote(account) + "/presence?" + CIRCLES


# The answer -------------------------------------------------------------------


def self_props(document):
    """The props of his own Fortnite presence, or None.

    The answer is an array of circles. The `self` circle holds his own presence:
    its first `presences[]` entry, then the `perNs[]` entry whose `ns` is
    Fortnite's deployment. The `friends` circle is never read. A field with the
    wrong JSON type raises ValueError so the caller can report it cleanly.
    """
    if isinstance(document, list):
        circles = document
    elif isinstance(document, dict):
        circles = [document]
    else:
        raise ValueError("The presence answer is not a JSON array or object.")
    entry = None
    for circle in circles:
        if not isinstance(circle, dict):
            raise ValueError("A presence circle is not a JSON object.")
        if circle.get("circle") == "self":
            entry = circle
            break
    if entry is None:
        for circle in circles:
            presences = circle.get("presences")
            if presences is not None and not isinstance(presences, list):
                raise ValueError("The presences field is not a list.")
            if presences:
                entry = circle
                break
    if entry is None:
        return None
    presences = entry.get("presences")
    if presences is None:
        return None
    if not isinstance(presences, list):
        raise ValueError("The presences field is not a list.")
    if not presences:
        return None
    first = presences[0]
    if not isinstance(first, dict):
        raise ValueError("A presence entry is not a JSON object.")
    per_ns = first.get("perNs")
    if per_ns is None:
        return None
    if not isinstance(per_ns, list):
        raise ValueError("The perNs field is not a list.")
    for namespace in per_ns:
        if not isinstance(namespace, dict):
            raise ValueError("A namespace entry is not a JSON object.")
        if namespace.get("ns") == DEPLOYMENT_ID:
            props = namespace.get("props")
            if props is None:
                return {}
            if not isinstance(props, dict):
                raise ValueError("The props field is not a JSON object.")
            return props
    return None


def typed_value(raw):
    """The value with its Epic type prefix removed, or None for a map.

    `s` text, `i` int, `b` bool, `m` map. A map is not a single value.
    """
    if isinstance(raw, bool):
        return "true" if raw else "false"
    if isinstance(raw, (int, float)):
        return str(int(raw))
    if not isinstance(raw, str):
        return None
    text = raw.strip()
    if not text:
        return None
    if text[0] in ("s", "i", "b"):
        return text[1:]
    if text[0] in ("m", "{", "["):
        return None
    return text


def players_left(props):
    """The players-left number, or None when the prop is absent or not a number."""
    if not isinstance(props, dict) or not props:
        return None
    value = typed_value(props.get(PROP_PLAYERS_ALIVE))
    if value is None:
        return None
    try:
        return int(value)
    except ValueError:
        return None


# HTTP -------------------------------------------------------------------------


def http_request(method, url, headers, body=None):
    """One HTTPS call. Returns the status and the raw body; no exception on 4xx."""
    parts = urllib.parse.urlsplit(url)
    path = parts.path or "/"
    if parts.query:
        path += "?" + parts.query
    connection = http.client.HTTPSConnection(parts.hostname, parts.port or 443, timeout=OPEN_TIMEOUT_SECONDS)
    try:
        connection.request(method, path, body=body, headers=headers)
        response = connection.getresponse()
        return response.status, response.read()
    finally:
        connection.close()


# Entry point ------------------------------------------------------------------


def parse_args(argv):
    """Read --token and --account, or the two environment variables.

    A hand-written parser keeps stdout clean; `--help` writes to stderr.
    """
    token = os.environ.get("EPIC_SESSION_TOKEN", "")
    account = os.environ.get("EPIC_ACCOUNT_ID", "")
    index = 0
    while index < len(argv):
        arg = argv[index]
        if arg in ("--token", "--account"):
            if index + 1 >= len(argv):
                raise SystemExit(2)
            value = argv[index + 1]
            if arg == "--token":
                token = value
            else:
                account = value
            index += 2
            continue
        if arg.startswith("--token="):
            token = arg.split("=", 1)[1]
        elif arg.startswith("--account="):
            account = arg.split("=", 1)[1]
        elif arg in ("-h", "--help"):
            sys.stderr.write(__doc__ or "")
            raise SystemExit(0)
        else:
            sys.stderr.write("unknown argument: " + arg + "\n")
            raise SystemExit(2)
        index += 1
    return token.strip(), account.strip()


def main(argv):
    token, account = parse_args(argv)
    if not token:
        sys.stderr.write("No Epic session token. Pass --token or set EPIC_SESSION_TOKEN.\n")
        return 2
    if not account:
        sys.stderr.write("No account id. Pass --account or set EPIC_ACCOUNT_ID.\n")
        return 2

    try:
        status, data = http_request("GET", EXCHANGE_URL, {"Authorization": "Bearer " + token})
        if status != 200:
            sys.stderr.write("The exchange code call returned " + str(status) + ".\n")
            return 1
        try:
            exchange = json.loads(data.decode("utf-8"))
        except ValueError:
            sys.stderr.write("The exchange answer is not JSON.\n")
            return 1
        if not isinstance(exchange, dict):
            sys.stderr.write("The exchange answer is not a JSON object.\n")
            return 1
        code = exchange.get("code")
        if not isinstance(code, str) or not code:
            sys.stderr.write("Epic did not return an exchange code. Sign in again.\n")
            return 1

        status, data = http_request(
            "POST",
            TOKEN_URL,
            {
                "Authorization": basic_auth(),
                "Content-Type": "application/x-www-form-urlencoded",
            },
            token_body(code).encode("ascii"),
        )
        if status != 200:
            sys.stderr.write("The token call returned " + str(status) + ".\n")
            return 1
        try:
            reply = json.loads(data.decode("utf-8"))
        except ValueError:
            sys.stderr.write("The token answer is not JSON.\n")
            return 1
        if not isinstance(reply, dict):
            sys.stderr.write("The token answer is not a JSON object.\n")
            return 1
        presence_token = reply.get("access_token")
        if not isinstance(presence_token, str) or not presence_token:
            sys.stderr.write("Epic did not return an access token. Sign in again.\n")
            return 1
        scope = reply.get("scope", "")
        if not isinstance(scope, str):
            sys.stderr.write("The token answer has an invalid scope.\n")
            return 1

        # Line one: the scope, exactly as Epic wrote it.
        print(scope, flush=True)

        status, data = http_request(
            "GET",
            presence_rest_url(account),
            {"Authorization": "Bearer " + presence_token},
        )
        if not 200 <= status < 300:
            sys.stderr.write("The presence read returned " + str(status) + ".\n")
            return 1
        text = data.decode("utf-8", "replace").strip()

        # Line two: the presence JSON, as Epic wrote it.
        print(text, flush=True)

        try:
            document = json.loads(text)
        except ValueError:
            sys.stderr.write("The presence answer is not JSON.\n")
            return 1
        try:
            count = players_left(self_props(document))
        except (ValueError, TypeError, AttributeError):
            sys.stderr.write("The presence answer is not in the expected format.\n")
            return 1
        if count is None:
            sys.stderr.write("The self record has no players-left prop.\n")
        else:
            sys.stderr.write("Players left: " + str(count) + ".\n")
        return 0
    except (OSError, http.client.HTTPException) as error:
        sys.stderr.write("The check failed: " + str(error) + "\n")
        return 1


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
