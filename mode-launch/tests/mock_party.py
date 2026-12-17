"""A local fake Fortnite party service for the live tests.

It answers the party routes on 127.0.0.1: the user read, the member meta
write, the party write and the member removal. Nothing here talks to Epic.

The member record copies the real race: when the client rejoins, it writes its
own link and its own timestamp. It keeps our link only when our timestamp is
one second ahead of the one it wrote. The ``rewrite_*`` scenarios model that.
"""

from __future__ import annotations

import json
import threading
from datetime import datetime, timedelta, timezone
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import urlparse

PREFIX = "/party/api/v1/Fortnite"

ACCOUNT_ID = "5f38c3127c8f44f9b59ae33b095d60b0"
PARTY_ID = "party-1"
FRIEND_ID = "friend-1"

ACCESS = "eg1~mock-access-token-000000000000000000"

# What the tool asks for, and what the client keeps on its own.
TARGET = "playlist_nobuildbr_solo"
OWN_LINK = "playlist_blastberrynobuildsolo"

# The timestamp the client writes when it rejoins.
CLIENT_TIME = "2026-12-11T00:00:05.000Z"

STAMP = "%Y-%m-%dT%H:%M:%S.%fZ"


def parse(text):
    return datetime.strptime(text, STAMP).replace(tzinfo=timezone.utc)


def stamp(moment) -> str:
    return moment.strftime("%Y-%m-%dT%H:%M:%S.") + f"{moment.microsecond // 1000:03d}Z"


CLIENT_SECONDS = int(parse(CLIENT_TIME).timestamp())


