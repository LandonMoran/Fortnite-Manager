"""``mode live <name>``: change the lobby mode now.

The order, proven with the real client on 2026-12-10:

1. read the party and apply the guards
2. PATCH the member meta with the link and a timestamp
3. PATCH the party meta with his exact config
4. DELETE his own membership, once
5. poll for the client to rejoin, then check the member record

The client writes its own member meta when it rejoins, so it keeps our link
only when our timestamp is one second ahead of the timestamp the client wrote.
So each run reads the client's timestamp, writes ours one second later, and
polls again. Three tries at most, then it says the client took its value back.

Every timestamp and every attempt goes to a small text file next to the
session file, so the race can be read afterwards. No token is ever written
there.
"""

from __future__ import annotations

import json
import os
import time
from dataclasses import dataclass
from datetime import datetime, timezone
from pathlib import Path

from . import party as party_table
from . import routes, speak
from .errors import ModeLaunchError
from .party import MEMBER_META_KEY, PARTY_META_KEY, Refused

POLL_SECONDS = 2.0
REJOIN_SECONDS = 20.0
CONFIRM_READS = 3
MAX_RETRIES = 3
STALE_STATUSES = (409, 412)

_LOG_PATH = Path(__file__).resolve().parent.parent / ".session" / "live.log"


def log_file() -> Path:
    """Where the race log lives. ``MODE_LAUNCH_LOG`` moves it."""
    chosen = os.environ.get("MODE_LAUNCH_LOG", "").strip()
    return Path(chosen).expanduser() if chosen else _LOG_PATH


class LiveLog:
    """Appends one plain line per event. A failed write is not an error."""

    def __init__(self, path: Path | None = None) -> None:
        self.path = Path(path) if path is not None else log_file()

    def __call__(self, message: str) -> None:
        stamp = datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%S.%f")[:-3]
        try:
            self.path.parent.mkdir(mode=0o700, parents=True, exist_ok=True)
            flags = os.O_WRONLY | os.O_CREAT | os.O_APPEND | getattr(os, "O_NOFOLLOW", 0)
            fd = os.open(self.path, flags, 0o600)
            try:
                try:
                    os.fchmod(fd, 0o600)
                except (AttributeError, OSError):
                    pass
                with os.fdopen(fd, "a", encoding="utf-8") as handle:
                    handle.write(f"{stamp} {message}\n")
            except BaseException:
                try:
                    os.close(fd)
                except OSError:
                    pass
                raise
        except OSError:
            pass


@dataclass
class LiveResult:
    ok: bool
    spoken: str
    exit_code: int = 0
    reason: str = ""
    log_path: str = ""


