"""Switch the mode of the running Fortnite client with the launch link.

Epic's content service tells the open game client to select a link. The client
then writes the mode into its own party record and the lobby changes, with no
restart and no party write. This was proved live on 2026-12-11 (Xbox); see
``docs/LIVE_MODE_LAUNCHLINK.md``.

One command sends one launch link and prints the reply. The body is always the
two bytes ``{}``. The request is built in one place, so the Android app can send
the same bytes (see ``app/src/main/java/com/fortnitecloudsync/data/ModeSwitch.kt``
and the fixture ``app/src/test/resources/launch_request.txt``).

Modes and team sizes come from a table. A team size the mode does not offer is
refused before anything is sent, using the live ``matchmakingV2.maxTeamSize``
that the links service reports for the code.

The token needs the scope ``content-service:project:launch-data=6``.

Usage::

    python3 modetest/launch_mode.py --mode blitz --team solo
    python3 modetest/launch_mode.py --mode zero-build --team squad --dry
    python3 modetest/launch_mode.py --island 4059-2791-0712
"""

from __future__ import annotations

import argparse
import http.client
import json
import os
import sys
import urllib.error
import urllib.parse
import urllib.request
from dataclasses import dataclass
from pathlib import Path
from typing import Callable, Iterable

LAUNCH_HOST = "https://content-service.bfda.live.use1a.on.epicgames.com"
LINKS_HOST = "https://links-public-service-live.ol.epicgames.com"

# The app sends every request through python-requests, and this tool keeps the
# same user agent so both sides look like one client.
USER_AGENT = "python-requests/2.34.2"

LAUNCH_PATH = "/api/content/v2/launch/link/{code}"
LINK_PATH = "/links/api/fn/mnemonic/{code}"
BODY = "{}"
TIMEOUT_SECONDS = 30
SESSION_ENV = "MODE_LAUNCH_SESSION"
DEFAULT_SESSION = Path(__file__).resolve().parent.parent / "mode-launch" / ".session" / "session.json"

TEAM_SIZE = {"solo": 1, "duo": 2, "squad": 4}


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


class ToolError(Exception):
    """A problem the tool reports in words, with nothing sent."""


@dataclass(frozen=True)
class GameMode:
    key: str
    name: str
    # Team name -> link code. The same code can serve more than one team size.
    codes: dict[str, str]


MODES: tuple[GameMode, ...] = (
    GameMode(
        "br",
        "Battle Royale",
        {"solo": "experience_br", "duo": "experience_br", "squad": "experience_br"},
    ),
    GameMode(
        "zero-build",
        "Zero Build",
        {
            "solo": "playlist_nobuildbr_solo",
            "duo": "playlist_nobuildbr_duo",
            "squad": "playlist_nobuildbr_squad",
        },
    ),
    GameMode("reload", "Reload", {"solo": "experience_reload"}),
    GameMode(
        "blitz",
        "Blitz Royale",
        {
            "solo": "playlist_forbiddenfruitnobuildbrsolo",
            "duo": "playlist_forbiddenfruitnobuildbrduo",
            "squad": "playlist_forbiddenfruitnobuildbrsquad",
        },
    ),
)


@dataclass(frozen=True)
class LaunchRequest:
    """The one request shape. The Android app builds the same fields."""

    link_code: str
    token: str

    @property
    def url(self) -> str:
        return LAUNCH_HOST + self.path

    @property
    def path(self) -> str:
        return LAUNCH_PATH.format(code=urllib.parse.quote(self.link_code, safe=""))

    def headers(self) -> list[tuple[str, str]]:
        return [
            ("Authorization", f"bearer {self.token}"),
            ("Content-Type", "application/json"),
            ("User-Agent", USER_AGENT),
            ("Accept", "*/*"),
            ("Accept-Encoding", "gzip, deflate"),
            ("Connection", "keep-alive"),
            ("Content-Length", str(len(BODY.encode("utf-8")))),
        ]

    def render(self) -> str:
        """The request as text, one character for one character.

        The Android test compares this string with its own render, from the
        fixture ``app/src/test/resources/launch_request.txt``.
        """
        host = urllib.parse.urlsplit(self.url).hostname or ""
        lines = [f"POST {self.path} HTTP/1.1", f"Host: {host}"]
        lines.extend(f"{name}: {value}" for name, value in self.headers())
        return "\n".join(lines) + "\n\n" + BODY

    def render_for_dry_run(self) -> str:
        """The request for --dry, with the bearer token hidden."""
        host = urllib.parse.urlsplit(self.url).hostname or ""
        lines = [f"POST {self.path} HTTP/1.1", f"Host: {host}"]
        for name, value in self.headers():
            if name.lower() == "authorization":
                value = "bearer <redacted>"
            lines.append(f"{name}: {value}")
        return "\n".join(lines) + "\n\n" + BODY


