#!/usr/bin/env python3
"""Write kotlin-core/locker/src/main/resources/locker/cosmetic-names.txt.

The sources are public and need no account and no token:

  * https://fortnite-api.com/v2/cosmetics/br for every cosmetic item;
  * https://fortnite-api.com/v2/cosmetics/tracks for jam tracks, which the
    profile stores under `SparksSong:` and the item catalogue does not list.

Only the slots the Locker tab shows are kept, and only items whose display name
is known.

The app never downloads this at run time: it reads the committed resource that
this script writes. Run this script in CI (Android Release does) or by hand:

    python3 tools/generate_cosmetic_names.py

If a source cannot be reached, the committed map is kept untouched and the
script exits 0, so a release is never blocked by a catalogue outage. It says in
one line which of the two happened.
"""

import json
import os
import sys
import tempfile
import urllib.request

URL = "https://fortnite-api.com/v2/cosmetics/br"
TRACKS_URL = "https://fortnite-api.com/v2/cosmetics/tracks"
OUT = "kotlin-core/locker/src/main/resources/locker/cosmetic-names.txt"

# Every catalogue backend type the Locker tab can show, plus the banner and
# loading screen that share the Platform schema with lobby music.
TYPES = {
    "AthenaCharacter",
    "AthenaBackpack",
    "AthenaPickaxe",
    "AthenaGlider",
    "AthenaDance",
    # Sprays, emojis, emoticons and toys sit in the emote slots of the profile
    # under AthenaDance, but the public catalogue files them under their own
    # type. Keep them so an emote row never says the name is not known.
    "AthenaSpray",
    "AthenaEmoji",
    "AthenaEmoticon",
    "AthenaToy",
    "AthenaItemWrap",
    "AthenaSkyDiveContrail",
    "CosmeticShoes",
    "SparksAura",
    "AthenaMusicPack",
    "CosmeticCompanion",
    "AthenaPet",
    "AthenaPetCarrier",
    "AthenaLoadingScreen",
    "BannerToken",
}

# The profile template prefix for a catalogue type whose slot id uses another.
# The profile stores sprays, emojis, emoticons and toys under AthenaDance, auras
# under AthenaSparksAura, and old pets as back blings under AthenaBackpack.
ALIASES = {
    "AthenaSpray": "AthenaDance",
    "AthenaEmoji": "AthenaDance",
    "AthenaEmoticon": "AthenaDance",
    "AthenaToy": "AthenaDance",
    "SparksAura": "AthenaSparksAura",
    "AthenaPet": "AthenaBackpack",
    "AthenaPetCarrier": "AthenaBackpack",
}

# Official items whose catalogue name is a placeholder ("null" or "TBD"),
# or that mean "no item chosen". These names are always written, after the
# catalogue is read, so the placeholder skip rule never drops them.
EXTRA_NAMES = {
    "athenaskydivecontrail:defaultcontrail": "None",
    "athenaloadingscreen:lsid_defaultbg": "Default Loading Screen",
    "athenamusicpack:musicpack_000_default": "Default Lobby Music",
}

# Jam tracks are not in the BR cosmetic catalogue. The tracks endpoint gives
# their id and title, and the profile template prefix is SparksSong.
TRACK_PREFIX = "SparksSong"

HEADER = """# Named cosmetics for the Locker tab, from the public catalogue at
# https://fortnite-api.com/v2/cosmetics/br and the jam tracks at
# https://fortnite-api.com/v2/cosmetics/tracks. Regenerate with
# tools/generate_cosmetic_names.py. One line per item: lower-case template id,
# one tab, the display name the game uses.
"""


def _clean(text: str) -> str:
    """Strip control characters and surrounding whitespace."""
    return "".join(ch for ch in text if ord(ch) >= 0x20 and ord(ch) != 0x7F).strip()


def _has_control(text: str) -> bool:
    """True when text holds a tab, newline or any other control character."""
    return any(ord(ch) < 0x20 or ord(ch) == 0x7F for ch in text)


def _read_json(url: str):
    with urllib.request.urlopen(url, timeout=120) as response:
        return json.load(response)


def _add(rows: dict, prefix: str, raw_id, raw_name) -> None:
    if not isinstance(raw_id, str) or not isinstance(raw_name, str):
        return
    if _has_control(raw_id) or _has_control(raw_name):
        return
    item_id = raw_id.strip()
    name = raw_name.strip()
    if not item_id or not name:
        return
    if name.lower() in ("null", "none", "tbd"):
        return
    key = f"{prefix}:{item_id}".lower()
    if _has_control(key) or _has_control(name):
        return
    rows[key] = name


def rows_from_catalogue() -> dict:
    data = _read_json(URL)["data"]
    rows = {}
    for item in data:
        if not isinstance(item, dict):
            continue
        item_type = item.get("type")
        if not isinstance(item_type, dict):
            continue
        backend = item_type.get("backendValue")
        if not isinstance(backend, str) or backend not in TYPES:
            continue
        prefix = ALIASES.get(backend, backend)
        _add(rows, prefix, item.get("id"), item.get("name"))

    try:
        tracks = _read_json(TRACKS_URL)["data"]
        for track in tracks:
            if not isinstance(track, dict):
                continue
            _add(rows, TRACK_PREFIX, track.get("id"), track.get("title"))
    except Exception as error:  # noqa: BLE001 - keep the main catalogue names
        print(
            "The jam track catalogue could not be read, so jam track names are skipped: "
            f"{type(error).__name__}."
        )
    rows.update(EXTRA_NAMES)
    return rows


def write_atomically(rows: dict) -> None:
    """Write beside the target, then replace it, so a cut run cannot empty the map."""
    directory = os.path.dirname(OUT) or "."
    os.makedirs(directory, exist_ok=True)
    fd, temporary = tempfile.mkstemp(dir=directory, prefix=".cosmetic-names.", suffix=".tmp")
    try:
        with os.fdopen(fd, "w", encoding="utf-8") as handle:
            handle.write(HEADER)
            for key in sorted(rows):
                name = rows[key]
                if _has_control(key) or _has_control(name):
                    continue
                handle.write(f"{key}\t{name}\n")
        os.replace(temporary, OUT)
    except BaseException:
        if os.path.exists(temporary):
            os.remove(temporary)
        raise


def main() -> int:
    try:
        rows = rows_from_catalogue()
    except Exception as error:  # noqa: BLE001 - any failure keeps the committed map
        print(
            "The cosmetic catalogue could not be read, so the committed name map "
            f"is kept and nothing failed: {type(error).__name__}."
        )
        return 0
    if not rows:
        print("The cosmetic catalogue sent no names, so the committed name map is kept.")
        return 0
    write_atomically(rows)
    print(f"{len(rows)} names written to {OUT}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
