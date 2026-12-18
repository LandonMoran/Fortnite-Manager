#!/usr/bin/env python3
"""leader.py - run the leader side of a two-account Fortnite mode setter.

The player's Xbox client cannot be controlled from here. This tool logs in as
a SECOND Epic account, makes that account the party leader, and writes the
playlist selection into the party. The player's console joins that party and
follows the leader's selection.

Every request is made one at a time. There are no polling loops except the
explicit `watch` command, and no retries except one rerun after a
`stale_revision` answer. Tokens are never printed.

Routes and their public sources are named in the comments above each call.
Hosts can be pointed at a local mock with the environment variables
ACCOUNT_BASE, PARTY_BASE, FORTNITE_BASE and LINKS_BASE.
"""

from __future__ import annotations

import argparse
import base64
import http.client
import json
import math
import os
import sys
import tempfile
import time
import urllib.error
import urllib.parse
import urllib.request
import uuid
from datetime import datetime, timezone
from pathlib import Path
from typing import Any, Dict, List, Optional, Tuple

# --------------------------------------------------------------------------
# Configuration
# --------------------------------------------------------------------------

# The public Fortnite PC game client credentials. They belong to Epic's own
# game client and are published, for example, in
# https://github.com/LeleDerGrasshalmi/FortniteEndpointsDocumentation/blob/main/EpicGames/AccountService/Authentication/README.md
# and https://github.com/MixV2/EpicResearch/blob/master/docs/auth/auth_clients.md
CLIENT_ID = "ec684b8c687f479fadea3cb2ad83f5c6"
CLIENT_SECRET = os.environ.get("EPIC_CLIENT_SECRET", "e1f31c211f28413186262d37a13fc84d")

ACCOUNT_BASE = os.environ.get(
    "ACCOUNT_BASE", "https://account-public-service-prod.ol.epicgames.com"
)
PARTY_BASE = os.environ.get(
    "PARTY_BASE", "https://party-service-prod.ol.epicgames.com"
)
FORTNITE_BASE = os.environ.get(
    "FORTNITE_BASE", "https://fortnite-public-service-prod11.ol.epicgames.com"
)
LINKS_BASE = os.environ.get(
    "LINKS_BASE", "https://links-public-service-live.ol.epicgames.com"
)

SESSION_DIR = Path(
    os.environ.get("LEADER_SESSION_DIR", Path(__file__).resolve().parent / "sessions")
)

# Platform string used for the party connection and for invites. "WIN" is what
# the reference clients send; XSX is valid for the console too.
PLATFORM = os.environ.get("LEADER_PLATFORM", "WIN")
CONN_TYPE = "game"
BUILD_ID = os.environ.get("LEADER_BUILD_ID", "1:3:45178693")

# Refresh the token when it is this close to expiry (seconds).
TOKEN_MARGIN = 120

# A token lifetime or expiry beyond this value is treated as malformed.
MAX_TOKEN_SECONDS = 10 * 365 * 24 * 3600
MAX_EPOCH_SECONDS = 10 ** 12

USER_AGENT = "FortniteLeader/1.0"


class LeaderError(Exception):
    """A problem the user must read. Messages never contain a token."""


def _quote_path(value, what: str) -> str:
    """A non-blank path id, quoted so it cannot change the endpoint path."""
    if not isinstance(value, str) or not value.strip():
        raise LeaderError("%s is missing or not valid." % what)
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


# --------------------------------------------------------------------------
# Small HTTP helper: one request, no retries, no token in messages
# --------------------------------------------------------------------------

def _request(
    method: str,
    url: str,
    *,
    bearer: Optional[str] = None,
    basic: Optional[str] = None,
    body: Optional[dict] = None,
    form: Optional[dict] = None,
    timeout: int = 20,
    hide_url: bool = False,
) -> Tuple[int, Any]:
    """Send exactly one HTTP request and return (status, parsed body)."""
    headers = {"Accept": "application/json", "User-Agent": USER_AGENT}
    data = None
    if form is not None:
        data = urllib.parse.urlencode(form).encode("utf-8")
        headers["Content-Type"] = "application/x-www-form-urlencoded"
    elif body is not None:
        data = json.dumps(body).encode("utf-8")
        headers["Content-Type"] = "application/json"
    if basic is not None:
        headers["Authorization"] = "Basic " + base64.b64encode(
            basic.encode("utf-8")
        ).decode("ascii")
    elif bearer is not None:
        headers["Authorization"] = "Bearer " + bearer

    request = urllib.request.Request(url, data=data, headers=headers, method=method)
    safe_url = "<redacted url>" if hide_url else url.split("?")[0]
    try:
        with urllib.request.urlopen(request, timeout=timeout) as response:
            raw = response.read()
            if not raw:
                return response.status, None
            try:
                return response.status, json.loads(raw)
            except ValueError:
                raise LeaderError(
                    "Epic sent a reply that is not JSON on %s %s" % (method, safe_url)
                ) from None
    except urllib.error.HTTPError as err:
        try:
            raw = err.read()
        except (OSError, http.client.HTTPException):
            raw = b""
        try:
            payload = json.loads(raw) if raw else None
        except ValueError:
            payload = {"raw": raw[:200].decode("utf-8", "replace")}
        return err.code, payload
    except urllib.error.URLError as err:
        raise LeaderError(
            "network error on %s %s: %s" % (method, safe_url, err.reason)
        ) from None
    except TimeoutError:
        raise LeaderError("timeout on %s %s" % (method, safe_url)) from None
    except (OSError, http.client.HTTPException) as err:
        reason = " ".join(str(err).splitlines()) or err.__class__.__name__
        raise LeaderError(
            "network error on %s %s: %s" % (method, safe_url, reason)
        ) from None