def mode_by_key(key: str) -> GameMode:
    for mode in MODES:
        if mode.key == key:
            return mode
    known = ", ".join(mode.key for mode in MODES)
    raise ToolError(f"unknown mode '{key}'. Choose one of: {known}.")


def team_by_key(key: str) -> str:
    if key not in TEAM_SIZE:
        raise ToolError(f"unknown team '{key}'. Choose solo, duo or squad.")
    return key


def resolve(mode_key: str | None, team_key: str | None, island: str | None) -> tuple[str, str, str]:
    """Return (link code, mode name, team name or empty), or refuse.

    An island code is passed through as it was given, with no table lookup.
    """
    if island:
        if mode_key or team_key:
            raise ToolError("--island cannot be used with --mode or --team. Give one or the other.")
        code = island.strip()
        if not code:
            raise ToolError("--island needs a code.")
        return code, "island", ""
    if not mode_key:
        raise ToolError("give --mode, or --island CODE. Nothing was sent.")
    mode = mode_by_key(mode_key)
    team = team_by_key(team_key or "solo")
    if team not in mode.codes:
        raise ToolError(f"{mode.name} does not offer {team}. Nothing was sent.")
    return mode.codes[team], mode.name, team


def check_team(team: str, max_team_size: int, mode_name: str) -> None:
    """Refuse a team the mode does not offer, by the live maximum team size."""
    if not team:
        return
    if isinstance(max_team_size, bool) or not isinstance(max_team_size, int) or max_team_size < 1:
        raise ToolError(
            f"the links service did not report a valid maximum team size for {mode_name}. Nothing was sent."
        )
    size = TEAM_SIZE[team]
    if size > max_team_size:
        raise ToolError(
            f"{mode_name} offers teams up to {max_team_size}, and {team} needs {size}. Nothing was sent."
        )


def _valid_max_team_size(value: object) -> int | None:
    if isinstance(value, bool) or not isinstance(value, int) or value < 1:
        return None
    return value


def max_team_size_from(info: object) -> int | None:
    """Read matchmakingV2.maxTeamSize from a links record, at either level."""
    if not isinstance(info, dict):
        return None
    for name in ("matchmakingV2", "matchmaking"):
        for container in (info.get(name), _nested(info, "metadata", name)):
            if isinstance(container, dict):
                value = _valid_max_team_size(container.get("maxTeamSize"))
                if value is not None:
                    return value
    return _valid_max_team_size(info.get("maxTeamSize"))


def _nested(info: dict, first: str, second: str) -> object:
    middle = info.get(first)
    if isinstance(middle, dict):
        return middle.get(second)
    return None


def read_list() -> None:
    for mode in MODES:
        teams = ", ".join(f"{team} {TEAM_SIZE[team]}" for team in mode.codes)
        print(f"{mode.key:<11} {mode.name:<15} {teams}")
        for team in mode.codes:
            print(f"{'':<11} {team:<7} {mode.codes[team]}")
    print(f"{'island':<11} any live link code, passed through as given")


def load_token(path: Path | str) -> str:
    file = Path(path)
    try:
        data = json.loads(file.read_text(encoding="utf-8"))
    except OSError as error:
        raise ToolError(f"cannot read the session file {file}: {error}") from error
    except ValueError as error:
        raise ToolError(f"the session file {file} is not JSON: {error}") from error
    if not isinstance(data, dict):
        raise ToolError(f"the session file {file} is not a JSON object.")
    for key in ("access_token", "accessToken", "token"):
        value = data.get(key)
        if isinstance(value, str) and value.strip():
            return value
    raise ToolError(f"the session file {file} has no access token.")


def session_path(given: str | None) -> Path:
    if given:
        return Path(given)
    return Path(os.environ.get(SESSION_ENV) or DEFAULT_SESSION)


def fetch_max_team_size(
    code: str,
    token: str,
    opener: Callable[..., object] = urllib.request.urlopen,
) -> int:
    """Read the live maximum team size for a link code. A missing value is refused."""
    url = LINKS_HOST + LINK_PATH.format(code=urllib.parse.quote(code, safe=""))
    request = urllib.request.Request(
        url,
        headers={
            "Authorization": f"bearer {token}",
            "Accept": "application/json",
            "User-Agent": USER_AGENT,
        },
        method="GET",
    )
    try:
        with opener(request, timeout=TIMEOUT_SECONDS) as response:
            payload = response.read().decode("utf-8", "replace")
    except urllib.error.HTTPError as error:
        raise ToolError(
            f"the links service refused the link '{code}' (HTTP {error.code}). Nothing was sent."
        ) from error
    except urllib.error.URLError as error:
        raise ToolError(f"cannot reach the links service: {error.reason}. Nothing was sent.") from error
    except TimeoutError as error:
        raise ToolError(f"the links service did not answer in time: {error}. Nothing was sent.") from error
    except (OSError, http.client.HTTPException) as error:
        raise ToolError(f"cannot reach the links service: {error}. Nothing was sent.") from error
    try:
        info = json.loads(payload)
    except ValueError as error:
        raise ToolError(f"the links service reply for '{code}' is not JSON. Nothing was sent.") from error
    value = max_team_size_from(info)
    if value is None:
        raise ToolError(
            f"the links service did not report matchmakingV2.maxTeamSize for '{code}', "
            "so the team size cannot be checked. Nothing was sent."
        )
    return value


