#!/usr/bin/env python3
"""Live experiments on the party mode channel. One write per command, then reads.

Commands:
    snapshot                 save the original member and party meta, print a summary
    set-mode                 write MatchmakingInfo (optionally the two local data slots)
    party-selected-island    add Default:SelectedIsland_j in the party meta
    party-matchmaking-info   set PartyMatchmakingInfo playlistName + playlistRevision
    restore                  put the saved values back, delete the key this tool added

Every write is followed by reads at once, +5s, +15s and +45s, so a client
revert shows its timing. The access token is never printed.
"""

import argparse
import copy
import http.client
import json
import math
import os
import secrets
import sys
import time
import urllib.error
import urllib.parse
import urllib.request

BASE = "https://party-service-prod.ol.epicgames.com"
INFO = "Default:MatchmakingInfo_j"
DATA = ("Default:MatchmakingData1_j", "Default:MatchmakingData2_j")
SELECTED = "Default:SelectedIsland_j"
PMI = "Default:PartyMatchmakingInfo_j"
REGION = "Default:RegionId_s"
SESSION_ENV = "MODE_LAUNCH_SESSION"
DEFAULT_SESSION = os.path.join(os.path.dirname(os.path.dirname(os.path.abspath(__file__))),
                               "mode-launch", ".session", "session.json")
SAVE = "/tmp/mode-experiment-originals.json"
V2 = "/Fortnite.com/"


def load_session():
    path = os.environ.get(SESSION_ENV) or DEFAULT_SESSION
    try:
        with open(path, encoding="utf-8") as handle:
            data = json.load(handle)
    except (OSError, ValueError) as exc:
        raise SystemExit(f"cannot read session file {path}: {exc}") from None
    if not isinstance(data, dict):
        raise SystemExit("session file is not an object")
    token = data.get("access_token")
    account_id = data.get("account_id")
    if (not isinstance(token, str) or not token.strip()
            or not isinstance(account_id, str) or not account_id.strip()):
        raise SystemExit("session has no access_token/account_id")
    return data


def _dict(value):
    return value if isinstance(value, dict) else {}


def _quote_path(value, what: str) -> str:
    """A non-blank path id, quoted so it cannot change the endpoint path."""
    if not isinstance(value, str) or not value.strip():
        raise SystemExit(f"{what} is missing or not valid")
    return urllib.parse.quote(value, safe="")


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


def call(token, method, path, body=None):
    data = None if body is None else json.dumps(body).encode()
    headers = {"Authorization": "Bearer " + token, "Accept": "application/json"}
    if data is not None:
        headers["Content-Type"] = "application/json"
    req = urllib.request.Request(BASE + path, data=data, headers=headers, method=method)
    try:
        with urllib.request.urlopen(req, timeout=30) as resp:
            return resp.status, resp.read().decode("utf-8", "replace")
    except urllib.error.HTTPError as exc:
        try:
            return exc.code, exc.read().decode("utf-8", "replace")
        except (OSError, http.client.HTTPException) as read_exc:
            raise SystemExit(f"HTTP {exc.code} reply could not be read: {read_exc}") from None
    except urllib.error.URLError as exc:
        raise SystemExit(f"network error: {exc.reason}") from None
    except (TimeoutError, OSError, http.client.HTTPException) as exc:
        raise SystemExit(f"network error: {exc}") from None


def decode(value):
    if isinstance(value, str):
        try:
            return json.loads(value)
        except ValueError:
            return value
    return value


def get_party(token, account_id):
    account = _quote_path(account_id, "account id")
    status, text = call(token, "GET", f"/party/api/v1/Fortnite/user/{account}")
    if status != 200:
        raise SystemExit(f"GET user -> HTTP {status}: {text[:300]}")
    try:
        payload = json.loads(text)
    except ValueError:
        raise SystemExit("the party reply is not valid JSON") from None
    if not isinstance(payload, dict):
        raise SystemExit("the party reply is not an object")
    if "current" in payload:
        parties = payload["current"]
    else:
        parties = []
    if not isinstance(parties, list):
        raise SystemExit("the party reply has a malformed current list")
    for party in parties:
        if not isinstance(party, dict):
            raise SystemExit("a party in the reply is not an object")
        if "members" in party:
            members = party["members"]
        else:
            members = []
        if not isinstance(members, list):
            raise SystemExit("a party member list is malformed")
        for member in members:
            if not isinstance(member, dict):
                raise SystemExit("a party member is not an object")
        if any(member.get("account_id") == account_id for member in members):
            party_id = party.get("id")
            if not isinstance(party_id, str) or not party_id.strip():
                raise SystemExit("the party has no usable id")
            return party
    raise SystemExit("no party for this account")


