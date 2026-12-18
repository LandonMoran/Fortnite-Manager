"""The two launch routes, and the checks around them.

``push`` changes the link Fortnite opens. It is the only write in this tool,
and it sends one code that the Links service has just confirmed.
"""

from __future__ import annotations

import json
import os
import time

from . import auth, net, routes
from .errors import ModeLaunchError
from .session import Session, load_session, save_session, session_file

STATUS_QUEUED = "queued"
STATUS_NOTIFIED = "notified"
STATUS_UNKNOWN = "unknown"


def hosts_from_env() -> dict:
    """The host list, unless ``MODE_LAUNCH_HOSTS`` points somewhere else."""
    hosts = dict(routes.DEFAULT_HOSTS)
    raw = os.environ.get("MODE_LAUNCH_HOSTS", "").strip()
    if not raw:
        return hosts
    try:
        override = json.loads(raw)
    except ValueError:
        raise ModeLaunchError("MODE_LAUNCH_HOSTS is not valid JSON.") from None
    if not isinstance(override, dict):
        raise ModeLaunchError("MODE_LAUNCH_HOSTS must be a JSON object.")
    for key, value in override.items():
        if key in hosts and isinstance(value, str) and value.startswith(("http://", "https://")):
            hosts[key] = value.rstrip("/")
    return hosts


def link_type(reply) -> str:
    """The link type from a Links reply, whatever Epic calls the field today."""
    if not isinstance(reply, dict):
        return ""
    for key in ("linkType", "type", "linkTypeName", "link_type"):
        value = reply.get(key)
        if isinstance(value, str) and value.strip():
            return value.strip()
    return ""


def record_code(reply) -> str:
    """The link code from a launch record, or an empty string."""
    if not isinstance(reply, dict):
        return ""
    for source in (reply, reply.get("data"), reply.get("launchData")):
        if isinstance(source, dict):
            code = source.get("linkCode")
            if isinstance(code, str) and code.strip():
                return code.strip()
    return ""


class Launcher:
    """Reads the launch record, and pushes one checked link code."""

    def __init__(self, session_path=None, hosts=None, clock=time.time,
                 auth_client=None, allow_damaged_session: bool = False) -> None:
        self.path = session_path or session_file()
        try:
            self.session = load_session(self.path)
        except ModeLaunchError:
            # `login --code` must still replace a damaged session file.
            if not allow_damaged_session:
                raise
            self.session = Session()
        self.hosts = hosts or hosts_from_env()
        self.clock = clock
        # The token endpoint follows the same host map, so a test server answers it.
        self.auth = auth_client or auth.Auth(
            clock=clock, token_url=f"{self.hosts['account']}/account/api/oauth/token")

    # -- the session ----------------------------------------------------
    def has_session(self) -> bool:
        return bool(self.session.refresh_token or self.session.access_token)

    def sign_in(self, code: str) -> Session:
        self.session = self.auth.login_with_code(code)
        save_session(self.session, self.path)
        return self.session

    def _token(self, force: bool = False) -> str:
        if force or not self.session.usable(self.clock()):
            self.session = self.auth.refresh(self.session)
            save_session(self.session, self.path)
        return self.session.access_token

    def call(self, url: str, *, method: str = "GET", json_body: dict | None = None):
        """One authorised call, with the one 401 retry. Used by ``mode live``."""
        return self._call(url, method=method, json_body=json_body)

    def _call(self, url: str, *, method: str = "GET", json_body: dict | None = None):
        """One call. A 401 gets one refresh and one retry, and nothing else."""
        token = self._token()
        try:
            return net.request_json(url, method=method, json_body=json_body,
                                    headers={"Authorization": f"bearer {token}"})
        except ModeLaunchError as err:
            if err.status != 401:
                raise
        token = self._token(force=True)
        return net.request_json(url, method=method, json_body=json_body,
                                headers={"Authorization": f"bearer {token}"})

    # -- the checks -----------------------------------------------------
    def check_link(self, code: str) -> str:
        """Ask the Links service about a code. Returns its link type."""
        reply = self._call(routes.mnemonic(self.hosts, code))
        kind = link_type(reply)
        if not kind:
            raise ModeLaunchError(f"The Links service knows {code}, "
                                  "but did not say what kind of link it is.")
        if kind not in routes.ALLOWED_LINK_TYPES:
            raise ModeLaunchError(
                f"The code {code} is a {kind}, and this tool only sets "
                f"{' or '.join(routes.ALLOWED_LINK_TYPES)}.")
        return kind

    # -- the one write --------------------------------------------------
    def push(self, code: str) -> str:
        """Push one launch link. Returns ``queued``, ``notified`` or ``unknown``."""
        reply = self._call(routes.launch_link(self.hosts, code), method="POST", json_body={})
        status = reply.get("status") if isinstance(reply, dict) else ""
        if status == STATUS_QUEUED:
            return STATUS_QUEUED
        if status == STATUS_NOTIFIED:
            return STATUS_NOTIFIED
        return STATUS_UNKNOWN

    def record(self) -> str:
        """The link code in the launch record, or an empty string."""
        return record_code(self._call(routes.launch_data(self.hosts)))

    # -- the two full actions -------------------------------------------
    def set_mode(self, mode) -> dict:
        """Check the code, push it, and read the record back."""
        try:
            kind = self.check_link(mode.code)
        except ModeLaunchError as err:
            raise ModeLaunchError(f"{err} Nothing was set.", status=err.status) from None
        status = self.push(mode.code)
        try:
            saved = self.record()
        except ModeLaunchError as err:
            # The push already went out, so the link may be set on Epic's side.
            return {"mode": mode, "link_type": kind, "status": status,
                    "saved": None, "read_failed": str(err)}
        return {"mode": mode, "link_type": kind, "status": status, "saved": saved}

    def clear(self) -> dict:
        """Push plain Battle Royale and read the record back."""
        status = self.push(routes.PLAIN_BATTLE_ROYALE)
        try:
            saved = self.record()
        except ModeLaunchError as err:
            return {"status": status, "saved": None, "read_failed": str(err)}
        return {"status": status, "saved": saved}