def run_live(launcher, mode, *, clock=time.monotonic, sleep=time.sleep,
             poll_interval: float = POLL_SECONDS,
             rejoin_timeout: float = REJOIN_SECONDS,
             confirm_reads: int = CONFIRM_READS,
             max_retries: int = MAX_RETRIES, log=None) -> LiveResult:
    """Change the lobby now, or say plainly that it did not work."""
    logger = LiveLog() if log is None else log
    log_path = str(getattr(logger, "path", "") or "")
    account_id = str(getattr(getattr(launcher, "session", None), "account_id", "") or "").strip()
    target = mode.island_code

    def finish(ok: bool, spoken: str, exit_code: int, reason: str = "") -> LiveResult:
        logger(f"end: ok={ok} reason={reason or 'none'}")
        return LiveResult(ok=ok, spoken=spoken, exit_code=exit_code,
                          reason=reason, log_path=log_path)

    logger(f"start: mode={mode.name!r} code={target} account={'present' if account_id else 'none'}")
    if not account_id:
        logger("no account id in the session")
        return finish(False, "There is no account id in the session. Run login again.",
                      2, "no account id")

    try:
        party, member = party_table.read_own_party(launcher, account_id)
    except Refused as err:
        logger(f"refused: {err.message}")
        return finish(False, err.message, err.exit_code, err.message)
    except ModeLaunchError as err:
        logger(f"error: {err.status or 'failed'}: {err}")
        return finish(False, speak.live_failure_sentence(), 1,
                      f"the party read failed: {err.status or 'failed'}")

    try:
        party_id = str(party.get("id") or "")
        logger(f"party {party_id} has {len(party_table.members(party))} member(s)")

        # Every shape the writes depend on is checked before write 1, so a bad
        # party config or member meta stops the run before anything is sent.
        _party_config(party)
        party_table.decode_matchmaking_info(member)
        party_table.decode_party_matchmaking_info(party)
        _revision(_dict(party).get("revision"))
        _revision(_dict(member).get("revision"))

        # Write 1: his own member meta.
        if not _write_member(launcher, party_id, account_id, member, target, logger):
            return finish(False, speak.live_failure_sentence(), 1, "the member write failed")

        # Write 2: the party meta with his exact config, read fresh so it is current.
        fresh = party_table.refresh_party(launcher, account_id, party_id) or party
        if not _write_party(launcher, party_id, fresh, target, logger):
            return finish(False, speak.live_failure_sentence(), 1, "the party write failed")

        # Write 3: his own membership, once. The party itself is never deleted.
        if not _remove_member(launcher, party_id, account_id, logger):
            return finish(False, speak.live_failure_sentence(), 1, "the removal failed")

        # The client rejoins with its own member meta. Read what it wrote.
        current = _wait_for_party(launcher, account_id, clock, sleep,
                                  poll_interval, rejoin_timeout, logger)
        if current is None:
            return finish(False, speak.live_failure_sentence(), 1,
                          f"no party came back in {rejoin_timeout:g} s")
        party_id = _party_id(current, party_id)

        attempts = 0
        while True:
            member_now = party_table.find_member(current, account_id)
            value = party_table.link_id(member_now)
            raw = party_table.member_timestamp(member_now)
            logger(_attempt_line(attempts, member_now, value, raw))

            if value == target:
                kept, current = _still_ours(launcher, account_id, target, clock, sleep,
                                            poll_interval, confirm_reads, logger)
                party_id = _party_id(current, party_id)
                if kept:
                    return finish(True, speak.live_success_sentence(mode), 0)
                member_now = party_table.find_member(current, account_id)
                raw = party_table.member_timestamp(member_now)
                logger("the client changed the value after it was ours")

            if attempts >= max_retries:
                logger(f"stop: the client took its own value back after {attempts} tries")
                return finish(False, speak.live_taken_back_sentence(attempts), 1,
                              "the client took its own value back")

            when = party_table.one_second_later(raw)
            if when is None:
                logger(f"no usable client timestamp: {raw!r}")
                return finish(False, speak.live_failure_sentence(), 1,
                              "the client left no usable timestamp")

            attempts += 1
            logger(f"retry {attempts}: write timestamp "
                   f"{party_table.format_timestamp(when)} "
                   f"({party_table.to_milliseconds(when)} ms)")
            if not _write_member(launcher, party_id, account_id, member_now, target,
                                 logger, when=when):
                return finish(False, speak.live_failure_sentence(), 1,
                              f"the member write failed on try {attempts}")

            current = _wait_for_value(launcher, account_id, target, clock, sleep,
                                      poll_interval, rejoin_timeout, logger) or current
            party_id = _party_id(current, party_id)
    except ModeLaunchError as err:
        # A read or write failed while the command was running. Say one short
        # sentence instead of letting the error escape with no spoken result.
        logger(f"error: {err.status or 'failed'}: {err}")
        return finish(False, speak.live_failure_sentence(), 1,
                      f"a party call failed: {err.status or 'failed'}")


# -- the three writes ------------------------------------------------------

def _attempt_line(number: int, member, value, raw) -> str:
    revision = member.get("revision") if isinstance(member, dict) else None
    moment = party_table.parse_timestamp(raw)
    if moment is None:
        stamp = f"timestamp={raw!r}"
    else:
        stamp = (f"timestamp={party_table.format_timestamp(moment)} "
                 f"({party_table.to_milliseconds(moment)} ms)")
    return f"attempt {number}: link={value} {stamp} revision={revision}"


def _revision(value, what: str = "party reply") -> int:
    """A numeric revision, or a spoken error instead of a traceback."""
    if value is None or value == "":
        return 0
    if isinstance(value, bool) or not isinstance(value, (int, float)):
        raise ModeLaunchError(f"The {what} has no usable revision.")
    try:
        number = int(value)
    except (TypeError, ValueError, OverflowError):
        raise ModeLaunchError(f"The {what} has no usable revision.") from None
    if number != value:
        raise ModeLaunchError(f"The {what} has no usable revision.")
    return number


def _send_member(launcher, party_id: str, account_id: str, member, code: str,
                 when: datetime | None) -> None:
    info = party_table.build_matchmaking_info(member, code, when=when)
    body = {
        "delete": [],
        "revision": _revision(_dict(member).get("revision")),
        "update": {MEMBER_META_KEY: json.dumps(info, separators=(",", ":"))},
    }
    launcher.call(routes.party_member_meta(launcher.hosts, party_id, account_id),
                  method="PATCH", json_body=body)


