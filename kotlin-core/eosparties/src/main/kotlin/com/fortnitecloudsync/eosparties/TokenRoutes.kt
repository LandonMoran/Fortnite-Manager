package com.fortnitecloudsync.eosparties

/**
 * Which Epic token route each service takes. This is the one place that says it,
 * so a route cannot be swapped by accident again.
 *
 * **Party, chat and friends** take [PARTY_PATH]: `/epic/oauth/v2/token`, with
 * `grant_type=exchange_code` (or `refresh_token`), the deployment id, the four
 * scopes, and Basic of the PC game client. Proved live on his account
 * (2026-12-14): `GET /epic/party/internal/v2/users/<acct>` answers 200 with this
 * token.
 *
 * **Locker, shop, sprites and the discovery access token** take [EOS_PATH]:
 * `/auth/v1/oauth/token`, with `grant_type=external_auth`. Proved live on his
 * account (2026-12-14): the locker answers 200 with this token.
 *
 * The two are not interchangeable. The party service refuses the [EOS_PATH]
 * token with `401 errors.com.epicgames.unauthorized` "not authenticated". The
 * [PARTY_PATH] token is not used for the locker, the shop, the sprites or the
 * discovery access token.
 */
object TokenRoutes {

    const val EAS_BASE_URL = "https://api.epicgames.dev"
    const val ACCOUNT_BASE_URL = "https://account-public-service-prod03.ol.epicgames.com"

    /** Party, chat, friends. The PC game client signs it. Never [EOS_PATH]. */
    const val PARTY_PATH = "/epic/oauth/v2/token"

    /** Locker, shop, sprites, discovery access token. Never [PARTY_PATH]. */
    const val EOS_PATH = "/auth/v1/oauth/token"

    /** The one-time code the party token starts from. */
    const val EXCHANGE_PATH = "/account/api/oauth/exchange"

    /** The party token address. */
    const val PARTY_TOKEN_URL = EAS_BASE_URL + PARTY_PATH

    /** The locker, shop, sprites and discovery token address. */
    const val EOS_TOKEN_URL = EAS_BASE_URL + EOS_PATH

    /** The exchange code address. */
    const val EXCHANGE_CODE_URL = ACCOUNT_BASE_URL + EXCHANGE_PATH

    /**
     * The game-facing party service, proved live on 2026-12-15: the same
     * account's real Xbox party (updated seconds ago, with the member's
     * matchmaking record and fill) is here under the singular `/user/{me}`,
     * while the internal v2 service answered a stale record with no meta.
     * It takes the Epic `eg1` token, never the EAS token.
     */
    const val LEGACY_PARTY_BASE_URL =
        "https://party-service-prod.ol.epicgames.com/party/api/v1/Fortnite"
}