def my_member(party, account_id):
    members = party.get("members") if isinstance(party, dict) else None
    if not isinstance(members, list):
        raise SystemExit("the party has no member list")
    for member in members:
        if isinstance(member, dict) and member.get("account_id") == account_id:
            return member
    raise SystemExit("not a member of the party")


def mode_of(raw):
    """(LinkId, timestamp, matchmakingId, settings) from a MatchmakingInfo value."""
    if not raw:
        return None
    try:
        root = decode(raw)
        if not isinstance(root, dict):
            return None
        info = root.get("MatchmakingInfo")
        if not isinstance(info, dict):
            return None
        sel = info.get("islandSelection")
        if not isinstance(sel, dict):
            return None
        island = decode(sel.get("island")) or {}
        if not isinstance(island, dict):
            return None
        settings = island.get("MatchmakingSettingsV2") or island.get("MatchmakingSettingsV1") or {}
        if not isinstance(settings, dict):
            settings = {}
        return (island.get("LinkId"), sel.get("timestamp"), sel.get("matchmakingId"),
                {str(k).split(":")[-1]: v for k, v in settings.items()})
    except (KeyError, TypeError, ValueError, AttributeError):
        return None


def slot_of(raw):
    """Same, for a MatchmakingDataN value (islandSelection is one level up)."""
    if not raw:
        return None
    try:
        root = decode(raw)
        if not isinstance(root, dict) or not root:
            return None
        first = root[next(iter(root))]
        if not isinstance(first, dict):
            return None
        sel = first.get("islandSelection")
        if not isinstance(sel, dict):
            return None
        island = decode(sel.get("island")) or {}
        if not isinstance(island, dict):
            return None
        return (island.get("LinkId"), sel.get("timestamp"), sel.get("matchmakingId"))
    except (KeyError, TypeError, ValueError, AttributeError, StopIteration):
        return None


def print_state(token, account_id, label):
    party = get_party(token, account_id)
    member = my_member(party, account_id)
    meta = _dict(member.get("meta"))
    party_meta = _dict(party.get("meta"))
    print(f"  [{label}] member rev {member.get('revision')} party rev {party.get('revision')}")
    info = mode_of(meta.get(INFO))
    if info:
        print(f"    MatchmakingInfo   link={info[0]!r} ts={info[1]} id={info[2]}")
        print(f"                      settings={json.dumps(info[3], sort_keys=True)}")
    pmi = decode(party_meta.get(PMI)) or {}
    if not isinstance(pmi, dict):
        pmi = {}
    entry = pmi.get("PartyMatchmakingInfo") or {}
    if not isinstance(entry, dict):
        entry = {}
    print(f"    PartyMatchmaking  playlistName={entry.get('playlistName')!r} "
          f"revision={entry.get('playlistRevision')} region={entry.get('regionId')!r}")
    print(f"    SelectedIsland_j  {'present' if SELECTED in party_meta else 'absent'}")
    for key in DATA:
        print(f"    {key.split(':')[1]:<22}{slot_of(meta.get(key))}")
    return party, member


def watch(token, account_id, label, waits=(0, 5, 15, 45)):
    for wait in waits:
        if wait:
            time.sleep(wait)
        print_state(token, account_id, f"{label} +{wait}s" if wait else label)


def patch(token, url, body):
    status, text = call(token, "PATCH", url, body)
    print(f"  PATCH -> HTTP {status}")
    if status not in (200, 204):
        print("  refusal:", text[:400])
        return False
    return True


