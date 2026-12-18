"""Set the party mode in his own member islandSelection. One write, no loops.

The mode is the member ``Default:MatchmakingInfo_j`` island selection with the
largest ``timestamp``. This tool builds that value from his own current record,
changes only what was asked for, and sends it once.

Dry run by default. A live run needs ``--live``.
"""

from __future__ import annotations

import argparse
import copy
import http.client
import json
import math
import os
import re
import secrets
import sys
import time
import urllib.error
import urllib.parse
import urllib.request
from pathlib import Path

PARTY_HOST = "https://party-service-prod.ol.epicgames.com"
KEY = "Default:MatchmakingInfo_j"
PARTY_KEY = "Default:PartyMatchmakingInfo_j"
SETTING_NAMES = ("BuildMode", "TeamSize", "SquadFill", "Ranked", "Region")
STALE_REVISION = "51018"
SESSION_ENV = "MODE_LAUNCH_SESSION"
DEFAULT_SESSION = Path(__file__).resolve().parent.parent / "mode-launch" / ".session" / "session.json"
REFRESH_MARGIN_SECONDS = 120
LOGIN_COMMAND = "cd mode-launch && python3 -m modelaunch.main login --code CODE"


class ToolError(Exception):
    pass


def _quote_path(value, what: str) -> str:
    """A non-blank path id, quoted so it cannot change the endpoint path."""
    if not isinstance(value, str) or not value.strip():
        raise ToolError(f"{what} is missing or not valid")
    return urllib.parse.quote(value, safe="")


def decode(value):
    """The party service stores JSON objects as JSON strings."""
    if isinstance(value, str):
        try:
            return json.loads(value)
        except (TypeError, ValueError):
            raise ToolError("a party record is not valid JSON") from None
    return value


def _record_parts(record):
    """Return (MatchmakingInfo, islandSelection), or refuse malformed input."""
    if not isinstance(record, dict):
        raise ToolError("the member MatchmakingInfo is not an object")
    info = record.get("MatchmakingInfo")
    if not isinstance(info, dict):
        raise ToolError("MatchmakingInfo is missing from his member record")
    sel = info.get("islandSelection")
    if not isinstance(sel, dict):
        raise ToolError("MatchmakingInfo.islandSelection is missing")
    return info, sel


def _island(sel):
    """The island object inside islandSelection, or refuse malformed input."""
    if not isinstance(sel, dict):
        raise ToolError("MatchmakingInfo.islandSelection is missing")
    island = decode(sel.get("island", "{}"))
    if not isinstance(island, dict):
        raise ToolError("islandSelection.island is not an object")
    return island


def new_matchmaking_id() -> str:
    """Fresh 32 hex characters, uppercase, like the game client writes."""
    return secrets.token_hex(16).upper()


def _coerce(old, new, name="setting"):
    """Keep the type his record already uses for this setting."""
    if isinstance(old, bool):
        text = new if isinstance(new, str) else str(new)
        return text.strip().lower() in ("1", "true", "yes", "on")
    if isinstance(old, int):
        try:
            return int(new)
        except (TypeError, ValueError):
            raise ToolError(f"{name} must be a whole number, not {new!r}") from None
    if isinstance(old, float):
        try:
            return float(new)
        except (TypeError, ValueError):
            raise ToolError(f"{name} must be a number, not {new!r}") from None
    return new


def find_settings(island, info):
    """Return (dict, path) for the matchmaking settings, or (None, None).

    Reads both levels and both setting versions. Never creates a container.
    """
    for key in ("MatchmakingSettingsV2", "MatchmakingSettingsV1"):
        if isinstance(island.get(key), dict):
            return island[key], f"island.{key}"
    for key in ("MatchmakingSettingsV2", "MatchmakingSettingsV1"):
        if isinstance(info.get(key), dict):
            return info[key], f"MatchmakingInfo.{key}"
    return None, None