def _request_dict(value: Any, what: str) -> dict:
    if not isinstance(value, dict):
        raise LeaderError("Epic sent a %s that is not an object." % what)
    return value


def _request_list(value: Any, what: str) -> list:
    if not isinstance(value, list):
        raise LeaderError("Epic sent a %s that is not a list." % what)
    return value


def _seconds_value(value: Any, what: str) -> float:
    """A finite, non-negative number of seconds from a reply or session file."""
    if isinstance(value, bool) or not isinstance(value, (int, float, str)):
        raise LeaderError("The %s is not a usable number of seconds." % what)
    try:
        number = float(value)
    except (TypeError, ValueError, OverflowError):
        raise LeaderError("The %s is not a usable number of seconds." % what) from None
    if not math.isfinite(number) or number < 0 or number > MAX_TOKEN_SECONDS:
        raise LeaderError("The %s is not a usable number of seconds." % what)
    return number


def _epoch_value(value: Any, what: str) -> float:
    """A finite, non-negative epoch time from a reply or session file."""
    if isinstance(value, bool) or not isinstance(value, (int, float, str)):
        raise LeaderError("The %s is not a usable expiry time." % what)
    try:
        number = float(value)
    except (TypeError, ValueError, OverflowError):
        raise LeaderError("The %s is not a usable expiry time." % what) from None
    if not math.isfinite(number) or number < 0 or number > MAX_EPOCH_SECONDS:
        raise LeaderError("The %s is not a usable expiry time." % what)
    return number


def _revision_of(value: Any, what: str) -> int:
    if value is None or value == "":
        return 0
    if isinstance(value, bool) or not isinstance(value, (int, float)):
        raise LeaderError("The %s has no usable revision." % what)
    try:
        number = int(value)
    except (TypeError, ValueError, OverflowError):
        raise LeaderError("The %s has no usable revision." % what) from None
    if number != value:
        raise LeaderError("The %s has no usable revision." % what)
    return number


def epic_error(status: int, payload: Any) -> str:
    """Turn an Epic error body into one short line."""
    if isinstance(payload, dict) and payload.get("errorCode"):
        return "%s %s (numeric %s): %s" % (
            status,
            payload.get("errorCode"),
            payload.get("numericErrorCode"),
            payload.get("errorMessage"),
        )
    text = json.dumps(payload) if payload is not None else "no body"
    return "%s: %s" % (status, text[:300])


def is_stale_revision(payload: Any) -> bool:
    if not isinstance(payload, dict):
        return False
    code = str(payload.get("errorCode", ""))
    return code.endswith("stale_revision") or payload.get("numericErrorCode") == 51018


def now_iso() -> str:
    return datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")


def clock() -> str:
    return datetime.now().strftime("%H:%M:%S")


def parse_json(value: Any) -> Any:
    """Epic meta values are often JSON strings. Parse when possible."""
    if isinstance(value, str):
        try:
            return json.loads(value)
        except ValueError:
            return value
    return value


def short(value: Any, limit: int = 160) -> str:
    text = value if isinstance(value, str) else json.dumps(value, sort_keys=True)
    return text if len(text) <= limit else text[: limit - 3] + "..."


# --------------------------------------------------------------------------
# Sessions: one file per account so two accounts can run side by side
# --------------------------------------------------------------------------


def _token_request(form: dict) -> dict:
    """Exchange a code or a refresh token for an access token.

    POST {ACCOUNT_BASE}/account/api/oauth/token with HTTP Basic client auth.
    Source: EpicGames/AccountService/Authentication/README.md and the working
    kit this folder extends. token_type=eg1 asks for a signed JWT.
    """
    status, payload = _request(
        "POST",
        ACCOUNT_BASE + "/account/api/oauth/token",
        basic="%s:%s" % (CLIENT_ID, CLIENT_SECRET),
        form=form,
        hide_url=True,
    )
    if status != 200 or not isinstance(payload, dict):
        raise LeaderError("token request failed: " + epic_error(status, payload))
    access_token = payload.get("access_token")
    if not isinstance(access_token, str) or not access_token.strip():
        raise LeaderError("token request failed: no access_token")
    return payload


def _session_from_token(payload: dict, previous: Optional[dict] = None) -> dict:
    previous = previous or {}
    if "account_id" in payload:
        account_id = payload.get("account_id")
        if not isinstance(account_id, str) or not account_id.strip():
            raise LeaderError("token response had no account_id")
    else:
        account_id = previous.get("account_id")
        if not isinstance(account_id, str) or not account_id.strip():
            raise LeaderError("token response had no account_id")
    access_token = payload.get("access_token")
    if not isinstance(access_token, str) or not access_token.strip():
        raise LeaderError("token response had no access_token")
    if "refresh_token" in payload:
        refresh_token = payload.get("refresh_token")
        if not isinstance(refresh_token, str) or not refresh_token.strip():
            raise LeaderError("token response had no refresh_token")
    else:
        refresh_token = None
    if "expires_in" in payload:
        expires_in = _seconds_value(payload["expires_in"], "token expires_in")
    else:
        expires_in = 3600.0
    refresh_expires_in = None
    if "refresh_expires_in" in payload:
        refresh_expires_in = _seconds_value(
            payload["refresh_expires_in"], "token refresh_expires_in"
        )
    data = dict(previous)
    data.update(
        {
            "account_id": account_id,
            "display_name": payload.get("displayName") or data.get("display_name", ""),
            "access_token": access_token,
            "expires_at": time.time() + expires_in,
            "updated_at": now_iso(),
        }
    )
    if refresh_token is not None:
        data["refresh_token"] = refresh_token
    if refresh_expires_in is not None:
        data["refresh_expires_at"] = time.time() + refresh_expires_in
    data.setdefault("platform", PLATFORM)
    return data


