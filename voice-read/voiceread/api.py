"""The five read commands. Nothing here can change anything on Epic's side."""

from __future__ import annotations

import json
import os
import time
from datetime import datetime, timezone
from urllib.parse import quote

from . import auth, net, parse, routes
from .errors import VoiceReadError
from .session import Session, load_session, save_session, session_file


def hosts_from_env() -> dict:
    """The host list, unless ``VOICE_READ_HOSTS`` points somewhere else."""
    hosts = dict(routes.DEFAULT_HOSTS)
    raw = os.environ.get("VOICE_READ_HOSTS", "").strip()
    if not raw:
        return hosts
    try:
        override = json.loads(raw)
    except ValueError:
        raise VoiceReadError("VOICE_READ_HOSTS is not valid JSON.") from None
    if not isinstance(override, dict):
        raise VoiceReadError("VOICE_READ_HOSTS must be a JSON object.")
    for key, value in override.items():
        if key in hosts and isinstance(value, str) and value.startswith(("http://", "https://")):
            hosts[key] = value.rstrip("/")
    return hosts


class Reader:
    """Reads one thing at a time from Epic, and never writes."""

    def __init__(self, session_path=None, hosts=None, clock=time.time,
                 auth_client=None, allow_damaged_session: bool = False) -> None:
        self.path = session_path or session_file()
        try:
            self.session = load_session(self.path)
        except VoiceReadError:
            # `login --code` must still replace a damaged session file.
            if not allow_damaged_session:
                raise
            self.session = Session()
        self.hosts = hosts or hosts_from_env()
        self.clock = clock
        # The token endpoint follows the same host map, so a test server can answer it.
        self.auth = auth_client or auth.Auth(
            clock=clock, token_url=f"{self.hosts['account']}/account/api/oauth/token")
        self._names: dict[str, str] = {}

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

    def _get(self, url: str):
        """One GET. A 401 gets one refresh and one retry, and nothing else."""
        token = self._token()
        try:
            return net.request_json(url, headers={"Authorization": f"bearer {token}"})
        except VoiceReadError as err:
            if err.status != 401:
                raise
        token = self._token(force=True)
        return net.request_json(url, headers={"Authorization": f"bearer {token}"})

    def account_id(self) -> str:
        if not self.session.account_id:
            raise VoiceReadError("The session has no account ID. Run login again.")
        return self.session.account_id

    def names_for(self, account_ids) -> dict:
        """Display names in one read. A failed lookup only costs the names."""
        wanted = [value for value in dict.fromkeys(account_ids)
                  if value and value not in self._names]
        for start in range(0, len(wanted), 100):
            chunk = wanted[start:start + 100]
            query = "&".join(
                f"accountId={quote(str(value), safe='')}" for value in chunk
            )
            try:
                rows = self._get(f"{routes.accounts(self.hosts)}?{query}")
            except VoiceReadError:
                continue
            if not isinstance(rows, list):
                continue
            for row in rows:
                if isinstance(row, dict) and row.get("id"):
                    self._names[str(row["id"])] = str(
                        row.get("displayName") or row.get("display_name") or "")
        return {value: self._names.get(value) or "a friend" for value in account_ids}

    # -- the five read commands -----------------------------------------
    def friends(self) -> dict:
        data = parse.friends(self._get(routes.friends(self.hosts, self.account_id())))
        names = self.names_for([row["account_id"] for row in data["friends"]])
        for row in data["friends"]:
            row["name"] = names.get(row["account_id"], "a friend")
        return data

    def presence(self) -> dict:
        data = parse.presence(self._get(routes.presence(self.hosts, self.account_id())))
        names = self.names_for([row["account_id"] for row in data["online"]])
        for row in data["online"]:
            row["name"] = names.get(row["account_id"], "a friend")
        return data

    def party(self) -> dict:
        data = parse.party(self._get(routes.party(self.hosts, self.account_id())),
                           me=self.session.account_id)
        names = self.names_for([row["account_id"] for row in data["members"]])
        for row in data["members"]:
            row["name"] = names.get(row["account_id"], "a friend")
        return data

    def shop(self) -> dict:
        now = datetime.fromtimestamp(self.clock(), tz=timezone.utc)
        return parse.shop(self._get(routes.shop(self.hosts)), now=now)

    def live(self) -> dict:
        return parse.live(self._get(routes.live(self.hosts)))