def member_url(party, account_id):
    party_id = _quote_path(party.get("id"), "party id")
    account = _quote_path(account_id, "account id")
    return f"/party/api/v1/Fortnite/parties/{party_id}/members/{account}/meta"


def settings_block(build, team, fill, ranked, matchfill, region):
    return {
        V2 + "BattleRoyale/Matchmaking:BuildMode": build,
        V2 + "BattleRoyale/Matchmaking:TeamSize": team,
        V2 + "Matchmaking:Ranked": ranked,
        V2 + "Matchmaking:SquadFill": fill,
        V2 + "Matchmaking:MatchFill": matchfill,
        V2 + "Matchmaking:Region": region,
    }


def island_value(link, settings):
    return json.dumps({
        "LinkId": link,
        "Session": {"iD": "", "joinInfo": {"joinability": "CanNotBeJoinedOrWatched", "sessionKey": ""}},
        "MatchmakingSettingsV2": settings,
    })


def cmd_snapshot(session):
    token, account_id = session["access_token"], session["account_id"]
    party = get_party(token, account_id)
    member = my_member(party, account_id)
    if "meta" in member:
        member_meta = member["meta"]
        if not isinstance(member_meta, dict):
            raise SystemExit("the member meta is not an object")
    else:
        member_meta = {}
    if "meta" in party:
        party_meta = party["meta"]
        if not isinstance(party_meta, dict):
            raise SystemExit("the party meta is not an object")
    else:
        party_meta = {}
    save = {
        "party_id": party["id"],
        "taken": time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime()),
        "member_meta": member_meta or {},
        "party_meta": party_meta or {},
    }
    try:
        flags = os.O_WRONLY | os.O_CREAT | os.O_TRUNC
        if hasattr(os, "O_NOFOLLOW"):
            flags |= os.O_NOFOLLOW
        fd = os.open(SAVE, flags, 0o600)
        try:
            os.fchmod(fd, 0o600)
            with os.fdopen(fd, "w", encoding="utf-8") as handle:
                fd = -1
                json.dump(save, handle, indent=1, sort_keys=True)
        finally:
            if fd != -1:
                os.close(fd)
    except (OSError, ValueError) as exc:
        raise SystemExit(f"cannot save originals to {SAVE}: {exc}") from None
    print(f"saved originals to {SAVE} (party {party['id']})")
    print_state(token, account_id, "now")
    return 0


def cmd_set_mode(args, session):
    token, account_id = session["access_token"], session["account_id"]
    party = get_party(token, account_id)
    member = my_member(party, account_id)
    meta = member.get("meta")
    if not isinstance(meta, dict):
        raise SystemExit("the member meta is not an object")
    if INFO not in meta:
        raise SystemExit("MatchmakingInfo is not in the member meta")

    record = decode(meta[INFO])
    if not isinstance(record, dict):
        raise SystemExit("MatchmakingInfo is not an object")
    info = record.get("MatchmakingInfo")
    if not isinstance(info, dict):
        raise SystemExit("MatchmakingInfo is missing from the member record")
    sel = info.get("islandSelection")
    if not isinstance(sel, dict):
        raise SystemExit("MatchmakingInfo.islandSelection is missing")
    settings = settings_block(args.build, args.team, args.fill, args.ranked,
                              args.matchfill, args.region)
    matchmaking_id = secrets.token_hex(16).upper()
    stamp = int(time.time()) + args.lead
    sel["island"] = island_value(args.link, settings)
    sel["timestamp"] = stamp
    sel["matchmakingId"] = matchmaking_id

    update = {INFO: json.dumps(record, separators=(",", ":"))}
    if args.mirror_data:
        for key in DATA:
            if key not in meta:
                continue
            slot = decode(meta[key])
            if not isinstance(slot, dict) or not slot:
                raise SystemExit(f"{key} is not a valid record")
            name = next(iter(slot))
            if not isinstance(slot.get(name), dict):
                raise SystemExit(f"{key} is not a valid record")
            slot[name]["islandSelection"] = copy.deepcopy(sel)
            group = slot[name].get("groupMemberData")
            if group is not None and not isinstance(group, dict):
                raise SystemExit(f"{key} has malformed groupMemberData")
            if isinstance(group, dict):
                group["iD"] = matchmaking_id
            update[key] = json.dumps(slot, separators=(",", ":"))

    print(f"target: link={args.link!r} build={args.build} team={args.team} "
          f"fill={args.fill} matchfill={args.matchfill} ts={stamp} keys={sorted(update)}")
    print_state(token, account_id, "before")
    if not args.live:
        print("dry run, nothing sent")
        return 0

    url = member_url(party, account_id)
    if not patch(token, url, {"delete": [], "revision": member.get("revision"), "update": update}):
        return 1
    watch(token, account_id, "after")
    return 0


