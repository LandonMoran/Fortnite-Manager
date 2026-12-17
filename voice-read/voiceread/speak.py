"""Short spoken sentences. Every sentence stays under 25 words.

Each sentence starts with the fact that helps most, and friends who can join
his game are spoken first.
"""

from __future__ import annotations

MAX_WORDS = 25

_WORDS = "zero one two three four five six seven eight nine ten".split()


def number(value) -> str:
    """``3`` becomes ``three``; longer numbers stay digits."""
    try:
        value = int(value)
    except (TypeError, ValueError):
        return str(value)
    return _WORDS[value] if 0 <= value < len(_WORDS) else str(value)


def join_names(names) -> str:
    names = [str(name) for name in names if str(name).strip()]
    if not names:
        return ""
    if len(names) == 1:
        return names[0]
    return "%s and %s" % (", ".join(names[:-1]), names[-1])


def sentence(text: str) -> str:
    """One tidy sentence: no extra spaces, capital first letter, full stop."""
    clean = " ".join(str(text).split()).strip()
    if not clean:
        return ""
    clean = clean[0].upper() + clean[1:]
    if clean[-1] not in ".!?":
        clean += "."
    return clean


def words(text: str) -> int:
    return len([part for part in str(text).split() if part])


def assert_short(text: str) -> str:
    """Raise if a sentence is 25 words or more. Used by the tests."""
    count = words(text)
    if count >= MAX_WORDS:
        raise ValueError(f"{count} words is too long: {text}")
    return text


def friends(data: dict) -> str:
    count = int(data.get("count") or 0)
    if count == 0:
        return sentence("Your friend list is empty")
    rows = data.get("friends") or []
    favourites = [row["name"] for row in rows if row.get("favourite")]
    if favourites:
        return sentence(f"You have {number(count)} friends and {number(len(favourites))} "
                        f"favourites: {join_names(favourites[:3])}")
    return sentence(f"You have {number(count)} friends: "
                    f"{join_names([row['name'] for row in rows[:3]])}")


def presence(data: dict) -> str:
    online = data.get("online") or []
    if not online:
        return sentence("No friends are online right now")
    if len(online) == 1:
        who = online[0]
        return sentence(f"One friend is online: {who['name']} is {who['state']}")
    shown = online[:3]
    parts = [f"{row['name']} is {row['state']}" for row in shown]
    clause = ", ".join(parts[:-1]) + " and " + parts[-1]
    rest = len(online) - len(shown)
    tail = f", and {number(rest)} more" if rest > 0 else ""
    return sentence(f"{number(len(online))} friends online: {clause}{tail}")


def party(data: dict) -> str:
    if not data.get("in_party"):
        return sentence("You are not in a party right now")
    size = int(data.get("size") or 0)
    limit = int(data.get("max_size") or 0)
    privacy = data.get("privacy") or "private"
    others = [member for member in data.get("members") or []
              if member.get("account_id") and member.get("account_id") != data.get("me")]
    if not others:
        return sentence(f"Your party is {privacy} and nobody else has joined yet")
    ready = [member for member in others if member.get("ready") is True]
    waiting = [member for member in others if member.get("ready") is False]
    unknown = [member for member in others if member.get("ready") not in (True, False)]
    if not ready and not waiting:
        tail = "the ready state is not shown yet"
    elif len(ready) == len(others):
        names = [member["name"] for member in others][:3]
        tail = f"{join_names(names)} {'is' if len(names) == 1 else 'are'} ready"
    elif ready:
        names = [member["name"] for member in ready][:2]
        if unknown:
            tail = (f"{join_names(names)} {'is' if len(names) == 1 else 'are'} ready, "
                    "and not all ready states are shown yet")
        else:
            tail = f"{join_names(names)} {'is' if len(names) == 1 else 'are'} ready, the rest are not"
    elif unknown:
        tail = "nobody is shown as ready yet"
    else:
        tail = "nobody is ready yet"
    size_text = f"{size} of {limit} members" if limit else f"{size} members"
    return sentence(f"Your party has {size_text} and is {privacy}; {tail}")


def shop(data: dict) -> str:
    items = int(data.get("items") or 0)
    if items == 0:
        return sentence("The item shop looks empty right now")
    minutes = data.get("expires_in_minutes")
    if minutes is None:
        return sentence(f"The item shop has {number(items)} items")
    if minutes <= 0:
        return sentence(f"The item shop has {number(items)} items and is about to refresh")
    hours = minutes // 60
    if hours < 1:
        return sentence(f"The item shop has {number(items)} items and refreshes in under an hour")
    unit = "hour" if hours == 1 else "hours"
    return sentence(f"The item shop has {number(items)} items and refreshes in "
                    f"{number(hours)} {unit}")


def live(data: dict) -> str:
    events = data.get("events") or []
    if not events:
        return sentence("Nothing special is live right now")
    names = [event["name"] for event in events]
    if len(names) == 1:
        return sentence(f"One thing is live: {names[0]}")
    shown = names[:2]
    rest = len(names) - len(shown)
    tail = f", and {number(rest)} more" if rest > 0 else ""
    return sentence(f"{number(len(names))} things are live: {join_names(shown)}{tail}")


def brief(party_data: dict, presence_data: dict, live_data: dict) -> list:
    """Party first, then who is online, then what is live."""
    return [party(party_data), presence(presence_data), live(live_data)]


_BUILDERS = {"friends": friends, "presence": presence, "party": party,
             "shop": shop, "live": live}


def build(command: str, data: dict) -> str:
    builder = _BUILDERS.get(command)
    if builder is None:
        raise ValueError(f"Unknown command: {command}")
    return builder(data)
