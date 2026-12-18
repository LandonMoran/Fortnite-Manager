"""The command line for the voice-read helper."""

from __future__ import annotations

import argparse
import json
import sys

from . import auth, speak
from .api import Reader
from .errors import VoiceReadError, redact

_HELP = {
    "friends": "say how many friends you have and who your favourites are",
    "presence": "say who is online now and what each friend is doing",
    "party": "say who is in your party and who is ready",
    "shop": "say how many item shop offers there are and when it refreshes",
    "live": "say what is live right now",
    "brief": "say the party, the friends online and what is live, in that order",
}


def build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(
        prog="voice-read",
        description="Read-only spoken helpers for Fortnite. It never changes anything.")
    sub = parser.add_subparsers(dest="command", required=True)
    login = sub.add_parser("login", help="sign in with an Epic code and save the session")
    login.add_argument("--code", help="the code Epic shows after sign-in")
    for name in ("friends", "presence", "party", "shop", "live", "brief"):
        command = sub.add_parser(name, help=_HELP[name])
        command.add_argument("--json", action="store_true",
                             help="print structured JSON as well as the sentence")
    return parser


def main(argv=None) -> int:
    args = build_parser().parse_args(argv)
    try:
        if args.command == "login":
            return _login(args)
        return _read(args)
    except VoiceReadError as err:
        print(redact(err), file=sys.stderr)
        return 1


def _login(args) -> int:
    if not args.code:
        print("Open this address in a browser and sign in to Epic.")
        print(auth.sign_in_url())
        print("Then copy the code and run this command: "
              "python3 -m voiceread.main login --code CODE.")
        return 2
    session = Reader(allow_damaged_session=True).sign_in(args.code)
    print(f"Signed in as {session.describe()}. The session file is saved and private.")
    return 0


def _read(args) -> int:
    reader = Reader()
    if not reader.has_session():
        print("There is no session yet. Run: python3 -m voiceread.main login", file=sys.stderr)
        return 2
    if args.command == "brief":
        party_data = reader.party()
        presence_data = reader.presence()
        live_data = reader.live()
        lines = speak.brief(party_data, presence_data, live_data)
        if args.json:
            print(json.dumps({"spoken": lines, "party": party_data,
                              "presence": presence_data, "live": live_data},
                             indent=2, sort_keys=True))
        else:
            for line in lines:
                print(line)
        return 0
    data = getattr(reader, args.command)()
    line = speak.build(args.command, data)
    if args.json:
        print(json.dumps({"command": args.command, "spoken": line, "data": data},
                         indent=2, sort_keys=True))
    else:
        print(line)
    return 0
