"""Turn Epic's answers into plain data. No network calls here.

The shapes follow the endpoint catalog's example responses: friends list,
presence with ``perNs`` props, party info with member meta, storefront
``catalogEntries`` and calendar ``activeEvents``.
"""

from __future__ import annotations

import json
from datetime import datetime, timezone

from .errors import VoiceReadError

# Fortnite's deployment namespace in a presence perNs list.
FORTNITE_NAMESPACE = "62a9473a2dca46b29ccf17577fcf42d7"

_STATE_ORDER = {"in a lobby": 0, "in the menu": 1, "in a match": 2, "away": 3}
_PRIVACY = {
    "OPEN": "open to everyone",
    "FRIENDS": "open to friends",
    "INVITE_AND_FORMER": "invite only",
    "CLOSED": "closed",
}


# -- friends --------------------------------------------------------------

def friends(payload) -> dict:
    """The friends list: who is on it, and who is a favourite."""
    if not isinstance(payload, list):
        raise VoiceReadError("Epic's friend list answer is not in the expected format.")
    people = []
    for row in payload:
        if not isinstance(row, dict) or not isinstance(row.get("accountId"), str) \
                or not row["accountId"]:
            raise VoiceReadError("Epic's friend list answer is not in the expected format.")
        if "favorite" in row:
            favourite = _favourite(row["favorite"])
        else:
            favourite = False
        people.append({
            "account_id": row["accountId"],
            "favourite": favourite,
            "alias": str(row.get("alias") or ""),
        })
    return {
        "count": len(people),
        "favourite_count": sum(1 for person in people if person["favourite"]),
        "friends": people,
    }


def _favourite(value) -> bool:
    if isinstance(value, bool):
        return value
    if isinstance(value, int) and value in (0, 1):
        return bool(value)
    if isinstance(value, str):
        text = value.strip().lower()
        if text in ("true", "1"):
            return True
        if text in ("false", "0"):
            return False
    raise VoiceReadError("Epic's friend list answer is not in the expected format.")


# -- presence -------------------------------------------------------------

def presence(payload) -> dict:
    """Who is online now and what each friend is doing."""
    found: dict[str, dict] = {}
    for entry in _presence_entries(payload):
        account_id = entry.get("accountId")
        if not isinstance(account_id, str) or not account_id:
            raise VoiceReadError("Epic's presence answer is not in the expected format.")
        status = str(entry.get("status") or "online").lower()
        if status in ("offline", ""):
            continue
        props = _props(entry)
        island = str(props.get("IslandCode") or "").strip()
        found[str(account_id)] = {
            "account_id": str(account_id),
            "status": status,
            "state": _state(status, props),
            "island": island,
        }
    online = sorted(found.values(), key=lambda row: (_STATE_ORDER.get(row["state"], 9),
                                                    row["account_id"]))
    return {"count": len(online), "online": online}


def _presence_entries(payload):
    if isinstance(payload, list):
        items = payload
    elif isinstance(payload, dict):
        items = [payload]
    else:
        raise VoiceReadError("Epic's presence answer is not in the expected format.")
    for item in items:
        if not isinstance(item, dict):
            raise VoiceReadError("Epic's presence answer is not in the expected format.")
        if "presences" in item:
            entries = item.get("presences")
            if not isinstance(entries, list):
                raise VoiceReadError("Epic's presence answer is not in the expected format.")
            for entry in entries:
                if not isinstance(entry, dict):
                    raise VoiceReadError("Epic's presence answer is not in the expected format.")
                yield entry
        elif item.get("accountId"):
            yield item
        else:
            raise VoiceReadError("Epic's presence answer is not in the expected format.")


def _props(entry: dict) -> dict:
    props = {}
    if "perNs" not in entry:
        return props
    per_ns = entry["perNs"]
    if not isinstance(per_ns, list):
        raise VoiceReadError("Epic's presence answer is not in the expected format.")
    for namespace in per_ns:
        if not isinstance(namespace, dict):
            raise VoiceReadError("Epic's presence answer is not in the expected format.")
        if namespace.get("ns") != FORTNITE_NAMESPACE:
            continue
        if "props" not in namespace:
            continue
        values = namespace["props"]
        if not isinstance(values, dict):
            raise VoiceReadError("Epic's presence answer is not in the expected format.")
        props.update(values)
    return props