class Session:
    def __init__(self, data: dict, path: Path):
        self.data = data
        self.path = path

    @property
    def account_id(self) -> str:
        return self.data["account_id"]

    @property
    def display_name(self) -> str:
        return self.data.get("display_name") or self.account_id[:8]

    def save(self) -> None:
        """Write the session file with owner-only permissions."""
        temp = None
        fd = None
        try:
            self.path.parent.mkdir(parents=True, exist_ok=True)
            try:
                os.chmod(self.path.parent, 0o700)
            except OSError:
                pass
            fd, temp = tempfile.mkstemp(
                prefix=".session-", suffix=".tmp", dir=str(self.path.parent)
            )
            os.fchmod(fd, 0o600)
            with os.fdopen(fd, "w", encoding="utf-8") as handle:
                fd = None
                handle.write(json.dumps(self.data, indent=2))
            os.replace(temp, self.path)
            temp = None
        except OSError as err:
            if fd is not None:
                try:
                    os.close(fd)
                except OSError:
                    pass
            if temp is not None:
                try:
                    os.unlink(temp)
                except OSError:
                    pass
            reason = " ".join(str(err.strerror or err).splitlines())
            raise LeaderError("could not save the session file: %s" % reason) from None

    def forget(self) -> None:
        try:
            self.path.unlink()
        except FileNotFoundError:
            pass
        except OSError as err:
            reason = " ".join(str(err.strerror or err).splitlines())
            raise LeaderError("could not delete the session file: %s" % reason) from None


def load_sessions() -> List[Session]:
    if not SESSION_DIR.is_dir():
        return []
    found = []
    for path in sorted(SESSION_DIR.glob("*.json")):
        try:
            data = json.loads(path.read_text(encoding="utf-8"))
        except (OSError, ValueError):
            continue
        if isinstance(data, dict) and data.get("account_id"):
            found.append(Session(data, path))
    return found


def pick_session(account: Optional[str]) -> Session:
    sessions = load_sessions()
    if not sessions:
        raise LeaderError("no saved session. Run: python3 leader.py login <code>")
    if account:
        want = account.strip().lower()
        for session in sessions:
            if session.account_id.lower() == want:
                return session
        for session in sessions:
            if session.display_name.lower() == want:
                return session
        for session in sessions:
            if session.account_id.lower().startswith(want):
                return session
        known = ", ".join("%s (%s)" % (s.display_name, s.account_id) for s in sessions)
        raise LeaderError("no session for %r. Saved: %s" % (account, known))
    # Default: the session used most recently.
    sessions.sort(key=lambda s: s.path.stat().st_mtime, reverse=True)
    return sessions[0]


# --------------------------------------------------------------------------
# Party helpers
# --------------------------------------------------------------------------


def default_island(link_id: str = "") -> dict:
    return {
        "LinkId": link_id,
        "Session": {
            "iD": "",
            "joinInfo": {"joinability": "CanNotBeJoinedOrWatched", "sessionKey": ""},
        },
        "MatchmakingSettingsV2": {"/Fortnite.com/Matchmaking:Region": ""},
    }


def member_ready(meta: dict) -> str:
    if not isinstance(meta, dict):
        return "unknown"
    info = parse_json(meta.get("Default:MatchmakingInfo_j")) or {}
    if isinstance(info, dict):
        inner = info.get("MatchmakingInfo")
        if isinstance(inner, dict) and inner.get("readyStatus"):
            return str(inner["readyStatus"])
    lobby = parse_json(meta.get("Default:LobbyState_j")) or {}
    if isinstance(lobby, dict):
        lobby_state = lobby.get("LobbyState")
        state = lobby_state.get("inGameReadyCheckStatus") if isinstance(lobby_state, dict) else None
        if state:
            return str(state)
    match = parse_json(meta.get("Default:FortMatchmakingMemberData_j")) or {}
    if isinstance(match, dict):
        data = match.get("FortMatchmakingMemberData")
        request = data.get("request") if isinstance(data, dict) else None
        members = request.get("members") if isinstance(request, dict) else None
        if isinstance(members, list) and members and isinstance(members[0], dict) and members[0].get("readiness"):
            return str(members[0]["readiness"])
    return "unknown"


def member_link(meta: dict) -> str:
    if not isinstance(meta, dict):
        return ""
    info = parse_json(meta.get("Default:MatchmakingInfo_j")) or {}
    if not isinstance(info, dict):
        return ""
    inner = info.get("MatchmakingInfo")
    selection = inner.get("islandSelection") if isinstance(inner, dict) else None
    island = parse_json(selection.get("island")) if isinstance(selection, dict) else {}
    if isinstance(island, dict):
        return str(island.get("LinkId") or "")
    return ""