class MockParty:
    """A tiny party service with one account and one party."""

    def __init__(self, scenario: str = "success") -> None:
        self.scenario = scenario
        self.party_id = PARTY_ID
        self.link = OWN_LINK
        self.when = parse(CLIENT_TIME)
        self.removed = False
        self.gets_since_removal = 0
        self.member_revision = 2
        self.party_revision = 5
        self.member_patches = 0
        self.party_patches = 0
        self.deletes = 0
        self.bumped = False
        self.requests: list = []
        self._server = None

    # -- setup ------------------------------------------------------------
    def start(self) -> "MockParty":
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

    def writes(self) -> list:
        return [row for row in self.requests if row["method"] != "GET"]

    def member_writes(self) -> list:
        return [row for row in self.requests
                if row["method"] == "PATCH" and row["path"].endswith("/meta")]

    # -- state ------------------------------------------------------------
    def _connection(self) -> dict:
        kind = {"matchmaking": "MATCHMAKING", "in_match": "IN_MATCH"}.get(
            self.scenario, "PARTY")
        connection = {"type": kind}
        if self.scenario == "in_match":
            connection["match_id"] = "match-1"
        return connection

    def _member(self) -> dict:
        island = {
            "LinkId": self.link,
            "playlistVersion": -1,
            "MatchmakingSettingsV2": {
                "BuildMode": "NoBuild",
                "TeamSize": "Solo",
                "SquadFill": "NoFill",
                "Ranked": False,
                "Region": "NAE",
            },
        }
        selection = {
            "island": json.dumps(island, separators=(",", ":")),
            "matchmakingId": "A" * 32,
            "bUsingGracefulUpgrade": True,
        }
        if self.when is not None:
            selection["timestamp"] = int(self.when.timestamp())
        info = {
            "MatchmakingInfo": {
                "islandSelection": selection,
                "readyStatus": "NotReady",
                "result": "None",
                "bIsEligible": True,
                "bHasOwnerStartedMM": False,
                "currentIsland": "1111-1111-1111",
                "playlistVersion": -1,
            }
        }
        member = {
            "account_id": ACCOUNT_ID,
            "revision": self.member_revision,
            "meta": {"Default:MatchmakingInfo_j": json.dumps(info)},
        }
        if self.scenario == "malformed_meta":
            member["meta"]["Default:MatchmakingInfo_j"] = "{not json"
        if self.scenario == "bad_revision":
            member["revision"] = "not-a-number"
        return member

    def _party(self) -> dict:
        members = [self._member()]
        if self.scenario == "two_member" and not self.removed:
            members.append({"account_id": FRIEND_ID, "revision": 1, "meta": {}})
        if self.scenario == "malformed_members" and not self.removed:
            members.append(123)
        party = {
            "id": self.party_id,
            "revision": self.party_revision,
            "config": {"revision": 5, "join_info": {"connection": self._connection()}},
            "members": members,
            "applicants": [],
            "invites": [],
        }
        if self.scenario == "bad_party_revision":
            party["revision"] = "not-a-number"
        if self.scenario == "malformed_config":
            party["config"] = "not-a-dict"
        return party

    # -- endpoints --------------------------------------------------------
    def _user(self):
        if self.scenario == "user_fails":
            return 500, {"errorCode": "errors.com.epicgames.common.server_error"}
        if self.scenario == "poll_fails" and self.removed:
            return 500, {"errorCode": "errors.com.epicgames.common.server_error"}
        if self.removed and self.scenario == "no_rejoin":
            # The client never comes back.
            return 200, {"current": [], "pending": []}
        if self.removed:
            self.gets_since_removal += 1
            if self.gets_since_removal == 1 and (
                self.scenario.startswith("rewrite")
                or self.scenario == "new_party_rewrite"
            ):
                # The client rejoined with its own link and its own timestamp.
                self.link = OWN_LINK
                self.when = parse(CLIENT_TIME)
            if self.gets_since_removal <= 2:
                return 200, {"current": [], "pending": []}
        payload = {"current": [self._party()], "pending": []}
        if self.scenario == "stale_once" and not self.bumped:
            # Another client write lands between our read and our write.
            self.bumped = True
            self.member_revision += 1
        return 200, payload

    def _patch_member(self, body):
        self.member_patches += 1
        body = body if isinstance(body, dict) else {}
        if set(body) != {"delete", "revision", "update"} or body.get("delete") != []:
            return 400, {"errorCode": "errors.com.epicgames.common.bad_request"}
        if int(body.get("revision") or 0) != self.member_revision:
            return 409, {"errorCode": "errors.com.epicgames.common.version_check"}
        update = body.get("update")
        if not isinstance(update, dict) or set(update) != {"Default:MatchmakingInfo_j"}:
            return 400, {"errorCode": "errors.com.epicgames.common.bad_request"}
        raw = update.get("Default:MatchmakingInfo_j")
        if not isinstance(raw, str):
            return 400, {"errorCode": "errors.com.epicgames.common.bad_request"}
        try:
            info = json.loads(raw)
        except (TypeError, ValueError):
            return 400, {"errorCode": "errors.com.epicgames.common.bad_request"}
        if not isinstance(info, dict) or set(info) != {"MatchmakingInfo"}:
            return 400, {"errorCode": "errors.com.epicgames.common.bad_request"}
        record = info.get("MatchmakingInfo")
        if not isinstance(record, dict):
            return 400, {"errorCode": "errors.com.epicgames.common.bad_request"}
        selection = record.get("islandSelection")
        if not isinstance(selection, dict):
            return 400, {"errorCode": "errors.com.epicgames.common.bad_request"}
        raw_island = selection.get("island")
        if not isinstance(raw_island, str):
            return 400, {"errorCode": "errors.com.epicgames.common.bad_request"}
        try:
            island = json.loads(raw_island)
        except (TypeError, ValueError):
            return 400, {"errorCode": "errors.com.epicgames.common.bad_request"}
        if not isinstance(island, dict) or not isinstance(island.get("MatchmakingSettingsV2"), dict):
            return 400, {"errorCode": "errors.com.epicgames.common.bad_request"}
        if record.get("readyStatus") != "NotReady" or record.get("result") != "None":
            return 400, {"errorCode": "errors.com.epicgames.common.bad_request"}
        matchmaking_id = selection.get("matchmakingId")
        if not isinstance(matchmaking_id, str) or len(matchmaking_id) != 32:
            return 400, {"errorCode": "errors.com.epicgames.common.bad_request"}
        written = selection.get("timestamp")
        if isinstance(written, bool) or not isinstance(written, int):
            return 400, {"errorCode": "errors.com.epicgames.common.bad_request"}
        if record.get("timestamp") is not None or record.get("matchmakingId") is not None:
            return 400, {"errorCode": "errors.com.epicgames.common.bad_request"}
        moment = datetime.fromtimestamp(written, tz=timezone.utc)

        if not self.removed:
            self.link = island.get("LinkId", self.link)
            self.when = moment
            self.member_revision += 1
            return 204, None
        if self.when is None or written != int(self.when.timestamp()) + 1:
            # Our write lands, then the client writes its own value back at once.
            return 200, None
        self.link = island.get("LinkId", self.link)
        self.when = moment
        self.member_revision += 1
        if self.scenario == "rewrite_always":
            self.when = moment + timedelta(seconds=1)
            self.link = OWN_LINK
            self.member_revision += 1
        return 200, None

    def _patch_party(self, body):
        self.party_patches += 1
        body = body if isinstance(body, dict) else {}
        if set(body) != {"config", "revision", "meta"}:
            return 400, {"errorCode": "errors.com.epicgames.common.bad_request"}
        meta = body.get("meta")
        if not isinstance(meta, dict) or set(meta) != {"update"}:
            return 400, {"errorCode": "errors.com.epicgames.common.bad_request"}
        update = meta.get("update")
        if not isinstance(update, dict) or set(update) != {"Default:PartyMatchmakingInfo_j"}:
            return 400, {"errorCode": "errors.com.epicgames.common.bad_request"}
        raw = update.get("Default:PartyMatchmakingInfo_j")
        if not isinstance(raw, str):
            return 400, {"errorCode": "errors.com.epicgames.common.bad_request"}
        try:
            info = json.loads(raw)
        except (TypeError, ValueError):
            return 400, {"errorCode": "errors.com.epicgames.common.bad_request"}
        entry = info.get("PartyMatchmakingInfo") if isinstance(info, dict) else None
        if not isinstance(entry, dict) or not entry.get("linkCode"):
            return 400, {"errorCode": "errors.com.epicgames.common.bad_request"}
        if body.get("config") != self._party()["config"]:
            return 400, {"errorCode": "errors.com.epicgames.common.bad_request"}
        self.party_revision += 1
        return 204, None

    def _delete_member(self):
        if self.scenario == "removal_fails":
            return 403, {"errorCode": "errors.com.epicgames.common.forbidden"}
        if self.removed:
            return 400, {"errorCode": "errors.com.epicgames.common.not_a_member"}
        self.deletes += 1
        self.removed = True
        self.gets_since_removal = 0
        if self.scenario == "no_timestamp":
            self.when = None
            self.link = OWN_LINK
        if self.scenario in ("new_party_id", "new_party_rewrite"):
            self.party_id = "party-2"
        return 204, None

    def handle(self, method: str, path: str, body, auth: str):
        self.requests.append({"method": method, "path": path, "body": body,
                              "auth": auth})
        if auth != f"bearer {ACCESS}":
            return 401, {"errorCode": "errors.com.epicgames.common.oauth.invalid_token"}
        if method == "GET" and path.startswith(PREFIX + "/user/"):
            return self._user()
        if method == "PATCH" and path.endswith("/meta") and "/members/" in path:
            return self._patch_member(body)
        if method == "PATCH" and path.startswith(PREFIX + "/parties/"):
            return self._patch_party(body)
        if method == "DELETE" and path.startswith(PREFIX + "/parties/"):
            if "/members/" in path:
                return self._delete_member()
            return 400, {"errorCode": "errors.com.epicgames.common.bad_request"}
        return 404, {"errorCode": "errors.com.epicgames.common.not_found"}

    # -- the server -------------------------------------------------------
    def _handler(self):
        epic = self

        class Handler(BaseHTTPRequestHandler):
            def log_message(self, *args):  # keep the test output clean
                pass

            def do_GET(self):
                epic._run(self, "GET")

            def do_PATCH(self):
                epic._run(self, "PATCH")

            def do_DELETE(self):
                epic._run(self, "DELETE")

        return Handler

    def _run(self, handler, method: str) -> None:
        length = int(handler.headers.get("Content-Length") or 0)
        raw = handler.rfile.read(length).decode("utf-8") if length else ""
        body = json.loads(raw) if raw.strip() else None
        status, payload = self.handle(method, urlparse(handler.path).path, body,
                                      handler.headers.get("Authorization", ""))
        data = b"" if payload is None else json.dumps(payload).encode("utf-8")
        handler.send_response(status)
        if data:
            handler.send_header("Content-Type", "application/json")
        handler.send_header("Content-Length", str(len(data)))
        handler.end_headers()
        if data:
            handler.wfile.write(data)
