#!/usr/bin/env python3
"""Write kotlin-core/locker/src/main/resources/locker/cosmetic-names.txt.

The source is the public catalogue at https://fortnite-api.com/v2/cosmetics/br,
which needs no account and no token. Only the slots the Locker tab shows are kept,
and only items whose display name is known.

The app never downloads this at run time: it reads the committed resource that
this script writes. Run this script in CI (Android Release does) or by hand:

    python3 tools/generate_cosmetic_names.py

If the catalogue cannot be reached, the committed map is kept untouched and the
script exits 0, so a release is never blocked by a catalogue outage. It says in
one line which of the two happened.
"""

import json
import os
import sys
import tempfile
import urllib.request

URL = "https://fortnite-api.com/v2/cosmetics/br"
OUT = "kotlin-core/locker/src/main/resources/locker/cosmetic-names.txt"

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
    "AthenaSparksAura",
}

# The profile template prefix for a catalogue type whose slot id uses another.
ALIASES = {
    "AthenaSpray": "AthenaDance",
    "AthenaEmoji": "AthenaDance",
    "AthenaEmoticon": "AthenaDance",
    "AthenaToy": "AthenaDance",
}

HEADER = """# Named cosmetics for the Locker tab, from the public catalogue at
# https://fortnite-api.com/v2/cosmetics/br. Regenerate with
# tools/generate_cosmetic_names.py. One line per item: lower-case template id,
# one tab, the display name the game uses.
"""


def _has_control(text: str) -> bool:
    """True when text holds a tab, newline or any other control character."""
    return any(ord(ch) < 0x20 or ord(ch) == 0x7F for ch in text)


def rows_from_catalogue() -> dict:
    with urllib.request.urlopen(URL, timeout=120) as response:
        data = json.load(response)["data"]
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
        raw_id = item.get("id")
        if not isinstance(raw_id, str) or _has_control(raw_id):
            continue
        item_id = raw_id.strip()
        if not item_id or _has_control(item_id):
            continue
        raw_name = item.get("name")
        if isinstance(raw_name, str) and _has_control(raw_name):
            continue
        name = raw_name.strip() if isinstance(raw_name, str) else ""
        if not name or _has_control(name) or name.lower() in ("null", "none", "tbd"):
            continue
        prefix = ALIASES.get(backend, backend)
        rows[f"{prefix}:{item_id}".lower()] = name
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
