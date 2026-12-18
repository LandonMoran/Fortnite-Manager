"""The one session file: refresh token, access token, account id. Mode 600."""

from __future__ import annotations

import json
import math
import os
import tempfile
import time
from dataclasses import dataclass
from pathlib import Path

from .errors import VoiceReadError

# A new access token is fetched this many seconds before the old one ends.
REFRESH_MARGIN_SECONDS = 120

_DEFAULT_PATH = Path(__file__).resolve().parent.parent / ".session" / "session.json"


def session_file() -> Path:
    """Where the session lives. ``VOICE_READ_SESSION`` moves it."""
    chosen = os.environ.get("VOICE_READ_SESSION", "").strip()
    return Path(chosen).expanduser() if chosen else _DEFAULT_PATH


@dataclass
class Session:
    refresh_token: str = ""
    access_token: str = ""
    account_id: str = ""
    display_name: str = ""
    expires_at: float = 0.0

    def usable(self, now: float | None = None) -> bool:
        """True when the access token still has more than two minutes left."""
        moment = time.time() if now is None else float(now)
        return bool(self.access_token) and self.expires_at - REFRESH_MARGIN_SECONDS > moment

    def describe(self) -> str:
        return self.display_name or self.account_id or "this account"


def _expires_seconds(value) -> int:
    """A finite positive lifetime in whole seconds, or 0."""
    if isinstance(value, bool) or value is None:
        return 0
    try:
        if isinstance(value, str):
            text = value.strip()
            if not text:
                return 0
            number = float(text)
        elif isinstance(value, (int, float)):
            number = float(value)
        else:
            return 0
    except (TypeError, ValueError, OverflowError):
        return 0
    if not math.isfinite(number) or number <= 0:
        return 0
    try:
        return int(number)
    except (TypeError, ValueError, OverflowError):
        return 0


def session_from_token_reply(reply: dict, previous: Session | None = None,
                             now: float | None = None) -> Session:
    """Build a session from Epic's token reply."""
    moment = time.time() if now is None else float(now)
    previous = previous or Session()
    expires_in = _expires_seconds(reply.get("expires_in"))
    def clean(value) -> str:
        return value.strip() if isinstance(value, str) else ""

    return Session(
        refresh_token=clean(reply.get("refresh_token")) or previous.refresh_token or "",
        access_token=clean(reply.get("access_token")),
        account_id=clean(reply.get("account_id")) or previous.account_id or "",
        display_name=str(
            reply.get("displayName")
            or reply.get("display_name")
            or previous.display_name
            or ""
        ),
        expires_at=moment + expires_in if expires_in else 0.0,
    )


def load_session(path: Path | None = None) -> Session:
    """Read the session file. A missing file is not an error."""
    target = path or session_file()
    try:
        raw = target.read_text(encoding="utf-8")
    except FileNotFoundError:
        return Session()
    except OSError as err:
        raise VoiceReadError(f"The session file cannot be read: {err.strerror or err}") from None
    _private(target)
    try:
        data = json.loads(raw)
    except ValueError:
        raise VoiceReadError("The session file is damaged. Run login again.") from None
    if not isinstance(data, dict):
        raise VoiceReadError("The session file is damaged. Run login again.")
    raw_expires = data.get("expires_at")
    try:
        expires_at = 0.0 if raw_expires in (None, "") else float(raw_expires)
    except (TypeError, ValueError, OverflowError):
        raise VoiceReadError("The session file is damaged. Run login again.") from None
    if not math.isfinite(expires_at) or expires_at < 0 or expires_at > 10 ** 12:
        raise VoiceReadError("The session file is damaged. Run login again.")
    return Session(
        refresh_token=str(data.get("refresh_token") or ""),
        access_token=str(data.get("access_token") or ""),
        account_id=str(data.get("account_id") or ""),
        display_name=str(data.get("display_name") or ""),
        expires_at=expires_at,
    )


def save_session(session: Session, path: Path | None = None) -> Path:
    """Write the session file so that only the owner can read it."""
    target = path or session_file()
    try:
        target.parent.mkdir(mode=0o700, parents=True, exist_ok=True)
    except OSError as err:
        raise VoiceReadError(f"The session folder cannot be made: {err.strerror or err}") from None
    payload = {
        "refresh_token": session.refresh_token,
        "access_token": session.access_token,
        "account_id": session.account_id,
        "display_name": session.display_name,
        "expires_at": round(float(session.expires_at), 3),
        "saved_at": round(time.time(), 3),
    }
    handle_fd = None
    temporary = None
    try:
        handle_fd, temporary = tempfile.mkstemp(prefix=".session-", dir=str(target.parent))
        with os.fdopen(handle_fd, "w", encoding="utf-8") as handle:
            handle_fd = None
            json.dump(payload, handle)
        os.chmod(temporary, 0o600)
        os.replace(temporary, target)
    except OSError as err:
        if handle_fd is not None:
            try:
                os.close(handle_fd)
            except OSError:
                pass
        if temporary is not None:
            try:
                os.unlink(temporary)
            except OSError:
                pass
        raise VoiceReadError(f"The session file cannot be saved: {err.strerror or err}") from None
    _private(target)
    return target


def _private(path: Path) -> None:
    """Make an existing session file owner-only if it is not already."""
    try:
        if path.stat().st_mode & 0o077:
            os.chmod(path, 0o600)
    except OSError:
        pass
