"""Read the party, apply the safety rules, and build the member mode info.

The party service holds one record per party, and one record per member. The
member record carries ``Default:MatchmakingInfo_j``, which holds the link
Fortnite opens from and the timestamp of the write.

Nothing here writes. ``mode live`` writes only after every rule below passes.
"""

from __future__ import annotations

import copy
import json
import secrets
from datetime import datetime, timedelta, timezone

from . import routes
from .errors import ModeLaunchError

MEMBER_META_KEY = "Default:MatchmakingInfo_j"
PARTY_META_KEY = "Default:PartyMatchmakingInfo_j"

# A party in one of these states is busy. The tool never touches it.
BUSY_TYPES = {
    "MATCHMAKING",
    "IN_MATCH",
    "MATCH",
    "GAME",
    "PLAYING",
    "STARTING",
}

NOT_ALONE = "You are not alone in your party, so I will not do this."

ISO_MILLISECONDS = "%Y-%m-%dT%H:%M:%S.%fZ"


class Refused(Exception):
    """The command must stop before it writes anything."""

    def __init__(self, message: str, exit_code: int = 2) -> None:
        super().__init__(message)
        self.message = message
        self.exit_code = exit_code


# -- the party object ------------------------------------------------------

def _dict(value) -> dict:
    return value if isinstance(value, dict) else {}


def current_party(user):
    """The first party in a user object, or ``None``."""
    if not isinstance(user, dict):
        raise ModeLaunchError("Epic sent a party reply that is not an object.")
    if "current" not in user:
        return None
    current = user["current"]
    if not isinstance(current, list):
        raise ModeLaunchError("Epic sent a party list that is not a list.")
    for party in current:
        if not isinstance(party, dict):
            raise ModeLaunchError("Epic sent a party entry that is not an object.")
        if not party.get("id"):
            raise ModeLaunchError("Epic sent a party entry with no id.")
        return party
    return None


def members(party) -> list:
    if not isinstance(party, dict):
        return []
    if "members" not in party:
        return []
    raw = party["members"]
    if not isinstance(raw, list):
        raise ModeLaunchError("Epic sent a party member list that is not a list.")
    for member in raw:
        if not isinstance(member, dict):
            raise ModeLaunchError("Epic sent a party member that is not an object.")
    return list(raw)


def find_member(party, account_id: str):
    """The member record for one account, or ``None``."""
    wanted = str(account_id or "").lower()
    for member in members(party):
        if str(member.get("account_id") or "").lower() == wanted:
            return member
    return None


# -- the member mode info --------------------------------------------------

def _parse_json(value):
    if isinstance(value, dict):
        return copy.deepcopy(value)
    if isinstance(value, str):
        try:
            parsed = json.loads(value)
        except ValueError:
            return {}
        return copy.deepcopy(parsed) if isinstance(parsed, dict) else {}
    return {}


def _parse_member_info(value):
    """Parse a present member mode-info value, refusing malformed text."""
    if isinstance(value, dict):
        return copy.deepcopy(value)
    if isinstance(value, str):
        try:
            parsed = json.loads(value)
        except ValueError:
            parsed = None
        if isinstance(parsed, dict):
            return copy.deepcopy(parsed)
    raise ModeLaunchError(
        "Epic sent member mode info this app cannot read, so nothing was changed.")


def decode_matchmaking_info(member) -> dict:
    """The member's MatchmakingInfo record, as a fresh dict.

    Epic stores the value as JSON text with a ``MatchmakingInfo`` wrapper.
    The old simplified shape without the wrapper is still read for safety.
    A missing value is empty; a present value that is not valid mode info is
    refused, so a write never replaces the member's real settings.
    """
    member_dict = _dict(member)
    if "meta" in member_dict and not isinstance(member_dict.get("meta"), dict):
        raise ModeLaunchError(
            "Epic sent member meta that is not an object, so nothing was changed.")
    meta = _dict(member_dict.get("meta"))
    if MEMBER_META_KEY not in meta:
        return {}
    value = _parse_member_info(meta.get(MEMBER_META_KEY))
    inner = value.get("MatchmakingInfo")
    if isinstance(inner, dict):
        return copy.deepcopy(inner)
    if "islandSelection" in value:
        return value
    raise ModeLaunchError(
        "Epic sent member mode info this app cannot read, so nothing was changed.")


