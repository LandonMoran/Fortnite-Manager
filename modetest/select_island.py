"""Set the party mode in his own member islandSelection. One write, no loops.

The mode is the member ``Default:MatchmakingInfo_j`` island selection with the
largest ``timestamp``. This tool builds that value from his own current record,
changes only what was asked for, and sends it once.

Dry run by default. A live run needs ``--live``.
"""

from __future__ import annotations

import argparse
import copy
import json
import os
import re
import secrets
import sys
import time
import urllib.error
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


def decode(value):
    """The party service stores JSON objects as JSON strings."""
    if isinstance(value, str):
        return json.loads(value)
    return value


def new_matchmaking_id() -> str:
    """Fresh 32 hex characters, uppercase, like the game client writes."""
    return secrets.token_hex(16).upper()


def _coerce(old, new):
    """Keep the type his record already uses for this setting."""
    if isinstance(old, bool):
        return new.strip().lower() in ("1", "true", "yes", "on")
    if isinstance(old, int):
        return int(new)
    if isinstance(old, float):
        return float(new)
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
    rec = copy.deepcopy(record)
    info = rec.get("MatchmakingInfo")
    if not isinstance(info, dict):
        raise ToolError("MatchmakingInfo is missing from his member record")
    sel = info.get("islandSelection")
    if not isinstance(sel, dict):
        raise ToolError("MatchmakingInfo.islandSelection is missing")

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
                container[name] = _coerce(container[name], value)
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
    return {"delete": [], "revision": int(revision), "update": {KEY: json.dumps(record)}}


def summarise(payload, account_id):
    """Pick his party out of the user payload and list every member selection."""
    if not isinstance(payload, dict):
        raise ToolError("user payload is not an object")
    parties = payload.get("current") or []
    for party in parties:
        members = party.get("members") or []
        for member in members:
            if member.get("account_id") == account_id:
                rows = []
                for other in members:
                    row = {"id": other.get("account_id"), "role": other.get("role")}
                    raw = (other.get("meta") or {}).get(KEY)
                    if raw:
                        obj = decode(raw)
                        sel = obj["MatchmakingInfo"]["islandSelection"]
                        row["timestamp"] = sel.get("timestamp")
                        row["matchmakingId"] = sel.get("matchmakingId")
                        row["link"] = decode(sel.get("island", "{}")).get("LinkId")
                    rows.append(row)
                return party, rows
    return None, []


def print_member_record(record, label):
    info = record["MatchmakingInfo"]
    sel = info["islandSelection"]
    island = decode(sel["island"])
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
            return exc.code, exc.read().decode("utf-8", "replace")
        except urllib.error.URLError as exc:
            raise ToolError(f"network error: {exc.reason}") from None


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
    except ValueError:
        raise ToolError(f"the session file at {path} is damaged; run: {LOGIN_COMMAND}") from None
    if not isinstance(data, dict) or not data.get("access_token") or not data.get("account_id"):
        raise ToolError(f"the session file has no sign-in; run: {LOGIN_COMMAND}")
    if float(data.get("expires_at") or 0) - REFRESH_MARGIN_SECONDS <= time.time():
        raise ToolError(f"the session is expired; run: {LOGIN_COMMAND}")
    return data


def _is_stale(text):
    """The service names the error and gives the numeric code 51018."""
    text = text or ""
    return "stale_revision" in text or STALE_REVISION in text


def _revision_from_error(text):
    for pattern in (r'"revision"\s*:\s*(\d+)', r"revision[^0-9]{0,30}(\d+)"):
        found = re.search(pattern, text or "")
        if found:
            return int(found.group(1))
    return None


def run(args, transport, account_id, now_fn=time.time, sleep_fn=time.sleep):
    """Do the five steps in order and print every one."""
    print("step 1: read the party")
    status, text = transport.request("GET", f"/party/api/v1/Fortnite/user/{account_id}")
    print(f"  GET user -> HTTP {status}")
    if status != 200:
        raise ToolError(f"cannot read the party: HTTP {status} {text[:300]}")
    party, rows = summarise(json.loads(text), account_id)
    if party is None:
        raise ToolError("not in a party; open the lobby or create a party first")

    print(f"  party id: {party.get('id')}")
    print(f"  party revision: {party.get('revision')}")
    mine = [r for r in rows if r["id"] == account_id][0]
    print(f"  members: {len(rows)}")
    best = max((r.get("timestamp") or 0) for r in rows)
    for row in rows:
        mark = " <- winner" if row.get("timestamp") == best else ""
        print(f"  member {row['id']} role {row.get('role')} link {row.get('link')!r} "
              f"timestamp {row.get('timestamp')} matchmakingId {row.get('matchmakingId')}{mark}")

    member = [m for m in party["members"] if m["account_id"] == account_id][0]
    record = decode((member.get("meta") or {})[KEY])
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
    url = f"/party/api/v1/Fortnite/parties/{party['id']}/members/{account_id}/meta"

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
    status, text = transport.request("GET", f"/party/api/v1/Fortnite/user/{account_id}")
    print(f"  GET user -> HTTP {status}")
    if status != 200:
        raise ToolError(f"cannot read back: HTTP {status} {text[:300]}")
    party, rows = summarise(json.loads(text), account_id)
    if party is None:
        raise ToolError("your party is gone after the write")
    member = [m for m in party["members"] if m["account_id"] == account_id][0]
    back = decode((member.get("meta") or {})[KEY])
    sel = back["MatchmakingInfo"]["islandSelection"]
    print_member_record(back, "read back")
    stable = "kept" if decode(sel["island"]).get("LinkId") == args.link else "CHANGED"
    kept_id = "kept" if sel.get("matchmakingId") == built["changed"]["islandSelection.matchmakingId"] else "CHANGED"
    print(f"  LinkId {stable} | new matchmakingId {kept_id} | timestamp {sel.get('timestamp')}")

    if args.rejoin:
        print("step 5: rejoin")
        meta = dict(party.get("meta") or {})
        if PARTY_KEY in meta:
            pmi = decode(meta[PARTY_KEY])
            pmi["PartyMatchmakingInfo"]["playlistName"] = args.link
            meta[PARTY_KEY] = json.dumps(pmi)
            status, text = transport.request(
                "PATCH", f"/party/api/v1/Fortnite/parties/{party['id']}",
                {"revision": party.get("revision"), "config": party.get("config"),
                 "meta": {"update": {PARTY_KEY: meta[PARTY_KEY]}}})
            print(f"  PATCH party meta + config -> HTTP {status}")
            if status not in (200, 204):
                raise ToolError(f"party write refused: HTTP {status} {text[:300]}")
        else:
            print(f"  {PARTY_KEY} is not in the party, party write skipped")

        status, text = transport.request(
            "DELETE", f"/party/api/v1/Fortnite/parties/{party['id']}/members/{account_id}")
        print(f"  DELETE own membership -> HTTP {status}")
        if status not in (200, 204):
            raise ToolError(f"removal refused: HTTP {status} {text[:300]}")

        for i in range(13):
            sleep_fn(5)
            status, text = transport.request("GET", f"/party/api/v1/Fortnite/user/{account_id}")
            if status != 200:
                print(f"  +{(i + 1) * 5}s: GET {status}")
                continue
            party, rows = summarise(json.loads(text), account_id)
            if party is None:
                print(f"  +{(i + 1) * 5}s: no party")
                continue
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