class Leader:
    """One account acting as the party leader."""

    def __init__(self, session: Session):
        self.session = session

    # -- auth -------------------------------------------------------------

    def token(self) -> str:
        expires_at = _epoch_value(
            self.session.data.get("expires_at", 0), "session expiry"
        )
        expiring = time.time() >= expires_at - TOKEN_MARGIN
        if expiring:
            self.refresh()
        return self.session.data["access_token"]

    def refresh(self) -> None:
        refresh_token = self.session.data.get("refresh_token")
        if not refresh_token:
            raise LeaderError("session has no refresh token. Run login again.")
        payload = _token_request(
            {
                "grant_type": "refresh_token",
                "refresh_token": refresh_token,
                "token_type": "eg1",
            }
        )
        self.session.data = _session_from_token(payload, self.session.data)
        self.session.save()
        print(
            "refreshed token for %s, valid until %s (token not shown)"
            % (
                self.session.display_name,
                datetime.fromtimestamp(
                    self.session.data["expires_at"], timezone.utc
                ).strftime("%Y-%m-%d %H:%M UTC"),
            )
        )

    # -- party read -------------------------------------------------------

    def get_my_party(self) -> Optional[dict]:
        """GET /party/api/v1/Fortnite/user/{accountId}

        Source: EpicGames/PartyService/Party/PartyInfo.md and the working kit.
        """
        account_id = _quote_path(self.session.account_id, "account id")
        status, payload = _request(
            "GET",
            "%s/party/api/v1/Fortnite/user/%s" % (PARTY_BASE, account_id),
            bearer=self.token(),
        )
        if status != 200 or not isinstance(payload, dict):
            raise LeaderError("party read failed: " + epic_error(status, payload))
        if "current" not in payload:
            return None
        current = _request_list(payload["current"], "party current list")
        if not current:
            return None
        if not isinstance(current[0], dict):
            raise LeaderError("Epic sent a current party that is not an object.")
        return current[0]

    def get_party(self, party_id: str) -> dict:
        """GET /party/api/v1/Fortnite/parties/{partyId}

        Source: EpicGames/PartyService/Party/PartyInfo.md (party lookup used by
        fortnitepy's `party_lookup`).
        """
        quoted_party_id = _quote_path(party_id, "party id")
        status, payload = _request(
            "GET",
            "%s/party/api/v1/Fortnite/parties/%s" % (PARTY_BASE, quoted_party_id),
            bearer=self.token(),
        )
        if status != 200 or not isinstance(payload, dict):
            raise LeaderError("party lookup failed: " + epic_error(status, payload))
        party_id_value = payload.get("id")
        if not isinstance(party_id_value, str) or not party_id_value:
            raise LeaderError("party lookup returned no usable party id.")
        return payload

    def require_party(self) -> dict:
        party_id = self.session.data.get("party_id")
        if not party_id:
            raise LeaderError("no party id in this session. Run: create")
        party = self.get_party(party_id)
        if not self.my_member(party):
            raise LeaderError(
                "this account is not in party %s any more. Run: create" % party_id
            )
        return party

    def my_member(self, party: dict) -> Optional[dict]:
        if "members" not in party:
            return None
        members = _request_list(party["members"], "party members list")
        for member in members:
            if not isinstance(member, dict):
                raise LeaderError("Epic sent a party member that is not an object.")
            if member.get("account_id") == self.session.account_id:
                return member
        return None

    def am_leader(self, party: dict) -> bool:
        member = self.my_member(party)
        if not member:
            return False
        if member.get("role") == "CAPTAIN":
            return True
        config = party.get("config")
        leader_id = config.get("leader_id", "") if isinstance(config, dict) else ""
        return str(leader_id) == self.session.account_id

    # -- create -----------------------------------------------------------

    def create_party(self) -> dict:
        """POST /party/api/v1/Fortnite/parties

        Route and body shape: fortnitepy `party_create`
        (https://github.com/Terbau/fortnitepy/blob/master/fortnitepy/http.py,
        config + join_info.connection + join_info.meta) and
        EpicGames/PartyService/Party/Join.md for the connection/member meta keys.
        The connection id is an XMPP-style JID. This tool does not open XMPP, so
        the party is read by polling; the id only marks the leader's connection.
        """
        jid = "%s@prod.ol.epicgames.com/V2:Fortnite:%s::%s" % (
            self.session.account_id,
            PLATFORM,
            uuid.uuid4().hex.upper(),
        )
        body = {
            "config": {
                "joinability": "OPEN",
                "discoverability": "ALL",
                "max_size": 16,
                "partition_id": 0,
                "intention_ttl": 60,
                "invite_ttl": 14400,
                "join_confirmation": False,
                "meta": {
                    "urn:epic:cfg:party-type-id_s": "default",
                    "urn:epic:cfg:build-id_s": BUILD_ID,
                    "urn:epic:cfg:join-request-action_s": "Manual",
                    "urn:epic:cfg:presence-perm_s": "Anyone",
                    "urn:epic:cfg:accepting-members_b": "true",
                    "urn:epic:cfg:invite-perm_s": "Anyone",
                },
            },
            "join_info": {
                "connection": {
                    "id": jid,
                    "meta": {
                        "urn:epic:conn:platform_s": PLATFORM,
                        "urn:epic:conn:type_s": CONN_TYPE,
                    },
                    "yield_leadership": True,
                },
                "meta": {
                    "urn:epic:member:dn_s": self.session.display_name,
                    "urn:epic:member:joinrequestusers_j": json.dumps(
                        {
                            "users": [
                                {
                                    "id": self.session.account_id,
                                    "dn": self.session.display_name,
                                    "plat": PLATFORM,
                                    "data": json.dumps(
                                        {"CrossplayPreference": "1", "SubGame_u": "1"}
                                    ),
                                }
                            ]
                        }
                    ),
                },
            },
        }
        status, payload = _request(
            "POST",
            PARTY_BASE + "/party/api/v1/Fortnite/parties",
            bearer=self.token(),
            body=body,
        )
        if status not in (200, 201) or not isinstance(payload, dict):
            raise LeaderError("create party failed: " + epic_error(status, payload))
        party = payload.get("party", payload)
        if not isinstance(party, dict) or not isinstance(party.get("id"), str) or not party["id"]:
            raise LeaderError("create party returned no party id")
        self.session.data["party_id"] = party["id"]
        self.session.save()
        return party

    # -- invite -----------------------------------------------------------

    def invite(self, target_id: str) -> None:
        """POST /party/api/v1/Fortnite/parties/{partyId}/invites/{friendId}?sendPing=true

        Source: EpicGames/PartyService/Party/Invite.md (route, body, 204 answer)
        and fortnitepy `party_send_invite` (same five body keys, sendPing param).
        """
        party = self.require_party()
        body = {
            "urn:epic:cfg:build-id_s": BUILD_ID,
            "urn:epic:conn:platform_s": PLATFORM,
            "urn:epic:conn:type_s": CONN_TYPE,
            "urn:epic:invite:platformdata_s": "",
            "urn:epic:member:dn_s": self.session.display_name,
        }
        quoted_target = _quote_path(target_id, "friend id")
        quoted_party = _quote_path(party["id"], "party id")
        status, payload = _request(
            "POST",
            "%s/party/api/v1/Fortnite/parties/%s/invites/%s?sendPing=true"
            % (PARTY_BASE, quoted_party, quoted_target),
            bearer=self.token(),
            body=body,
        )
        if status in (200, 201, 204):
            print("invited %s to party %s" % (target_id, party["id"]))
            return
        code = str(payload.get("errorCode", "")) if isinstance(payload, dict) else ""
        if code.endswith("invite_already_exists"):
            print("invite already exists for %s (party %s)" % (target_id, party["id"]))
            return
        raise LeaderError("invite failed: " + epic_error(status, payload))

    def lookup_account(self, display_name: str) -> dict:
        """GET /account/api/public/account/displayName/{displayName}

        Source: fortnitepy `account_get_by_display_name`
        (https://github.com/Terbau/fortnitepy/blob/master/fortnitepy/http.py).
        """
        quoted = urllib.parse.quote(display_name, safe="")
        status, payload = _request(
            "GET",
            "%s/account/api/public/account/displayName/%s"
            % (ACCOUNT_BASE, quoted),
            bearer=self.token(),
        )
        if status != 200 or not isinstance(payload, dict):
            raise LeaderError(
                "display name lookup failed for %r: %s"
                % (display_name, epic_error(status, payload))
            )
        found_id = payload.get("id")
        if not isinstance(found_id, str) or not found_id:
            raise LeaderError("display name lookup returned no usable account id.")
        return payload

    # -- meta writes ------------------------------------------------------

    def patch_member_meta(self, update: dict) -> dict:
        """PATCH /party/api/v1/Fortnite/parties/{partyId}/members/{accountId}/meta

        Body is {delete: [], revision, update} with the MEMBER revision and no
        meta wrapper. Source: EpicGames/PartyService/Party/UpdatePartyMember.md,
        plus the working kit's proven call. One rerun is allowed after
        stale_revision.
        """
        party_id = self.session.data.get("party_id")
        if not party_id:
            raise LeaderError("no party id in this session. Run: create")
        for attempt in (1, 2):
            party = self.get_party(party_id)
            member = self.my_member(party)
            if not member:
                raise LeaderError("this account is not in the party. Run: create")
            body = {
                "delete": [],
                "revision": _revision_of(member.get("revision"), "member reply"),
                "update": update,
            }
            status, payload = _request(
                "PATCH",
                "%s/party/api/v1/Fortnite/parties/%s/members/%s/meta"
                % (
                    PARTY_BASE,
                    _quote_path(party_id, "party id"),
                    _quote_path(self.session.account_id, "account id"),
                ),
                bearer=self.token(),
                body=body,
            )
            if status in (200, 204):
                return party
            if attempt == 1 and is_stale_revision(payload):
                print("member revision was stale, re-read the party once")
                continue
            raise LeaderError("member meta write failed: " + epic_error(status, payload))
        raise LeaderError("member meta write failed after one stale_revision rerun")

    def patch_party_meta(self, update: dict) -> dict:
        """PATCH /party/api/v1/Fortnite/parties/{partyId}

        Body is {revision, config, meta: {update: {...}}} with the PARTY revision
        and its full config. Source: EpicGames/PartyService/Party/UpdateParty.md.
        One rerun only.
        """
        party_id = self.session.data.get("party_id")
        if not party_id:
            raise LeaderError("no party id in this session. Run: create")
        for attempt in (1, 2):
            party = self.get_party(party_id)
            if "config" not in party:
                config = {}
            else:
                config = party["config"]
                if not isinstance(config, dict):
                    raise LeaderError("Epic sent a party config that is not an object.")
            body = {
                "revision": _revision_of(party.get("revision"), "party reply"),
                "config": config,
                "meta": {"update": update},
            }
            status, payload = _request(
                "PATCH",
                "%s/party/api/v1/Fortnite/parties/%s"
                % (PARTY_BASE, _quote_path(party_id, "party id")),
                bearer=self.token(),
                body=body,
            )
            if status in (200, 204):
                return party
            if attempt == 1 and is_stale_revision(payload):
                print("party revision was stale, re-read the party once")
                continue
            raise LeaderError("party meta write failed: " + epic_error(status, payload))
        raise LeaderError("party meta write failed after one stale_revision rerun")

    # -- playlist ---------------------------------------------------------

    def check_mnemonic(self, mnemonic: str) -> None:
        """GET {LINKS_BASE}/links/api/fn/mnemonic/{mnemonic}

        Source: EpicGames/LinksService/Mnemonic/Info.md. A 404 means Epic does
        not know the code, so writing it would be ignored.
        """
        status, payload = _request(
            "GET",
            "%s/links/api/fn/mnemonic/%s"
            % (LINKS_BASE, urllib.parse.quote(mnemonic, safe="")),
            bearer=self.token(),
        )
        if status == 404:
            raise LeaderError(
                "Epic does not know mnemonic %r, so the party would ignore it"
                % mnemonic
            )
        if status != 200:
            raise LeaderError("mnemonic check failed: " + epic_error(status, payload))
        if not isinstance(payload, dict):
            raise LeaderError("mnemonic check returned no usable record.")
        metadata = payload.get("metadata")
        title = (metadata.get("title") if isinstance(metadata, dict) else None) or payload.get("mnemonic")
        print("mnemonic %s resolves: %s" % (mnemonic, title))

    def set_playlist(self, mnemonic: str) -> None:
        """Write islandSelection into this account's own member meta, then the
        party meta playlistName, then read the party back.

        Member meta shape: Christian1100/Fortnite-Matchmaking-Bot `party.py`
        (Default:MatchmakingInfo_j -> MatchmakingInfo -> islandSelection) and
        fnbr.js resources/structs.ts (FortnitePartyMemberIsland: LinkId, Session,
        MatchmakingSettingsV2). Party key name:
        fortnitepy/fortnitepy/party.py (Default:PartyMatchmakingInfo_j with
        playlistName). The console follows the LEADER's member entry, which is
        why the write must come from this second account.
        """
        self.check_mnemonic(mnemonic)
        party = self.require_party()
        member = self.my_member(party)
        member_record = member or {}
        if "meta" not in member_record:
            meta = {}
        else:
            meta = _request_dict(member_record["meta"], "member meta")

        if "Default:MatchmakingInfo_j" not in meta:
            info = {"MatchmakingInfo": {}}
        else:
            info = parse_json(meta["Default:MatchmakingInfo_j"])
            if not isinstance(info, dict):
                raise LeaderError("member Default:MatchmakingInfo_j is not an object.")
            if "MatchmakingInfo" in info:
                if not isinstance(info["MatchmakingInfo"], dict):
                    raise LeaderError("member MatchmakingInfo is not an object.")
            elif isinstance(info.get("islandSelection"), dict):
                # Legacy shape: islandSelection sits directly on the record.
                info = {"MatchmakingInfo": info}
            else:
                raise LeaderError("member MatchmakingInfo is missing or malformed.")
        matchmaking = info["MatchmakingInfo"]

        if "islandSelection" in matchmaking:
            selection = matchmaking["islandSelection"]
            if not isinstance(selection, dict):
                raise LeaderError("member islandSelection is not an object.")
        else:
            selection = {
                "island": json.dumps(default_island()),
                "timestamp": 0,
                "bUsingGracefulUpgrade": True,
                "matchmakingId": "",
            }
        if "island" in selection:
            island = parse_json(selection.get("island"))
            if not isinstance(island, dict):
                raise LeaderError("member islandSelection.island is not an object.")
        else:
            island = default_island()
        island["LinkId"] = mnemonic
        if "Session" not in island:
            island.update(
                {
                    "Session": {
                        "iD": "",
                        "joinInfo": {
                            "joinability": "CanNotBeJoinedOrWatched",
                            "sessionKey": "",
                        },
                    }
                }
            )
        selection["island"] = json.dumps(island)
        selection["timestamp"] = int(time.time())
        selection["bUsingGracefulUpgrade"] = True
        # Every write is a new selection. The client tells selections apart by
        # matchmakingId, so an old or blank id makes it ignore the new island.
        selection["matchmakingId"] = uuid.uuid4().hex.upper()
        matchmaking["islandSelection"] = selection
        matchmaking["playlistVersion"] = -1
        matchmaking.setdefault("bIsEligible", True)
        matchmaking.setdefault("maxMatchmakingDelay", 0)
        matchmaking.setdefault("readyStatus", "NotReady")
        matchmaking.setdefault("travelId", "")
        matchmaking.setdefault("worldSessionId", "")
        if "currentIsland" in matchmaking and not isinstance(matchmaking["currentIsland"], dict):
            raise LeaderError("member currentIsland is not an object.")
        if "currentIsland" not in matchmaking:
            matchmaking["currentIsland"] = {
                "island": json.dumps(default_island()),
                "timestamp": 0,
                "bUsingGracefulUpgrade": True,
                "matchmakingId": "",
            }

        if "meta" not in party:
            party_meta = {}
        else:
            party_meta = _request_dict(party["meta"], "party meta")
        if "Default:PartyMatchmakingInfo_j" not in party_meta:
            info2 = {}
        else:
            info2 = parse_json(party_meta["Default:PartyMatchmakingInfo_j"])
            if not isinstance(info2, dict):
                raise LeaderError("party Default:PartyMatchmakingInfo_j is not an object.")
        if "PartyMatchmakingInfo" in info2:
            party_info = info2["PartyMatchmakingInfo"]
            if not isinstance(party_info, dict):
                raise LeaderError("party PartyMatchmakingInfo is not an object.")
        else:
            party_info = {}
            info2["PartyMatchmakingInfo"] = party_info

        self.patch_member_meta(
            {"Default:MatchmakingInfo_j": json.dumps(info, separators=(",", ":"))}
        )
        print("wrote islandSelection LinkId=%s to member meta" % mnemonic)

        party_info.update(
            {
                "buildId": -1,
                "hotfixVersion": -1,
                "playlistName": mnemonic,
                "playlistRevision": 0,
                "tournamentId": "",
                "eventWindowId": "",
                "linkCode": "",
            }
        )
        party_info.setdefault("regionId", "")
        self.patch_party_meta(
            {"Default:PartyMatchmakingInfo_j": json.dumps(info2, separators=(",", ":"))}
        )
        print("wrote party meta playlistName=%s" % mnemonic)

        self.print_party(self.get_party(party["id"]), title="party after set-playlist")

    # -- output -----------------------------------------------------------

    def print_party(self, party: dict, title: str = "party") -> None:
        print("%s id=%s revision=%s" % (title, party.get("id"), party.get("revision")))
        print(
            "  leader: %s (%s)"
            % (self.session.display_name, "this account" if self.am_leader(party) else "NOT this account")
        )
        party_meta = party.get("meta")
        if not isinstance(party_meta, dict):
            party_meta = {}
        pmi = parse_json(party_meta.get("Default:PartyMatchmakingInfo_j")) or {}
        party_info = pmi.get("PartyMatchmakingInfo") if isinstance(pmi, dict) else None
        playlist = party_info.get("playlistName", "") if isinstance(party_info, dict) else ""
        print("  party playlistName: %s" % (playlist or "(empty)"))
        members = party.get("members")
        if not isinstance(members, list):
            members = []
        for member in members:
            if not isinstance(member, dict):
                continue
            meta = member.get("meta")
            if not isinstance(meta, dict):
                meta = {}
            selection = parse_json(meta.get("Default:MatchmakingInfo_j")) or {}
            inner = selection.get("MatchmakingInfo") if isinstance(selection, dict) else None
            if not isinstance(inner, dict):
                inner = {}
            sel = inner.get("islandSelection")
            if not isinstance(sel, dict):
                sel = {}
            island = parse_json(sel.get("island"))
            if not isinstance(island, dict):
                island = {}
            print(
                "  member %s name=%s role=%s ready=%s link=%s ts=%s playlistVersion=%s"
                % (
                    member.get("account_id"),
                    meta.get("urn:epic:member:dn_s", "?"),
                    member.get("role", "?"),
                    member_ready(meta),
                    island.get("LinkId", ""),
                    sel.get("timestamp", ""),
                    inner.get("playlistVersion", ""),
                )
            )

    # -- watch ------------------------------------------------------------

    def watch(self, seconds: int, interval: float) -> None:
        """Poll the party read every few seconds and print every change."""
        deadline = time.monotonic() + max(1, seconds)
        previous: Optional[dict] = None
        polls = 0
        while True:
            polls += 1
            party = self.get_my_party()
            if not party:
                print("%s no current party for this account" % clock())
                previous = None
            else:
                current = self.snapshot(party)
                if previous is None:
                    print(
                        "%s snapshot: party %s revision %s, %d member(s)"
                        % (clock(), party.get("id"), party.get("revision"), len(current["members"]))
                    )
                    self.print_party(party, title="watch")
                else:
                    self.report_changes(previous, current)
                previous = current
            remaining = deadline - time.monotonic()
            if remaining <= 0:
                break
            time.sleep(min(interval, remaining) if remaining < interval else interval)
        print("watch finished after %d poll(s), %ds window" % (polls, seconds))

    def snapshot(self, party: dict) -> dict:
        members = {}
        party_members = party.get("members")
        if not isinstance(party_members, list):
            party_members = []
        for member in party_members:
            if not isinstance(member, dict):
                continue
            meta = member.get("meta")
            if not isinstance(meta, dict):
                meta = {}
            members[member.get("account_id", "?")] = {
                "revision": member.get("revision"),
                "role": member.get("role"),
                "name": meta.get("urn:epic:member:dn_s", "?"),
                "ready": member_ready(meta),
                "link": member_link(meta),
                "meta": meta,
            }
        party_meta = party.get("meta")
        if not isinstance(party_meta, dict):
            party_meta = {}
        pmi = parse_json(party_meta.get("Default:PartyMatchmakingInfo_j")) or {}
        party_info = pmi.get("PartyMatchmakingInfo") if isinstance(pmi, dict) else None
        return {
            "revision": party.get("revision"),
            "members": members,
            "meta": party_meta,
            "playlist": party_info.get("playlistName", "") if isinstance(party_info, dict) else "",
        }

    def report_changes(self, before: dict, after: dict) -> None:
        if after["revision"] != before["revision"]:
            print("%s party revision %s -> %s" % (clock(), before["revision"], after["revision"]))
        for account_id in after["members"]:
            if account_id not in before["members"]:
                new = after["members"][account_id]
                print(
                    "%s member joined: %s (%s) role=%s ready=%s link=%s"
                    % (clock(), new["name"], account_id, new["role"], new["ready"], new["link"] or "-")
                )
        for account_id in before["members"]:
            if account_id not in after["members"]:
                old = before["members"][account_id]
                print("%s member left: %s (%s)" % (clock(), old["name"], account_id))
        for account_id, new in after["members"].items():
            old = before["members"].get(account_id)
            if not old:
                continue
            if new["ready"] != old["ready"]:
                print(
                    "%s %s ready %s -> %s"
                    % (clock(), new["name"], old["ready"], new["ready"])
                )
            if new["link"] != old["link"]:
                print(
                    "%s %s islandSelection %s -> %s"
                    % (clock(), new["name"], old["link"] or "-", new["link"] or "-")
                )
            if new["revision"] != old["revision"]:
                print(
                    "%s %s member revision %s -> %s"
                    % (clock(), new["name"], old["revision"], new["revision"])
                )
            self.report_meta_changes(
                "member %s" % new["name"], old["meta"], new["meta"]
            )
        self.report_meta_changes("party", before["meta"], after["meta"])

    def report_meta_changes(self, label: str, before: dict, after: dict) -> None:
        for key in sorted(after):
            if key not in before:
                print("%s %s meta added %s = %s" % (clock(), label, key, short(after[key])))
            elif before[key] != after[key]:
                print(
                    "%s %s meta %s: %s -> %s"
                    % (clock(), label, key, short(before[key]), short(after[key]))
                )
        for key in sorted(before):
            if key not in after:
                print("%s %s meta removed %s" % (clock(), label, key))

    # -- leave / revoke ---------------------------------------------------

    def leave(self) -> None:
        """DELETE /party/api/v1/Fortnite/parties/{partyId}/members/{accountId}

        Source: EpicGames/PartyService/Party/Leave.md (route, 204 answer) and
        fortnitepy `party_kick_member` / `party_leave`.
        """
        party_id = self.session.data.get("party_id")
        if not party_id:
            raise LeaderError("no party id in this session. Nothing to leave.")
        status, payload = _request(
            "DELETE",
            "%s/party/api/v1/Fortnite/parties/%s/members/%s"
            % (
                PARTY_BASE,
                _quote_path(party_id, "party id"),
                _quote_path(self.session.account_id, "account id"),
            ),
            bearer=self.token(),
        )
        if status not in (200, 204):
            raise LeaderError("leave failed: " + epic_error(status, payload))
        self.session.data.pop("party_id", None)
        self.session.save()
        print("left party %s" % party_id)

    def revoke(self) -> None:
        """DELETE /account/api/oauth/sessions/kill/{accessToken}

        Source: EpicGames/AccountService/Authentication/Kill/Session.md and
        fortnitepy `account_sessions_kill_token`. The token is part of the path,
        so error messages hide the URL.
        """
        token = self.token()
        status, payload = _request(
            "DELETE",
            "%s/account/api/oauth/sessions/kill/%s"
            % (ACCOUNT_BASE, urllib.parse.quote(token, safe="")),
            bearer=token,
            hide_url=True,
        )
        if status not in (200, 204):
            raise LeaderError("revoke failed: " + epic_error(status, payload))
        name = self.session.display_name
        self.session.forget()
        print("revoked session for %s and deleted its local session file" % name)