def _island_of(info: dict) -> dict:
    selection = _dict(_dict(info).get("islandSelection"))
    raw = selection.get("island")
    if isinstance(raw, dict):
        return copy.deepcopy(raw)
    return _parse_json(raw)


def link_id(member):
    """The link the member record holds, or ``None``."""
    island = _island_of(decode_matchmaking_info(member))
    value = island.get("LinkId")
    return value if isinstance(value, str) and value else None


def member_timestamp(member):
    """The timestamp inside islandSelection, exactly as it was written."""
    info = decode_matchmaking_info(member)
    return _dict(info.get("islandSelection")).get("timestamp")


def busy_reason(party):
    """A short reason when the party looks busy, else ``None``."""
    config = _dict(_dict(party).get("config"))
    connection = _dict(_dict(config.get("join_info")).get("connection"))
    kind = str(connection.get("type") or "").upper()
    if kind in BUSY_TYPES:
        return f"connection type {kind}"
    if connection.get("match_id"):
        return "a match id on the party"
    for key in ("matchmaking_info", "matchmaking"):
        value = _dict(_dict(party).get(key))
        state = str(value.get("state") or value.get("status") or "").upper()
        if state in BUSY_TYPES or value.get("match_id"):
            return f"{key} {state}".strip()
    return None


def read_own_party(launcher, account_id: str):
    """Read the party and apply every rule. Raise ``Refused`` to stop.

    Returns ``(party, own_member)``.
    """
    user = launcher.call(routes.party_user(launcher.hosts, account_id))
    party = current_party(user)
    if party is None:
        raise Refused("You are not in a party.", 2)
    if len(members(party)) > 1:
        raise Refused(NOT_ALONE, 2)
    member = find_member(party, account_id)
    if member is None:
        raise Refused("You are not a member of this party.", 2)
    reason = busy_reason(party)
    if reason:
        raise Refused(
            f"You are in a match or matchmaking ({reason}), so I will not do this.", 2)
    return party, member


def refresh_party(launcher, account_id: str, party_id: str):
    """Read the party again and return the same party, or ``None``."""
    party = current_party(
        launcher.call(routes.party_user(launcher.hosts, account_id)))
    if party is None or party.get("id") != party_id:
        return None
    return party


# -- timestamps ------------------------------------------------------------

def parse_timestamp(value):
    """Turn a member timestamp into a UTC ``datetime``, or ``None``.

    The client writes ISO text with milliseconds. A plain number is read as a
    Unix time in seconds, or in milliseconds when it is large.
    """
    if isinstance(value, bool) or value is None:
        return None
    if isinstance(value, (int, float)):
        return _from_epoch(float(value))
    text = str(value).strip()
    if not text:
        return None
    if text.replace(".", "", 1).isdigit():
        try:
            return _from_epoch(float(text))
        except (ValueError, OverflowError):
            return None
    try:
        return datetime.strptime(text, ISO_MILLISECONDS).replace(tzinfo=timezone.utc)
    except ValueError:
        pass
    try:
        moment = datetime.fromisoformat(text.replace("Z", "+00:00"))
    except ValueError:
        return None
    if moment.tzinfo is None:
        moment = moment.replace(tzinfo=timezone.utc)
    return moment.astimezone(timezone.utc)


def _from_epoch(number: float):
    try:
        seconds = number / 1000.0 if number > 1e11 else number
        return datetime.fromtimestamp(seconds, tz=timezone.utc)
    except (OverflowError, OSError, ValueError):
        return None