def _write_member(launcher, party_id: str, account_id: str, member, code: str,
                  logger, *, when: datetime | None = None) -> bool:
    """PATCH the member meta. One retry when the revision is stale."""
    try:
        _send_member(launcher, party_id, account_id, member, code, when)
        logger("member meta: ok")
        return True
    except ModeLaunchError as err:
        logger(f"member meta: {err.status or 'failed'}")
        if err.status not in STALE_STATUSES:
            return False
    fresh = party_table.refresh_party(launcher, account_id, party_id)
    fresh_member = party_table.find_member(fresh, account_id) if fresh else None
    if fresh_member is None:
        return False
    try:
        _send_member(launcher, party_id, account_id, fresh_member, code, when)
        logger("member meta after a stale revision: ok")
        return True
    except ModeLaunchError as err:
        logger(f"member meta after a stale revision: {err.status or 'failed'}")
        return False


def _party_config(party) -> dict:
    """The party config, an empty object when absent, refused when malformed."""
    party_dict = _dict(party)
    if "config" not in party_dict:
        return {}
    raw_config = party_dict["config"]
    if isinstance(raw_config, dict):
        return raw_config
    raise ModeLaunchError(
        "Epic sent a party config this app cannot read, so nothing was changed.")


def _send_party(launcher, party_id: str, party, code: str) -> None:
    config = _party_config(party)
    existing = party_table.decode_party_matchmaking_info(party)
    info = party_table.build_party_matchmaking_info(code, existing)
    body = {
        "config": config,
        "revision": _revision(_dict(party).get("revision")),
        "meta": {
            "update": {
                PARTY_META_KEY: json.dumps(info, separators=(",", ":")),
            }
        },
    }
    launcher.call(routes.party(launcher.hosts, party_id),
                  method="PATCH", json_body=body)


def _write_party(launcher, party_id: str, party, code: str, logger) -> bool:
    """PATCH the party meta with the full config. One retry when stale."""
    try:
        _send_party(launcher, party_id, party, code)
        logger("party meta: ok")
        return True
    except ModeLaunchError as err:
        logger(f"party meta: {err.status or 'failed'}")
        if err.status not in STALE_STATUSES:
            return False
    account_id = str(getattr(launcher.session, "account_id", "") or "")
    fresh = party_table.refresh_party(launcher, account_id, party_id)
    if fresh is None:
        return False
    try:
        _send_party(launcher, party_id, fresh, code)
        logger("party meta after a stale revision: ok")
        return True
    except ModeLaunchError as err:
        logger(f"party meta after a stale revision: {err.status or 'failed'}")
        return False


def _dict(value) -> dict:
    return value if isinstance(value, dict) else {}


def _remove_member(launcher, party_id: str, account_id: str, logger) -> bool:
    """DELETE his own membership. There is exactly one of these in the tool."""
    try:
        launcher.call(routes.party_member(launcher.hosts, party_id, account_id),
                      method="DELETE")
        logger("member removal: ok")
        return True
    except ModeLaunchError as err:
        logger(f"member removal: {err.status or 'failed'}")
        return False


# -- the polls -------------------------------------------------------------

def _wait_for_party(launcher, account_id: str, clock, sleep,
                    poll_interval: float, timeout: float, logger):
    """Poll until a party comes back, or give up."""
    deadline = clock() + timeout
    while clock() < deadline:
        party = party_table.current_party(
            launcher.call(routes.party_user(launcher.hosts, account_id)))
        if party is not None:
            logger("the party came back")
            return party
        sleep(poll_interval)
    return None


def _wait_for_value(launcher, account_id: str, target: str, clock, sleep,
                    poll_interval: float, timeout: float, logger):
    """Poll until the member holds our link. Returns the last party read."""
    deadline = clock() + timeout
    last = None
    while clock() < deadline:
        party = party_table.current_party(
            launcher.call(routes.party_user(launcher.hosts, account_id)))
        if party is not None:
            last = party
            if party_table.link_id(party_table.find_member(party, account_id)) == target:
                return party
        sleep(poll_interval)
    return last


def _party_id(party, fallback: str) -> str:
    """The current party id, or the last one when the read has none."""
    value = _dict(party).get("id")
    return str(value) if value else fallback


def _still_ours(launcher, account_id: str, target: str, clock, sleep,
                poll_interval: float, reads: int, logger):
    """Read a few times. False when the party, member or link is not ours."""
    party = None
    for _ in range(max(1, reads)):
        sleep(poll_interval)
        party = party_table.current_party(
            launcher.call(routes.party_user(launcher.hosts, account_id)))
        member = party_table.find_member(party, account_id) if party else None
        value = party_table.link_id(member)
        logger(f"confirm: link={value} "
               f"timestamp={party_table.member_timestamp(member)!r}")
        if party is None or member is None or value is None or value != target:
            return False, party
    return True, party