def _party_config(party):
    """The party config for a party PATCH: absent is {}, malformed is refused."""
    if "config" not in party:
        return {}
    config = party["config"]
    if not isinstance(config, dict):
        raise SystemExit("the party config is not an object")
    return config


def cmd_party_selected(args, session):
    token, account_id = session["access_token"], session["account_id"]
    party = get_party(token, account_id)
    config = _party_config(party)
    if "meta" in party:
        meta = party["meta"]
        if not isinstance(meta, dict):
            raise SystemExit("the party meta is not an object")
    else:
        meta = {}
    if SELECTED in meta and not args.overwrite:
        raise SystemExit(f"{SELECTED} is already present; refusing to guess")
    value = json.dumps({"SelectedIsland": {"linkId": {"mnemonic": args.link, "version": -1}}},
                       separators=(",", ":"))
    update = {SELECTED: value}
    print(f"add {SELECTED} = {value}")
    print(f"region stays {meta.get(REGION)!r}")
    print_state(token, account_id, "before")
    if not args.live:
        print("dry run, nothing sent")
        return 0
    party_path = _quote_path(party.get("id"), "party id")
    url = f"/party/api/v1/Fortnite/parties/{party_path}"
    if not patch(token, url, {"revision": party.get("revision"), "config": config,
                            "meta": {"update": update}}):
        return 1
    watch(token, account_id, "after", waits=(0, 5, 15, 45))
    return 0


def cmd_party_matchmaking(args, session):
    token, account_id = session["access_token"], session["account_id"]
    party = get_party(token, account_id)
    config = _party_config(party)
    if "meta" in party:
        meta = party["meta"]
        if not isinstance(meta, dict):
            raise SystemExit("the party meta is not an object")
    else:
        meta = {}
    if PMI not in meta:
        raise SystemExit(f"{PMI} is not in the party")
    entry = decode(meta[PMI])
    if not isinstance(entry, dict):
        raise SystemExit(f"{PMI} is not an object")
    info = entry.get("PartyMatchmakingInfo")
    if not isinstance(info, dict):
        raise SystemExit("PartyMatchmakingInfo is missing")
    print(f"before: playlistName={info.get('playlistName')!r} revision={info.get('playlistRevision')} "
          f"region={info.get('regionId')!r} linkCode={info.get('linkCode')!r}")
    if "playlistRevision" not in info:
        raise SystemExit("playlistRevision is missing")
    raw_revision = info.get("playlistRevision")
    if isinstance(raw_revision, bool) or not isinstance(raw_revision, (int, float)):
        raise SystemExit("playlistRevision is not a number")
    try:
        number = float(raw_revision)
    except (TypeError, ValueError, OverflowError):
        raise SystemExit("playlistRevision is not a number") from None
    if not math.isfinite(number) or number != int(number):
        raise SystemExit("playlistRevision is not a number")
    try:
        revision = int(raw_revision)
    except (TypeError, ValueError, OverflowError):
        raise SystemExit("playlistRevision is not a number") from None
    info["playlistName"] = args.link
    info["playlistRevision"] = revision + 1
    info["regionId"] = args.region
    info["linkCode"] = args.link
    value = json.dumps(entry, separators=(",", ":"))
    print(f"after : {value}")
    print_state(token, account_id, "before")
    if not args.live:
        print("dry run, nothing sent")
        return 0
    party_path = _quote_path(party.get("id"), "party id")
    url = f"/party/api/v1/Fortnite/parties/{party_path}"
    if not patch(token, url, {"revision": party.get("revision"), "config": config,
                            "meta": {"update": {PMI: value}}}):
        return 1
    watch(token, account_id, "after", waits=(0, 5, 15, 45))
    return 0