# --------------------------------------------------------------------------
# Commands
# --------------------------------------------------------------------------


def run(args: argparse.Namespace) -> None:
    if args.command == "login":
        payload = _token_request(
            {
                "grant_type": "authorization_code",
                "code": args.code.strip(),
                "token_type": "eg1",
            }
        )
        data = _session_from_token(payload)
        session = Session(data, SESSION_DIR / ("%s.json" % data["account_id"]))
        session.save()
        print(
            "logged in as %s (%s), valid until %s (token not shown)"
            % (
                session.display_name,
                session.account_id,
                datetime.fromtimestamp(
                    session.data["expires_at"], timezone.utc
                ).strftime("%Y-%m-%d %H:%M UTC"),
            )
        )
        print("session file: %s" % session.path)
        return

    if args.command == "refresh":
        sessions = (
            [pick_session(args.account)] if args.account else load_sessions()
        )
        if not sessions:
            raise LeaderError("no saved session. Run: login <code>")
        for session in sessions:
            Leader(session).refresh()
        return

    leader = Leader(pick_session(args.account))

    if args.command == "create":
        party = leader.create_party()
        print("created party %s" % party["id"])
        mine = leader.my_member(party) or {}
        print(
            "leader status: %s (role %s)"
            % ("you are the leader" if leader.am_leader(party) else "you are NOT the leader", mine.get("role", "?"))
        )
        print("party revision: %s" % party.get("revision"))
        return

    if args.command == "invite":
        leader.invite(args.account_id.strip())
        return

    if args.command == "invite-name":
        account = leader.lookup_account(args.display_name.strip())
        print(
            "resolved %s to %s" % (account.get("displayName"), account.get("id"))
        )
        leader.invite(account["id"])
        return

    if args.command == "set-playlist":
        leader.set_playlist(args.mnemonic.strip())
        return

    if args.command == "watch":
        leader.watch(args.seconds, args.interval)
        return

    if args.command == "leave":
        leader.leave()
        return

    if args.command == "revoke":
        leader.revoke()
        return

    raise LeaderError("unknown command %r" % args.command)


