"""Every route this tool reads, copied from the endpoint catalog.

Catalog: ``endpoint-intelligence/ENDPOINT_CATALOG.md`` on the
``endpoint-intelligence`` branch of this repository. Each URL below is the
catalog route with the account id filled in, and each one is marked
``access | read-only`` in that catalog.

presence: the catalog route is ``/presence/api/v1/_/:accountId/presence`` and
the documented ``circle`` values are ``self`` and ``friends``.

The last-online route is NOT here on purpose: it needs a ``:namespace`` path
parameter that his account data does not contain. The README explains that.
"""

from urllib.parse import quote

TOKEN_URL = "https://account-public-service-prod.ol.epicgames.com/account/api/oauth/token"

DEFAULT_HOSTS = {
    "account": "https://account-public-service-prod.ol.epicgames.com",
    "friends": "https://friends-public-service-prod.ol.epicgames.com",
    "presence": "https://presence-public-service-prod.ol.epicgames.com",
    "party": "https://party-service-prod.ol.epicgames.com",
    "game": "https://fngw-mcp-gc-livefn.ol.epicgames.com",
}


def friends(hosts: dict, account_id: str) -> str:
    """Friends Service - Friends List (read-only)."""
    return f"{hosts['friends']}/friends/api/v1/{quote(account_id, safe='')}/friends"


def presence(hosts: dict, account_id: str) -> str:
    """Presence Service - Get Presence (read-only)."""
    return f"{hosts['presence']}/presence/api/v1/_/{quote(account_id, safe='')}/presence?circle=friends"


def party(hosts: dict, account_id: str) -> str:
    """Party Service - Get Party Info by Account Id (read-only)."""
    return f"{hosts['party']}/party/api/v1/Fortnite/user/{quote(account_id, safe='')}"


def shop(hosts: dict) -> str:
    """FN Service - Storefront (read-only)."""
    return f"{hosts['game']}/fortnite/api/storefront/v2/catalog"


def live(hosts: dict) -> str:
    """FN Service - Calendar (read-only)."""
    return f"{hosts['game']}/fortnite/api/calendar/v1/timeline"


def accounts(hosts: dict) -> str:
    """Account Service - Lookup by Account Ids (read-only, names only)."""
    return f"{hosts['account']}/account/api/public/account"