def _state(status: str, props: dict) -> str:
    if status in ("away", "dnd"):
        return "away"
    island = str(props.get("IslandCode") or "").strip()
    if _flag(props.get("InUnjoinableMatch")):
        return "in a match"
    if island and not _is_playlist(island) and island.lower() not in ("none", "empty"):
        return "in a match"
    if _is_playlist(island):
        return "in a lobby"
    return "in the menu"


def _flag(value) -> bool:
    if isinstance(value, bool):
        return value
    text = str(value or "").strip().lower()
    if text[:1] in ("b", "i"):
        text = text[1:]
    return text in ("true", "1")


def _is_playlist(island: str) -> bool:
    text = (island or "").strip().lower()
    return text.startswith(("playlist_", "ltm_", "default", "creative_"))


# -- party ----------------------------------------------------------------

def party(payload, me: str = "") -> dict:
    """His party: size, privacy and who is ready."""
    if not isinstance(payload, dict):
        raise VoiceReadError("Epic's party answer is not in the expected format.")
    current = payload.get("current")
    if not isinstance(current, list):
        raise VoiceReadError("Epic's party answer is not in the expected format.")
    if not current:
        return {"in_party": False, "size": 0, "max_size": 0, "privacy": "private",
                "joinability": "", "members": [], "ready_count": 0, "leader": "",
                "me": me}
    if not isinstance(current[0], dict):
        raise VoiceReadError("Epic's party answer is not in the expected format.")
    current_party = current[0]
    party_id = current_party.get("id")
    if not isinstance(party_id, str) or not party_id:
        raise VoiceReadError("Epic's party answer is not in the expected format.")
    if "config" in current_party:
        config = current_party["config"]
    else:
        config = {}
    if not isinstance(config, dict):
        raise VoiceReadError("Epic's party answer is not in the expected format.")
    if "members" in current_party:
        raw_members = current_party["members"]
    else:
        raw_members = []
    if not isinstance(raw_members, list):
        raise VoiceReadError("Epic's party answer is not in the expected format.")
    members = []
    for member in raw_members:
        if not isinstance(member, dict) or not isinstance(member.get("account_id"), str) \
                or not member["account_id"]:
            raise VoiceReadError("Epic's party answer is not in the expected format.")
        if "meta" in member:
            raw_meta = member["meta"]
            if not isinstance(raw_meta, dict):
                raise VoiceReadError("Epic's party answer is not in the expected format.")
            meta = raw_meta
        else:
            meta = {}
        members.append({
            "account_id": str(member["account_id"]),
            "ready": _ready(meta),
            "leader": _leader(member),
        })
    joinability = str(config.get("joinability") or "")
    return {
        "in_party": True,
        "party_id": party_id,
        "size": len(members),
        "max_size": _count(config.get("max_size")),
        "joinability": joinability,
        "privacy": _PRIVACY.get(joinability.upper(), "private"),
        "members": members,
        "ready_count": sum(1 for member in members if member["ready"] is True),
        "leader": next((member["account_id"] for member in members if member["leader"]), ""),
        "me": me,
    }


def _ready(meta: dict):
    """True, False, or None when the party does not say."""
    for value in meta.values():
        data = _json_value(value)
        if not isinstance(data, dict):
            continue
        for key in ("gameReadiness", "readyStatus"):
            found = _dig(data, key)
            if isinstance(found, str):
                lowered = found.strip().lower()
                if lowered in ("ready", "notready", "not ready"):
                    return lowered == "ready"
    return None


def _json_value(value):
    if isinstance(value, dict):
        return value
    if isinstance(value, str) and value.strip().startswith("{"):
        try:
            return json.loads(value)
        except ValueError:
            return None
    return None


def _dig(data: dict, key: str):
    if key in data:
        return data[key]
    for value in data.values():
        if isinstance(value, dict):
            found = _dig(value, key)
            if found is not None:
                return found
    return None