def build_member_record(record, link_id, settings, now, lead, matchmaking_id=None):
    """Take his own record and change only the requested fields.

    Returns a dict with ``record`` (the new value), ``changed`` (what moved),
    ``settings_path`` and ``skipped`` (settings his record does not carry).
    """
    if not isinstance(record, dict):
        raise ToolError("the member MatchmakingInfo is not an object")
    rec = copy.deepcopy(record)
    info, sel = _record_parts(rec)

    island_raw = sel.get("island")
    if island_raw is None:
        raise ToolError("islandSelection.island is missing")
    island_is_text = isinstance(island_raw, str)
    island = decode(island_raw) if island_is_text else copy.deepcopy(island_raw)
    if not isinstance(island, dict):
        raise ToolError("islandSelection.island is not an object")

    changed = {}
    if link_id:
        island["LinkId"] = link_id
        changed["island.LinkId"] = link_id

    container, path = find_settings(island, info)
    skipped = []
    if container is None:
        skipped = list(settings)
    else:
        for name, value in settings.items():
            if name in container:
                container[name] = _coerce(container[name], value, name)
                changed[f"{path}.{name}"] = container[name]
            else:
                skipped.append(name)

    timestamp = int(now) + int(lead)
    sel["timestamp"] = timestamp
    changed["islandSelection.timestamp"] = timestamp
    mid = matchmaking_id or new_matchmaking_id()
    sel["matchmakingId"] = mid
    changed["islandSelection.matchmakingId"] = mid

    sel["island"] = json.dumps(island) if island_is_text else island
    return {
        "record": rec,
        "changed": changed,
        "settings_path": path,
        "skipped": skipped,
    }


def build_patch_body(record, revision):
    """The member meta PATCH body. No meta wrapper, flat update, delete empty."""
    try:
        number = int(revision)
    except (TypeError, ValueError, OverflowError):
        raise ToolError("the member revision is missing or not a number") from None
    if isinstance(revision, bool) or not isinstance(revision, (int, float)) or number != revision:
        raise ToolError("the member revision is missing or not a number")
    return {"delete": [], "revision": number, "update": {KEY: json.dumps(record)}}


def _validate_party(party):
    """A selected party must have a usable id and a numeric revision."""
    party_id = party.get("id")
    if not isinstance(party_id, str) or not party_id.strip():
        raise ToolError("the party has no readable id")
    revision = party.get("revision")
    if isinstance(revision, bool) or not isinstance(revision, (int, float)):
        raise ToolError("the party revision is missing or not a number")
    try:
        number = int(revision)
    except (TypeError, ValueError, OverflowError):
        raise ToolError("the party revision is missing or not a number") from None
    if number != revision:
        raise ToolError("the party revision is missing or not a number")
    return party_id, number


def summarise(payload, account_id):
    """Pick his party out of the user payload and list every member selection."""
    if not isinstance(payload, dict):
        raise ToolError("user payload is not an object")
    if "current" in payload:
        parties = payload["current"]
    else:
        parties = []
    if not isinstance(parties, list):
        raise ToolError("the party reply has a malformed current list")
    for party in parties:
        if not isinstance(party, dict):
            raise ToolError("a party in the reply is not an object")
        if "members" in party:
            members = party["members"]
        else:
            members = []
        if not isinstance(members, list):
            raise ToolError("a party member list is malformed")
        for member in members:
            if not isinstance(member, dict):
                raise ToolError("a party member is not an object")
        for member in members:
            if member.get("account_id") == account_id:
                rows = []
                for other in members:
                    row = {"id": other.get("account_id"), "role": other.get("role")}
                    if "meta" in other:
                        meta = other["meta"]
                        if not isinstance(meta, dict):
                            raise ToolError("a member meta is not an object")
                    else:
                        meta = {}
                    raw = meta.get(KEY)
                    if raw:
                        obj = decode(raw)
                        if not isinstance(obj, dict):
                            raise ToolError("a member MatchmakingInfo is not an object")
                        info = obj.get("MatchmakingInfo")
                        if not isinstance(info, dict):
                            raise ToolError("MatchmakingInfo is missing from a member record")
                        sel = info.get("islandSelection")
                        if not isinstance(sel, dict):
                            raise ToolError("MatchmakingInfo.islandSelection is missing")
                        row["timestamp"] = sel.get("timestamp")
                        row["matchmakingId"] = sel.get("matchmakingId")
                        row["link"] = _island(sel).get("LinkId")
                    rows.append(row)
                _validate_party(party)
                return party, rows
    return None, []


def print_member_record(record, label):
    info, sel = _record_parts(record)
    island = _island(sel)
    print(f"  {label}: MatchmakingInfo keys {sorted(info)}")
    print(f"  {label}: islandSelection keys {sorted(sel)}")
    print(f"  {label}: island.LinkId {island.get('LinkId')!r}")
    container, path = find_settings(island, info)
    if container is None:
        print(f"  {label}: settings not found")
    else:
        shown = {k: container[k] for k in SETTING_NAMES if k in container}
        print(f"  {label}: {path} {json.dumps(shown, sort_keys=True)}")
    print(f"  {label}: timestamp {sel.get('timestamp')} matchmakingId {sel.get('matchmakingId')}")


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


