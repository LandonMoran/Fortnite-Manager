#!/usr/bin/env python3
"""mock_server.py - local stand-in for the Epic services leader.py calls.

For tests only. It never contacts Epic. It answers the token, account lookup,
party, invite, meta, leave and kill-session routes with small fake bodies, and
it makes one fake player join a few seconds after the party is created so that
`watch` has a change to print.

Run:  python3 mock_server.py --port 8765
"""

from __future__ import annotations

import argparse
import json
import threading
import time
import uuid
from datetime import datetime, timezone
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import unquote, urlparse

LEADER_ID = "11111111111111111111111111111111"
LEADER_NAME = "LeaderMock"
PLAYER_ID = "22222222222222222222222222222222"
PLAYER_NAME = "PlayerMock"
OTHER_ID = "33333333333333333333333333333333"

STATE = {"party": None, "invites": [], "killed": []}


def iso_now() -> str:
    return datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%S.%f")[:-3] + "Z"


def error(code: str, message: str, numeric: int, status: int) -> tuple:
    return status, {
        "errorCode": "errors.com.epicgames.social.party." + code,
        "errorMessage": message,
        "numericErrorCode": numeric,
        "originatingService": "party",
        "intent": "prod",
    }


def make_party() -> dict:
    return {
        "id": uuid.uuid4().hex,
        "created_at": iso_now(),
        "updated_at": iso_now(),
        "config": {
            "type": "DEFAULT",
            "joinability": "OPEN",
            "discoverability": "ALL",
            "sub_type": "default",
            "max_size": 16,
            "invite_ttl": 14400,
            "intention_ttl": 60,
            "join_confirmation": False,
            "leader_id": LEADER_ID,
        },
        "meta": {
            "urn:epic:cfg:build-id_s": "1:3:45178693",
            "urn:epic:cfg:accepting-members_b": "true",
            "Default:PartyMatchmakingInfo_j": json.dumps(
                {
                    "PartyMatchmakingInfo": {
                        "buildId": -1,
                        "hotfixVersion": -1,
                        "regionId": "",
                        "playlistName": "None",
                        "playlistRevision": 0,
                        "tournamentId": "",
                        "eventWindowId": "",
                        "linkCode": "",
                    }
                }
            ),
        },
        "members": [
            {
                "account_id": LEADER_ID,
                "meta": {"urn:epic:member:dn_s": LEADER_NAME},
                "connections": [
                    {
                        "id": "%s@prod.ol.epicgames.com/V2:Fortnite:WIN::MOCK" % LEADER_ID,
                        "meta": {
                            "urn:epic:conn:platform_s": "WIN",
                            "urn:epic:conn:type_s": "game",
                        },
                        "connected_at": iso_now(),
                        "updated_at": iso_now(),
                        "yield_leadership": False,
                    }
                ],
                "revision": 1,
                "role": "CAPTAIN",
                "joined_at": iso_now(),
                "updated_at": iso_now(),
            }
        ],
        "invites": [],
        "applicants": [],
        "intentions": [],
        "revision": 1,
    }


def add_player_later(delay: float = 3.0) -> None:
    def worker() -> None:
        time.sleep(delay)
        party = STATE["party"]
        if not party:
            return
        if any(m["account_id"] == PLAYER_ID for m in party["members"]):
            return
        party["members"].append(
            {
                "account_id": PLAYER_ID,
                "meta": {
                    "urn:epic:member:dn_s": PLAYER_NAME,
                    "Default:MatchmakingInfo_j": json.dumps(
                        {
                            "MatchmakingInfo": {
                                "islandSelection": {
                                    "island": json.dumps(
                                        {
                                            "LinkId": "playlist_default",
                                            "Session": {
                                                "iD": "",
                                                "joinInfo": {
                                                    "joinability": "CanNotBeJoinedOrWatched",
                                                    "sessionKey": "",
                                                },
                                            },
                                        }
                                    ),
                                    "timestamp": int(time.time()),
                                },
                                "readyStatus": "NotReady",
                                "playlistVersion": -1,
                            }
                        }
                    ),
                },
                "connections": [],
                "revision": 1,
                "role": "MEMBER",
                "joined_at": iso_now(),
                "updated_at": iso_now(),
            }
        )
        party["revision"] += 1
        party["updated_at"] = iso_now()

    threading.Thread(target=worker, daemon=True).start()