def cmd_restore(session, args):
    token, account_id = session["access_token"], session["account_id"]
    try:
        with open(SAVE, encoding="utf-8") as handle:
            save = json.load(handle)
    except (OSError, ValueError) as exc:
        raise SystemExit(f"cannot read saved originals {SAVE}: {exc}") from None
    if not isinstance(save, dict):
        raise SystemExit("saved originals are not an object")
    saved_party_id = save.get("party_id")
    if not isinstance(saved_party_id, str) or not saved_party_id:
        raise SystemExit("saved originals have no party id")
    saved_member_meta = save.get("member_meta")
    saved_party_meta = save.get("party_meta")
    if not isinstance(saved_member_meta, dict) or not isinstance(saved_party_meta, dict):
        raise SystemExit("saved originals have malformed meta")
    party = get_party(token, account_id)
    if party["id"] != saved_party_id:
        raise SystemExit(f"the party changed ({saved_party_id} -> {party['id']}); not restoring")
    config = _party_config(party)
    member = my_member(party, account_id)
    update = {k: v for k, v in saved_member_meta.items() if k in (INFO,) + DATA}
    old_party = saved_party_meta
    if "meta" in party:
        current = party["meta"]
        if not isinstance(current, dict):
            raise SystemExit("the party meta is not an object")
    else:
        current = {}
    party_update, party_delete = {}, []
    for key in (SELECTED, PMI):
        if key in old_party:
            if current.get(key) != old_party[key]:
                party_update[key] = old_party[key]
        elif key in current:
            party_delete.append(key)
    member_body = {"delete": [], "revision": member.get("revision"), "update": update}
    party_body = None
    if party_update or party_delete:
        party_body = {"revision": party.get("revision"), "config": config,
                      "meta": {"update": party_update, "delete": party_delete}}
    print(f"restore {sorted(update)} -> one member PATCH")
    if not patch(token, member_url(party, account_id), member_body):
        return 1
    if party_body is not None:
        print(f"restore party update={sorted(party_update)} delete={party_delete}")
        party_path = _quote_path(party.get("id"), "party id")
        if not patch(token, f"/party/api/v1/Fortnite/parties/{party_path}", party_body):
            return 1
    watch(token, account_id, "restored", waits=(0, 5))
    return 0


def parse_args(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    sub = parser.add_subparsers(dest="command", required=True)
    sub.add_parser("snapshot")
    setp = sub.add_parser("set-mode")
    setp.add_argument("--link", default="experience_br")
    setp.add_argument("--build", default="Zero")
    setp.add_argument("--team", default="Solo")
    setp.add_argument("--fill", default="NoFill")
    setp.add_argument("--ranked", default="Unranked")
    setp.add_argument("--matchfill", default="Public")
    setp.add_argument("--region", default="NA")
    setp.add_argument("--lead", type=int, default=2)
    setp.add_argument("--mirror-data", action="store_true")
    sel = sub.add_parser("party-selected-island")
    sel.add_argument("--link", required=True)
    sel.add_argument("--overwrite", action="store_true")
    pmi = sub.add_parser("party-matchmaking-info")
    pmi.add_argument("--link", required=True)
    pmi.add_argument("--region", default="NA")
    sub.add_parser("restore")
    for name in ("set-mode", "party-selected-island", "party-matchmaking-info", "restore"):
        sub.choices[name].add_argument("--live", action="store_true")
    return parser.parse_args(argv)


def main(argv=None):
    args = parse_args(argv)
    session = load_session()
    handlers = {
        "snapshot": lambda: cmd_snapshot(session),
        "set-mode": lambda: cmd_set_mode(args, session),
        "party-selected-island": lambda: cmd_party_selected(args, session),
        "party-matchmaking-info": lambda: cmd_party_matchmaking(args, session),
        "restore": lambda: cmd_restore(session, args),
    }
    return handlers[args.command]()


if __name__ == "__main__":
    sys.exit(main())