def send(
    request: LaunchRequest,
    opener: Callable[..., object] = urllib.request.urlopen,
) -> tuple[int, str]:
    """Send the request once and return (status, body)."""
    message = urllib.request.Request(
        request.url,
        data=BODY.encode("utf-8"),
        headers=dict(request.headers()),
        method="POST",
    )
    try:
        with opener(message, timeout=TIMEOUT_SECONDS) as response:
            return response.status, response.read().decode("utf-8", "replace")
    except urllib.error.HTTPError as error:
        try:
            return error.code, error.read().decode("utf-8", "replace")
        except (OSError, http.client.HTTPException) as read_error:
            raise ToolError(
                f"cannot reach the content service: {read_error}. Nothing was sent."
            ) from None
    except urllib.error.URLError as error:
        raise ToolError(f"cannot reach the content service: {error.reason}. Nothing was sent.") from error
    except TimeoutError as error:
        raise ToolError(f"the content service did not answer in time: {error}. Nothing was sent.") from error
    except (OSError, http.client.HTTPException) as error:
        raise ToolError(f"cannot reach the content service: {error}. Nothing was sent.") from error


def reply_state(body: str) -> str | None:
    """The status word in a launch reply, or None when it is not a status."""
    try:
        reply = json.loads(body)
    except ValueError:
        return None
    if not isinstance(reply, dict):
        return None
    state = reply.get("status")
    return state if isinstance(state, str) and state else None


def succeeded(status: int, body: str) -> bool:
    """True only when the launch reply names a status that means the switch was taken."""
    return status == 200 and reply_state(body) in ("notified", "queued")


def spoken(status: int, body: str) -> str:
    """One line the player can understand, also used by the app."""
    state = reply_state(body)
    if status == 200 and state == "notified":
        return "Epic told the game to switch. The lobby should change now."
    if status == 200 and state == "queued":
        return "Epic saved the switch. The game will use it the next time it starts."
    if state:
        return f"Epic answered {status} with status '{state}'. The mode did not change."
    return f"Epic answered {status}. The mode did not change."


def run(args: argparse.Namespace) -> int:
    code, mode_name, team = resolve(args.mode, args.team, args.island)
    token = load_token(session_path(args.session))
    request = LaunchRequest(code, token)

    if args.dry:
        print(f"mode: {mode_name}" + (f"  team: {team}" if team else ""))
        print(f"link code: {code}")
        print("would send, byte for byte:")
        print()
        print(request.render_for_dry_run())
        print()
        print("dry run: nothing was sent.")
        return 0

    if team:
        maximum = fetch_max_team_size(code, token)
        check_team(team, maximum, mode_name)
        print(f"link code: {code}  maximum team size: {maximum}")
    else:
        # An island code has no team size to check, so the links lookup is skipped.
        print(f"link code: {code}")
    status, body = send(request)
    print(f"HTTP {status}")
    print(body.strip() or "(empty reply)")
    print(spoken(status, body))
    return 0 if succeeded(status, body) else 1


def build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(
        description="Send one launch link so the open Fortnite client switches mode.",
    )
    parser.add_argument("--mode", choices=[mode.key for mode in MODES], help="game mode")
    parser.add_argument("--team", choices=sorted(TEAM_SIZE), help="team size (default: solo)")
    parser.add_argument("--island", help="any live link code, passed through as given")
    parser.add_argument("--session", help=f"session file (default: ${SESSION_ENV} or {DEFAULT_SESSION})")
    parser.add_argument("--dry", action="store_true", help="print the request, send nothing")
    parser.add_argument("--list", action="store_true", help="print the mode table and stop")
    return parser


def main(argv: Iterable[str] | None = None) -> int:
    args = build_parser().parse_args(list(argv) if argv is not None else None)
    if args.list:
        read_list()
        return 0
    try:
        return run(args)
    except ToolError as error:
        print(f"refused: {error}", file=sys.stderr)
        return 2


if __name__ == "__main__":
    sys.exit(main())