class LiveTransport:
    """One HTTP call at a time, bearer token in the header only."""

    def __init__(self, token, base=PARTY_HOST):
        self.token = token
        self.base = base

    def request(self, method, path, body=None):
        url = path if path.startswith("http") else self.base + path
        data = None if body is None else json.dumps(body).encode()
        headers = {"Authorization": "Bearer " + self.token, "Accept": "application/json"}
        if data is not None:
            headers["Content-Type"] = "application/json"
        req = urllib.request.Request(url, data=data, headers=headers, method=method)
        try:
            with urllib.request.urlopen(req, timeout=25) as resp:
                return resp.status, resp.read().decode("utf-8", "replace")
        except urllib.error.HTTPError as exc:
            try:
                return exc.code, exc.read().decode("utf-8", "replace")
            except (OSError, http.client.HTTPException) as read_exc:
                raise ToolError(f"network error: {read_exc}") from None
        except urllib.error.URLError as exc:
            raise ToolError(f"network error: {exc.reason}") from None
        except TimeoutError:
            raise ToolError("network error: the request timed out") from None
        except (OSError, http.client.HTTPException) as exc:
            raise ToolError(f"network error: {exc}") from None


def session_file() -> Path:
    """The mode-launch session file. MODE_LAUNCH_SESSION moves it."""
    chosen = os.environ.get(SESSION_ENV, "").strip()
    return Path(chosen).expanduser() if chosen else DEFAULT_SESSION


def load_session(path=None):
    """Read the mode-launch session. Never print the token."""
    path = Path(path) if path else session_file()
    if not path.exists():
        raise ToolError(f"no session file at {path}; run: {LOGIN_COMMAND}")
    try:
        data = json.loads(path.read_text(encoding="utf-8"))
    except (OSError, ValueError):
        raise ToolError(f"the session file at {path} is damaged; run: {LOGIN_COMMAND}") from None
    token = data.get("access_token") if isinstance(data, dict) else None
    account = data.get("account_id") if isinstance(data, dict) else None
    if (not isinstance(token, str) or not token.strip()
            or not isinstance(account, str) or not account.strip()):
        raise ToolError(f"the session file has no sign-in; run: {LOGIN_COMMAND}")
    if "expires_at" not in data:
        expires_at = 0.0
    else:
        raw_expiry = data["expires_at"]
        if isinstance(raw_expiry, bool):
            raise ToolError(f"the session file at {path} is damaged; run: {LOGIN_COMMAND}")
        try:
            expires_at = float(raw_expiry)
        except (TypeError, ValueError, OverflowError):
            raise ToolError(f"the session file at {path} is damaged; run: {LOGIN_COMMAND}") from None
        if not math.isfinite(expires_at) or expires_at < 0 or expires_at > 10 ** 12:
            raise ToolError(f"the session file at {path} is damaged; run: {LOGIN_COMMAND}")
    if expires_at - REFRESH_MARGIN_SECONDS <= time.time():
        raise ToolError(f"the session is expired; run: {LOGIN_COMMAND}")
    return data


def _is_stale(text):
    """The service names the error and gives the numeric code 51018."""
    text = text or ""
    return "stale_revision" in text or STALE_REVISION in text


def _revision_from_error(text):
    """Read the current revision from a stale-revision reply.

    The reply may carry the number in a JSON field or in the error message.
    Never take the numeric error code (51018) as a revision.
    """
    raw = text or ""
    cleaned = re.sub(r'"(?:numericErrorCode|errorCode)"\s*:\s*("[^"]*"|\d+)', "", raw)
    candidates = []
    for pattern in (
        r'"revision"\s*:\s*(\d+)',
        r'"(?:current|expected|actual|server|latest)Revision"\s*:\s*(\d+)',
        r'"(?:current|expected|actual|server|latest)_revision"\s*:\s*(\d+)',
    ):
        found = re.search(pattern, raw)
        if found:
            candidates.append(int(found.group(1)))
    for pattern in (
        r"(?:current|expected|actual|server|latest)\s+(?:one|revision)\s*(?:is|:)?\s*[\[\(]?\s*(\d+)",
        r"revision[^0-9]{0,30}(\d+)",
    ):
        found = re.search(pattern, cleaned, re.IGNORECASE)
        if found:
            candidates.append(int(found.group(1)))
    for value in candidates:
        if value != int(STALE_REVISION):
            return value
    return None


def _user_reply(text):
    """Parse one user reply, or raise ToolError for malformed JSON."""
    try:
        payload = json.loads(text)
    except (TypeError, ValueError):
        raise ToolError("the party reply is not valid JSON") from None
    if not isinstance(payload, dict):
        raise ToolError("the party reply is not a JSON object")
    return payload


