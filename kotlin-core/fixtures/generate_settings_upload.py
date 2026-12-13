"""Write the expected upload request for the settings editor, using Python's own code.

The Kotlin editor builds its PUT itself. This script builds the same request with the Python
that the app used to run (`fortnite_cloud_sync_backend.FortniteCloudStorage._upload_file_bytes`):
the same `quote(..., safe="")`, the same URL, the same two headers in the same order.

Run from the repository root:

    python3 kotlin-core/fixtures/generate_settings_upload.py

The values are made up. No real account id, token or file from a phone is used.
"""

from __future__ import annotations

import pathlib
from urllib.parse import quote

BASE_URL = "https://fortnite-public-service-prod11.ol.epicgames.com"
ACCOUNT_ID = "0123456789abcdef0123456789abcdef"
TOKEN = "bearer-token-for-a-test"
UNIQUE_FILENAME = "ClientSettings.Sav"

# The same bytes the editor would upload: a cut-down save with bytes that are not text.
BODY = bytes([0x45, 0x43, 0x46, 0x44, 0x00, 0xF6, 0x19, 0x01, 0x00, 0x00, 0x00, 0xFF, 0x7F, 0x00])


def upload_request(account_id: str, token: str, unique_filename: str, file_data: bytes) -> bytes:
    """The request Python's requests.put sends, written out in a fixed order."""
    encoded_filename = quote(unique_filename, safe="")
    url = f"{BASE_URL}/fortnite/api/cloudstorage/user/{account_id}/{encoded_filename}"
    headers = {
        "Authorization": f"bearer {token}",
        "Content-Type": "application/octet-stream",
    }
    head = "PUT " + url + "\n"
    for name, value in headers.items():
        head += name + ": " + value + "\n"
    return head.encode("utf-8") + b"\n" + file_data


def main() -> None:
    target = (
        pathlib.Path(__file__).resolve().parent.parent
        / "settings-core/src/test/resources/settings-upload"
    )
    target.mkdir(parents=True, exist_ok=True)
    (target / "expected_request.bin").write_bytes(
        upload_request(ACCOUNT_ID, TOKEN, UNIQUE_FILENAME, BODY)
    )
    (target / "expected_filename_encoded.txt").write_text(
        quote(UNIQUE_FILENAME, safe="") + "\n" + quote("a b:c/d.sav", safe="") + "\n",
        encoding="utf-8",
    )
    print("wrote", target)


if __name__ == "__main__":
    main()
