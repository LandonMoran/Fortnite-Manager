"""The command line for the spoken mode control."""

from __future__ import annotations

import argparse
import sys

from . import auth, modes, speak
from .errors import ModeLaunchError, redact
from .launch import Launcher
from .live import run_live

_HELP = {
    "list": "say every mode it can set",
    "set": "set the mode Fortnite opens next",
    "live": "change the lobby now; solo party only",
    "status": "say the mode that is set",
    "clear": "go back to plain Battle Royale",
}

_LOGIN_HINT = "There is no session yet. Run: python3 -m modelaunch.main login"


def build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(
        prog="mode",
        description="Spoken Fortnite mode control. It sets the mode Fortnite opens next.")
    sub = parser.add_subparsers(dest="command", required=True)
    login = sub.add_parser("login", help="sign in with an Epic code and save the session")
    login.add_argument("--code", help="the code Epic shows after sign-in")
    sub.add_parser("list", help=_HELP["list"])
    choose = sub.add_parser("set", help=_HELP["set"])
    choose.add_argument("name", nargs="+", help="a mode name from mode list")
    now = sub.add_parser("live", help=_HELP["live"])
    now.add_argument("name", nargs="+", help="a mode name from mode list")
    sub.add_parser("status", help=_HELP["status"])
    sub.add_parser("clear", help=_HELP["clear"])
    return parser


def main(argv=None) -> int:
    arguments = list(sys.argv[1:] if argv is None else argv)
    # Both `mode list` and `python3 -m modelaunch.main list` work.
    if arguments and arguments[0] == "mode":
        arguments = arguments[1:]
    args = build_parser().parse_args(arguments)
    try:
        if args.command == "login":
            return _login(args)
        if args.command == "list":
            return _list()
        if args.command == "set":
            return _set(" ".join(args.name))
        if args.command == "live":
            return _live(" ".join(args.name))
        if args.command == "status":
            return _status()
        return _clear()
    except ModeLaunchError as err:
        print(redact(err), file=sys.stderr)
        return 1


def _login(args) -> int:
    if not args.code:
        print("Open this address in a browser and sign in to Epic.")
        print(auth.sign_in_url())
        print("Then copy the code and run this command: "
              "python3 -m modelaunch.main login --code CODE.")
        return 2
    session = Launcher(allow_damaged_session=True).sign_in(args.code)
    print(f"Signed in as {session.describe()}. The session file is saved and private.")
    return 0


def _list() -> int:
    # The mode list is local, so this works with no sign-in and no network.
    for line in speak.list_lines(modes.load()):
        print(line)
    return 0


def _set(name: str) -> int:
    table = modes.load()
    mode = modes.resolve(name, table)
    launcher = Launcher()
    if not launcher.has_session():
        print(_LOGIN_HINT, file=sys.stderr)
        return 2
    done = launcher.set_mode(mode)
    if done.get("read_failed") or not done.get("saved"):
        print(speak.readback_failed_sentence(done["mode"].name))
        return 1
    print(speak.set_sentence(done["mode"], done["status"], done["saved"]))
    return 0


def _live(name: str) -> int:
    """Change the lobby now. Refusals and failures are spoken sentences."""
    table = modes.load()
    mode = modes.resolve(name, table)
    launcher = Launcher()
    if not launcher.has_session():
        print(_LOGIN_HINT, file=sys.stderr)
        return 2
    try:
        done = run_live(launcher, mode)
    except ModeLaunchError:
        # Never leave a live failure with no spoken sentence on stdout.
        print(speak.live_failure_sentence())
        return 1
    print(done.spoken)
    if not done.ok and done.log_path:
        print(f"The race log is at {done.log_path}.", file=sys.stderr)
    return done.exit_code


def _status() -> int:
    launcher = Launcher()
    if not launcher.has_session():
        print(_LOGIN_HINT, file=sys.stderr)
        return 2
    code = launcher.record()
    print(speak.status_sentence(code, modes.load()))
    return 0


def _clear() -> int:
    launcher = Launcher()
    if not launcher.has_session():
        print(_LOGIN_HINT, file=sys.stderr)
        return 2
    done = launcher.clear()
    if done.get("read_failed") or not done.get("saved"):
        print(speak.readback_failed_sentence("plain Battle Royale"))
        return 1
    print(speak.clear_sentence(done["status"], done["saved"]))
    return 0