def _leader(member: dict) -> bool:
    if str(member.get("role") or "").upper() == "CAPTAIN":
        return True
    meta = member.get("meta") if isinstance(member.get("meta"), dict) else {}
    return _flag(meta.get("Default:PartyLeader_b"))


def _count(value) -> int:
    text = str(value or "").strip()
    if text[:1].lower() in ("i", "b"):
        text = text[1:]
    try:
        return int(text)
    except ValueError:
        return 0


# -- item shop ------------------------------------------------------------

def shop(payload, now: datetime | None = None) -> dict:
    """How many offers the shop holds and when it refreshes."""
    now = now or datetime.now(timezone.utc)
    if not isinstance(payload, dict):
        raise VoiceReadError("Epic's shop answer is not in the expected format.")
    sections = payload.get("storefronts")
    if not isinstance(sections, list):
        raise VoiceReadError("Epic's shop answer is not in the expected format.")
    offers = {}
    filled_sections = 0
    for section in sections:
        if not isinstance(section, dict):
            raise VoiceReadError("Epic's shop answer is not in the expected format.")
        if "catalogEntries" in section:
            entries = section["catalogEntries"]
        else:
            entries = []
        if not isinstance(entries, list):
            raise VoiceReadError("Epic's shop answer is not in the expected format.")
        if entries:
            filled_sections += 1
        for entry in entries:
            if not isinstance(entry, dict) or not isinstance(entry.get("offerId"), str) \
                    or not entry["offerId"]:
                raise VoiceReadError("Epic's shop answer is not in the expected format.")
            offers[entry["offerId"]] = entry
    return {
        "items": len(offers),
        "sections": filled_sections,
        "expiration": str(payload.get("expiration") or ""),
        "refresh_hours": _count(payload.get("refreshIntervalHrs")),
        "expires_in_minutes": _minutes_left(str(payload.get("expiration") or ""), now),
    }


def _minutes_left(text: str, now: datetime):
    if not text:
        return None
    try:
        when = datetime.fromisoformat(text.replace("Z", "+00:00"))
    except ValueError:
        return None
    if when.tzinfo is None:
        when = when.replace(tzinfo=timezone.utc)
    return int((when - now).total_seconds() // 60)


# -- live calendar --------------------------------------------------------

def live(payload) -> dict:
    """The events that are running now."""
    if not isinstance(payload, dict):
        raise VoiceReadError("Epic's live events answer is not in the expected format.")
    channels = payload.get("channels")
    if not isinstance(channels, dict):
        raise VoiceReadError("Epic's live events answer is not in the expected format.")
    channel = channels.get("client-events")
    if not isinstance(channel, dict):
        raise VoiceReadError("Epic's live events answer is not in the expected format.")
    states = channel.get("states")
    if not isinstance(states, list):
        raise VoiceReadError("Epic's live events answer is not in the expected format.")
    events = []
    seen = set()
    for state in states:
        if not isinstance(state, dict):
            raise VoiceReadError("Epic's live events answer is not in the expected format.")
        active = state.get("activeEvents")
        if not isinstance(active, list):
            raise VoiceReadError("Epic's live events answer is not in the expected format.")
        for event in active:
            if not isinstance(event, dict):
                raise VoiceReadError("Epic's live events answer is not in the expected format.")
            event_id = event.get("eventId")
            if not isinstance(event_id, str) or not event_id:
                raise VoiceReadError("Epic's live events answer is not in the expected format.")
            if event_id in seen:
                continue
            seen.add(event_id)
            events.append({"event_id": event_id, "name": event_name(event_id),
                           "begin": str(event.get("beginTime") or ""),
                           "end": str(event.get("endTime") or "")})
    return {"count": len(events), "events": events,
            "current_time": str(payload.get("currentTime") or "")}


def event_name(event_id: str) -> str:
    """``EventFlag.Winterfest_Challenges`` becomes ``Winterfest Challenges``."""
    name = event_id.split(".")[-1]
    name = name.replace("_", " ").replace("-", " ").strip()
    return " ".join(part for part in name.split() if part) or event_id