def build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(
        prog="leader.py",
        description="Leader side of a two-account Fortnite mode setter.",
    )
    sub = parser.add_subparsers(dest="command", required=True)

    common = argparse.ArgumentParser(add_help=False)
    common.add_argument(
        "--account",
        help="stored account id or display name to use (default: most recent login)",
    )

    sub.add_parser("login", parents=[common], help="log in with a one-time code").add_argument(
        "code", help="Epic authorization code"
    )
    sub.add_parser("refresh", parents=[common], help="refresh stored token(s)")
    sub.add_parser("create", parents=[common], help="create a party as this account")
    invite = sub.add_parser("invite", parents=[common], help="invite by account id")
    invite.add_argument("account_id")
    invite_name = sub.add_parser(
        "invite-name", parents=[common], help="invite by display name"
    )
    invite_name.add_argument("display_name")
    playlist = sub.add_parser(
        "set-playlist", parents=[common], help="write islandSelection for a mnemonic"
    )
    playlist.add_argument("mnemonic")
    watch = sub.add_parser("watch", parents=[common], help="poll the party read")
    watch.add_argument("--seconds", type=int, default=120, help="window, default 120")
    watch.add_argument("--interval", type=float, default=5.0, help="seconds between polls, default 5")
    sub.add_parser("leave", parents=[common], help="leave the party")
    sub.add_parser("revoke", parents=[common], help="kill the Epic session and delete it locally")
    return parser


def main(argv: Optional[List[str]] = None) -> int:
    parser = build_parser()
    args = parser.parse_args(argv)
    try:
        run(args)
    except LeaderError as err:
        print("error: %s" % err, file=sys.stderr)
        return 1
    except (ValueError, TypeError, KeyError, AttributeError):
        print("error: Epic sent a reply in an unexpected shape.", file=sys.stderr)
        return 1
    except OSError as err:
        reason = " ".join(str(err.strerror or err).splitlines())
        print("error: %s" % reason, file=sys.stderr)
        return 1
    except KeyboardInterrupt:
        print("stopped", file=sys.stderr)
        return 130
    return 0


if __name__ == "__main__":
    sys.exit(main())