def _my_member(party, account_id):
    """His own member record in the party, or refuse malformed input."""
    members = party.get("members") if isinstance(party, dict) else None
    if not isinstance(members, list):
        raise ToolError("the party has no member list")
    for member in members:
        if isinstance(member, dict) and member.get("account_id") == account_id:
            return member
    raise ToolError("your member record is missing from the party")


def _member_record(member):
    """His member MatchmakingInfo value, or refuse malformed input."""
    meta = member.get("meta") if isinstance(member, dict) else None
    if not isinstance(meta, dict) or not meta.get(KEY):
        raise ToolError("your member record has no MatchmakingInfo")
    return decode(meta[KEY])


def _timestamp_value(value):
    """A timestamp safe to compare, even when malformed input has another type."""
    if isinstance(value, bool) or not isinstance(value, (int, float)):
        return 0
    return value


def run(args, transport, account_id, now_fn=time.time, sleep_fn=time.sleep):
    """Do the five steps in order and print every one."""
    account = _quote_path(account_id, "account id")
    print("step 1: read the party")
    status, text = transport.request("GET", f"/party/api/v1/Fortnite/user/{account}")
    print(f"  GET user -> HTTP {status}")
    if status != 200:
        raise ToolError(f"cannot read the party: HTTP {status} {text[:300]}")
    party, rows = summarise(_user_reply(text), account_id)
    if party is None:
        raise ToolError("not in a party; open the lobby or create a party first")
    party_id, party_revision = _validate_party(party)

    print(f"  party id: {party_id}")
    print(f"  party revision: {party_revision}")
    mine = [r for r in rows if r["id"] == account_id]
    if not mine:
        raise ToolError("your member record is missing from the party")
    print(f"  members: {len(rows)}")
    best = max((_timestamp_value(r.get("timestamp")) for r in rows), default=0)
    for row in rows:
        mark = " <- winner" if _timestamp_value(row.get("timestamp")) == best else ""
        print(f"  member {row['id']} role {row.get('role')} link {row.get('link')!r} "
              f"timestamp {row.get('timestamp')} matchmakingId {row.get('matchmakingId')}{mark}")

    member = _my_member(party, account_id)
    record = _member_record(member)
    member_revision = member.get("revision")
    print(f"  your member revision: {member_revision}")
    print_member_record(record, "yours now")

    print("step 2: build the new value from your own record")
    settings = {}
    for name, value in (("BuildMode", args.build), ("TeamSize", args.team),
                        ("SquadFill", args.fill), ("Ranked", args.ranked),
                        ("Region", args.region)):
        if value is not None:
            settings[name] = value
    built = build_member_record(record, args.link, settings, now_fn(), args.lead)
    print(f"  settings path: {built['settings_path']}")
    for key, value in built["changed"].items():
        print(f"  change {key} -> {value!r}")
    if built["skipped"]:
        print(f"  not in your record, left alone: {built['skipped']}")
    print_member_record(built["record"], "new value")

    body = build_patch_body(built["record"], member_revision)
    party_path = _quote_path(party_id, "party id")
    url = f"/party/api/v1/Fortnite/parties/{party_path}/members/{account}/meta"

    print("step 3: the write")
    if not args.live:
        print("  dry run, nothing sent. Body that would go to:")
        print(f"  PATCH {url}")
        print(json.dumps({**body, "update": {KEY: "<full record, printed above>"}}, indent=2))
        print("  add --live to send it")
        return 0

    status, text = transport.request("PATCH", url, body)
    print(f"  PATCH member meta -> HTTP {status}")
    if status not in (200, 204):
        if _is_stale(text):
            fresh = _revision_from_error(text)
            if fresh is None:
                raise ToolError(f"stale revision and no number in the error: {text[:300]}")
            retry = {**body, "revision": fresh}
            print(f"  stale revision, one retry at revision {fresh}")
            status, text = transport.request("PATCH", url, retry)
            print(f"  PATCH member meta -> HTTP {status}")
        if status not in (200, 204):
            raise ToolError(f"write refused: HTTP {status} {text[:300]}")

    print("step 4: read back")
    status, text = transport.request("GET", f"/party/api/v1/Fortnite/user/{account}")
    print(f"  GET user -> HTTP {status}")
    if status != 200:
        raise ToolError(f"cannot read back: HTTP {status} {text[:300]}")
    party, rows = summarise(_user_reply(text), account_id)
    if party is None:
        raise ToolError("your party is gone after the write")
    # The read-back holds the current revision, so the party write below must
    # use it rather than the stale revision captured in step 1.
    party_id, party_revision = _validate_party(party)
    member = _my_member(party, account_id)
    back = _member_record(member)
    _, sel = _record_parts(back)
    print_member_record(back, "read back")
    stable = "kept" if _island(sel).get("LinkId") == args.link else "CHANGED"
    kept_id = "kept" if sel.get("matchmakingId") == built["changed"]["islandSelection.matchmakingId"] else "CHANGED"
    print(f"  LinkId {stable} | new matchmakingId {kept_id} | timestamp {sel.get('timestamp')}")

    if args.rejoin:
        print("step 5: rejoin")
        if "meta" in party:
            raw_meta = party["meta"]
            if not isinstance(raw_meta, dict):
                raise ToolError("the party meta is not an object")
            meta = dict(raw_meta)
        else:
            meta = {}
        if PARTY_KEY in meta:
            pmi = decode(meta[PARTY_KEY])
            if not isinstance(pmi, dict):
                raise ToolError("the party PartyMatchmakingInfo is not an object")
            entry = pmi.get("PartyMatchmakingInfo")
            if not isinstance(entry, dict):
                raise ToolError("the party PartyMatchmakingInfo is missing")
            entry["playlistName"] = args.link
            meta[PARTY_KEY] = json.dumps(pmi)
            if "config" not in party:
                config = {}
            else:
                config = party["config"]
                if not isinstance(config, dict):
                    raise ToolError("the party config is not an object")
            party_path = _quote_path(party_id, "party id")
            status, text = transport.request(
                "PATCH", f"/party/api/v1/Fortnite/parties/{party_path}",
                {"revision": party_revision, "config": config,
                 "meta": {"update": {PARTY_KEY: meta[PARTY_KEY]}}})
            print(f"  PATCH party meta + config -> HTTP {status}")
            if status not in (200, 204):
                raise ToolError(f"party write refused: HTTP {status} {text[:300]}")
        else:
            print(f"  {PARTY_KEY} is not in the party, party write skipped")

        party_path = _quote_path(party_id, "party id")
        status, text = transport.request(
            "DELETE", f"/party/api/v1/Fortnite/parties/{party_path}/members/{account}")
        print(f"  DELETE own membership -> HTTP {status}")
        if status not in (200, 204):
            raise ToolError(f"removal refused: HTTP {status} {text[:300]}")

        for i in range(13):
            sleep_fn(5)
            status, text = transport.request("GET", f"/party/api/v1/Fortnite/user/{account}")
            if status != 200:
                print(f"  +{(i + 1) * 5}s: GET {status}")
                continue
            party, rows = summarise(_user_reply(text), account_id)
            if party is None:
                print(f"  +{(i + 1) * 5}s: no party")
                continue
            party_id, party_revision = _validate_party(party)
            mine = [r for r in rows if r["id"] == account_id]
            if mine:
                print(f"  +{(i + 1) * 5}s: back, link {mine[0].get('link')!r} "
                      f"timestamp {mine[0].get('timestamp')} "
                      f"matchmakingId {mine[0].get('matchmakingId')}")
                break
            print(f"  +{(i + 1) * 5}s: party back, member not yet")
    return 0