def format_timestamp(moment: datetime) -> str:
    moment = moment.astimezone(timezone.utc)
    return moment.strftime("%Y-%m-%dT%H:%M:%S.") + f"{moment.microsecond // 1000:03d}Z"


def to_milliseconds(moment: datetime) -> int:
    moment = moment.astimezone(timezone.utc)
    return int(moment.timestamp() * 1000)


def one_second_later(value):
    """The timestamp one second after ``value``, or ``None``."""
    try:
        moment = parse_timestamp(value)
        if moment is None:
            return None
        return moment + timedelta(seconds=1)
    except (OverflowError, OSError, ValueError):
        return None


# -- the write body --------------------------------------------------------

def new_matchmaking_id() -> str:
    return secrets.token_hex(16).upper()


def build_matchmaking_info(member, code: str, *, when: datetime | None = None) -> dict:
    """Copy his own info and change only the link, the id and the timestamp.

    The real ``MatchmakingInfo`` wrapper, the island JSON text, every setting
    (``MatchmakingSettingsV2`` / ``V1``, ``Session``) and every other field are
    kept as they are. The timestamp is Unix seconds and the matchmaking id sits
    inside ``islandSelection``, where the client reads them.
    """
    info = decode_matchmaking_info(member)
    raw_selection = info.get("islandSelection")
    if raw_selection is not None and not isinstance(raw_selection, dict):
        raise ModeLaunchError(
            "Epic sent member mode info this app cannot read, so nothing was changed.")
    island_selection = copy.deepcopy(_dict(raw_selection))
    if "island" in island_selection:
        raw_island = island_selection.get("island")
        try:
            island = _parse_member_info(raw_island) if not isinstance(raw_island, dict) else copy.deepcopy(raw_island)
        except ModeLaunchError:
            raise ModeLaunchError(
                "Epic sent member mode info this app cannot read, so nothing was changed.") from None
    else:
        island = {}
    island["LinkId"] = code
    island_selection["island"] = json.dumps(island, separators=(",", ":"))
    moment = when or datetime.now(timezone.utc)
    if moment.tzinfo is None:
        moment = moment.replace(tzinfo=timezone.utc)
    island_selection["timestamp"] = int(moment.timestamp())
    island_selection["matchmakingId"] = new_matchmaking_id()
    island_selection.setdefault("bUsingGracefulUpgrade", True)
    info["islandSelection"] = island_selection
    # The old simplified shape put these at the top level.
    info.pop("matchmakingId", None)
    info.pop("timestamp", None)
    return {"MatchmakingInfo": info}


def decode_party_matchmaking_info(party) -> dict | None:
    """The party's existing PartyMatchmakingInfo, or None when absent.

    A present meta or PartyMatchmakingInfo value that is malformed is refused,
    so a write never replaces the party's real settings with defaults.
    """
    party_dict = _dict(party)
    if "meta" in party_dict and not isinstance(party_dict.get("meta"), dict):
        raise ModeLaunchError(
            "Epic sent party meta that is not an object, so nothing was changed.")
    meta = _dict(party_dict.get("meta"))
    if PARTY_META_KEY not in meta:
        return None
    value = _parse_member_info(meta.get(PARTY_META_KEY))
    inner = value.get("PartyMatchmakingInfo")
    if not isinstance(inner, dict):
        raise ModeLaunchError(
            "Epic sent party mode info this app cannot read, so nothing was changed.")
    return copy.deepcopy(inner)


def build_party_matchmaking_info(code: str, existing: dict | None = None) -> dict:
    """The party matchmaking record, with the link code filled in.

    When an existing PartyMatchmakingInfo is given, every other field is kept
    and only the owned link code is changed.
    """
    if existing is None:
        info = {
            "buildId": -1,
            "hotfixVersion": -1,
            "regionId": "",
            "playlistName": "None",
            "playlistRevision": 0,
            "tournamentId": "",
            "eventWindowId": "",
            "linkCode": code,
        }
    else:
        info = copy.deepcopy(existing)
    info["linkCode"] = code
    return {"PartyMatchmakingInfo": info}