class Handler(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"

    def log_message(self, fmt, *args):  # keep test output small
        pass

    # -- helpers ---------------------------------------------------------

    def send_json(self, status: int, payload) -> None:
        raw = json.dumps(payload).encode("utf-8")
        self.send_response(status)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(raw)))
        self.end_headers()
        self.wfile.write(raw)

    def send_empty(self, status: int) -> None:
        self.send_response(status)
        self.send_header("Content-Length", "0")
        self.end_headers()

    def read_body(self) -> dict:
        length = int(self.headers.get("Content-Length") or 0)
        if not length:
            return {}
        try:
            return json.loads(self.rfile.read(length))
        except ValueError:
            return {}

    def token_value(self) -> str:
        header = self.headers.get("Authorization", "")
        return header[7:] if header.lower().startswith("bearer ") else ""

    # -- routing ---------------------------------------------------------

    def do_GET(self) -> None:
        path = urlparse(self.path).path
        if path.startswith("/account/api/public/account/displayName/"):
            name = unquote(path.rsplit("/", 1)[-1]).lower()
            if name == LEADER_NAME.lower():
                return self.send_json(200, {"id": LEADER_ID, "displayName": LEADER_NAME})
            if name == PLAYER_NAME.lower():
                return self.send_json(200, {"id": PLAYER_ID, "displayName": PLAYER_NAME})
            return self.send_json(404, {"errorCode": "errors.com.epicgames.account.account_not_found"})
        if path == "/party/api/v1/Fortnite/user/" + LEADER_ID:
            party = STATE["party"]
            return self.send_json(
                200,
                {
                    "current": [party] if party else [],
                    "pending": [],
                    "invites": [],
                    "pings": [],
                },
            )
        if path.startswith("/party/api/v1/Fortnite/parties/"):
            party_id = path.split("/")[6]
            party = STATE["party"]
            if not party or party["id"] != party_id:
                return self.send_json(*error("party_not_found", "Party does not exist.", 51002, 404))
            return self.send_json(200, party)
        if path.startswith("/links/api/fn/mnemonic/"):
            mnemonic = unquote(path.rsplit("/", 1)[-1])
            allowed = {"playlist_blastberrynobuildsolo", "playlist_default"}
            if mnemonic not in allowed:
                return self.send_json(404, {"errorCode": "errors.com.epicgames.links.link_not_found"})
            return self.send_json(
                200,
                {
                    "namespace": "fn",
                    "accountId": "epic",
                    "mnemonic": mnemonic,
                    "linkType": "BR:Playlist",
                    "metadata": {"title": "Reload - Zero Build - Solo (mock)"},
                    "version": 93,
                    "active": True,
                    "disabled": False,
                },
            )
        return self.send_json(404, {"errorCode": "errors.com.epicgames.not_found", "path": path})

    def do_POST(self) -> None:
        path = urlparse(self.path).path
        body = self.read_body()
        if path == "/account/api/oauth/token":
            return self.send_json(
                200,
                {
                    "access_token": "mock-access-" + LEADER_ID,
                    "expires_in": 7200,
                    "refresh_token": "mock-refresh-" + LEADER_ID,
                    "refresh_expires_in": 86400,
                    "token_type": "bearer",
                    "account_id": LEADER_ID,
                    "displayName": LEADER_NAME,
                },
            )
        if path == "/party/api/v1/Fortnite/parties":
            if not body.get("join_info") or not body["join_info"].get("connection"):
                return self.send_json(*error("invalid_payload", "join_info.connection is required.", 51000, 400))
            party = make_party()
            meta = body["join_info"].get("meta") or {}
            party["members"][0]["meta"].update(meta)
            STATE["party"] = party
            add_player_later()
            return self.send_json(200, party)
        if path.startswith("/party/api/v1/Fortnite/parties/") and "/invites/" in path:
            target = path.rsplit("/", 1)[-1]
            if not STATE["party"]:
                return self.send_json(*error("party_not_found", "Party does not exist.", 51002, 404))
            STATE["invites"].append({"target": target, "at": iso_now()})
            return self.send_empty(204)
        return self.send_json(404, {"errorCode": "errors.com.epicgames.not_found", "path": path})

    def do_PATCH(self) -> None:
        path = urlparse(self.path).path
        body = self.read_body()
        party = STATE["party"]
        if not party:
            return self.send_json(*error("party_not_found", "Party does not exist.", 51002, 404))
        parts = [p for p in path.split("/") if p]
        # party/api/v1/Fortnite/parties/{id}            -> party meta (6 parts)
        # party/api/v1/Fortnite/parties/{id}/members/{a}/meta -> member meta (9 parts)
        if len(parts) == 9 and parts[-1] == "meta":
            account_id = parts[-2]
            member = next((m for m in party["members"] if m["account_id"] == account_id), None)
            if not member:
                return self.send_json(*error("member_not_found", "Member not found.", 51004, 404))
            if not isinstance(body.get("delete"), list):
                return self.send_json(*error("invalid_payload", "delete must be an array.", 51000, 400))
            if int(body.get("revision", -1)) != int(member.get("revision", 0)):
                return self.send_json(
                    *error(
                        "stale_revision",
                        "Provided revision [%s] does not match the current one [%s]."
                        % (body.get("revision"), member.get("revision")),
                        51018,
                        409,
                    )
                )
            member.setdefault("meta", {}).update(body.get("update") or {})
            member["revision"] = int(member.get("revision", 0)) + 1
            member["updated_at"] = iso_now()
            party["revision"] = int(party.get("revision", 0)) + 1
            party["updated_at"] = iso_now()
            return self.send_empty(204)
        if len(parts) == 6:
            if not isinstance(body.get("config"), dict):
                return self.send_json(*error("invalid_payload", "config is required.", 51000, 400))
            if int(body.get("revision", -1)) != int(party.get("revision", 0)):
                return self.send_json(
                    *error(
                        "stale_revision",
                        "Provided revision [%s] does not match the current one [%s]."
                        % (body.get("revision"), party.get("revision")),
                        51018,
                        409,
                    )
                )
            update = (body.get("meta") or {}).get("update") or {}
            party.setdefault("meta", {}).update(update)
            party["revision"] = int(party.get("revision", 0)) + 1
            party["updated_at"] = iso_now()
            return self.send_empty(204)
        return self.send_json(404, {"errorCode": "errors.com.epicgames.not_found", "path": path})

    def do_DELETE(self) -> None:
        path = urlparse(self.path).path
        if path.startswith("/account/api/oauth/sessions/kill/"):
            STATE["killed"].append(path.rsplit("/", 1)[-1])
            return self.send_empty(204)
        if path.startswith("/party/api/v1/Fortnite/parties/"):
            party = STATE["party"]
            if not party or not path.startswith("/party/api/v1/Fortnite/parties/%s/members/" % party["id"]):
                return self.send_json(*error("party_not_found", "Party does not exist.", 51002, 404))
            account_id = path.rsplit("/", 1)[-1]
            party["members"] = [m for m in party["members"] if m["account_id"] != account_id]
            party["revision"] = int(party.get("revision", 0)) + 1
            return self.send_empty(204)
        return self.send_json(404, {"errorCode": "errors.com.epicgames.not_found", "path": path})


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--port", type=int, default=8765)
    args = parser.parse_args()
    server = ThreadingHTTPServer(("127.0.0.1", args.port), Handler)
    print("mock listening on http://127.0.0.1:%d" % args.port, flush=True)
    try:
        server.serve_forever()
    except KeyboardInterrupt:
        pass
    finally:
        server.server_close()


if __name__ == "__main__":
    main()