def parse_args(argv=None):
    parser = argparse.ArgumentParser(
        description="Set his member islandSelection once. Dry run unless --live.")
    parser.add_argument("--link", required=True, help="playlist mnemonic, e.g. playlist_defaultsquad")
    parser.add_argument("--build", help="MatchmakingSettings BuildMode, e.g. BR")
    parser.add_argument("--team", help="TeamSize, e.g. 4")
    parser.add_argument("--fill", help="SquadFill, e.g. Fill or NoFill")
    parser.add_argument("--ranked", help="Ranked, e.g. false")
    parser.add_argument("--region", default="NAE", help="Region (default NAE)")
    parser.add_argument("--lead", type=int, default=5,
                        help="seconds added to your timestamp (default 5, 20 is the safe maximum for a first run)")
    parser.add_argument("--rejoin", action="store_true", help="also do the party write and one member removal")
    parser.add_argument("--live", action="store_true", help="send the writes (default is a dry run)")
    parser.add_argument("--session-file", default=None,
                        help=f"session file (default {DEFAULT_SESSION}, or ${SESSION_ENV})")
    return parser.parse_args(argv)


def main(argv=None, transport=None, session=None, now_fn=time.time, sleep_fn=time.sleep):
    args = parse_args(argv)
    try:
        if transport is None or session is None:
            session = session or load_session(args.session_file or session_file())
            transport = transport or LiveTransport(session["access_token"])
        return run(args, transport, session["account_id"], now_fn=now_fn, sleep_fn=sleep_fn)
    except ToolError as exc:
        print(f"stopped: {exc}")
        return 1


if __name__ == "__main__":
    sys.exit(main())
