#!/usr/bin/env python3
"""Write kotlin-core/locker/src/main/resources/locker/cosmetic-names.txt.

The source is the public catalogue at https://fortnite-api.com/v2/cosmetics/br,
which needs no account and no token. Only the slots the Locker tab shows are kept,
and only items whose display name is known.

Run from the repo root:

    python3 tools/generate_cosmetic_names.py
"""

import json
import urllib.request

URL = "https://fortnite-api.com/v2/cosmetics/br"
OUT = "kotlin-core/locker/src/main/resources/locker/cosmetic-names.txt"

TYPES = {
    "AthenaCharacter",
    "AthenaBackpack",
    "AthenaPickaxe",
    "AthenaGlider",
    "AthenaDance",
    "AthenaItemWrap",
    "AthenaSkyDiveContrail",
    "CosmeticShoes",
    "AthenaSparksAura",
}

HEADER = """# Named cosmetics for the Locker tab, from the public catalogue at
# https://fortnite-api.com/v2/cosmetics/br (read 2026-12-13). Regenerate with
# tools/generate_cosmetic_names.py. One line per item: lower-case template id,
# one tab, the display name the game uses.
"""


def main() -> None:
    with urllib.request.urlopen(URL, timeout=120) as response:
        data = json.load(response)["data"]
    rows = {}
    for item in data:
        backend = (item.get("type") or {}).get("backendValue")
        if backend not in TYPES:
            continue
        name = (item.get("name") or "").strip()
        if not name or name.lower() in ("null", "none", "tbd"):
            continue
        rows[f"{backend}:{item['id']}".lower()] = name
    with open(OUT, "w", encoding="utf-8") as handle:
        handle.write(HEADER)
        for key in sorted(rows):
            handle.write(f"{key}\t{rows[key]}\n")
    print(f"{len(rows)} names written to {OUT}")


if __name__ == "__main__":
    main()
