package com.fortnitecloudsync.data.token

import com.fortnitecloudsync.data.EpicRequest
import java.net.URLEncoder
import java.util.Base64

/**
 * The two device-key requests and the Android refresh, proved live on 2026-12-12.
 *
 * * create: `POST /account/api/public/account/{accountId}/deviceAuth` with an
 *   **Android client** bearer, and `{}` as the body. Epic answers with `deviceId`,
 *   `accountId` and `secret`. The sign-in token belongs to the PC game client,
 *   which has no permission to create a key (live 2026-12-15: 403
 *   `missing_permission`), so it is first turned into an Android bearer: one
 *   `GET /account/api/oauth/exchange` for a code, then `grant_type=exchange_code`
 *   with the Android client (live 2026-12-15: 200, then create 200).
 * * renew: `POST /account/api/oauth/token` with `grant_type=device_auth` and the
 *   three values, as one form body. `account_id` is required: without it Epic
 *   answers 400 `account_id is required`.
 * * refresh: `POST /account/api/oauth/token` with `grant_type=refresh_token` and
 *   the Android token's own refresh token.
 *
 * All three use the **Android game client** credentials. Epic refuses the
 * device_auth grant for the PC client with 400 `unauthorized_client`, so the
 * Android id is used for this step only. The token that arrives is opaque, so
 * [DeviceKeySession] trades it for the `eg1` token every screen wants.
 */
internal object DeviceAuthRequests {

    const val ANDROID_CLIENT_ID = "3f69e56c7649492c8cc29f1af08a8a12"
    const val ANDROID_CLIENT_SECRET = "b51ee9cb12234f50a69efa67ef53812e"

    private const val DEVICE_PATH = "/account/api/public/account/"
    private const val DEVICE_TAIL = "/deviceAuth"

    fun createUrl(accountId: String): String =
        SessionKeeper.ACCOUNT_HOST + DEVICE_PATH + accountId + DEVICE_TAIL

    /** Make the one device key for this phone. Needs an Android client bearer. */
    fun create(accountId: String, androidToken: String): EpicRequest = EpicRequest(
        method = "POST",
        url = createUrl(accountId),
        headers = listOf(
            "Authorization" to "bearer $androidToken",
            "Content-Type" to "application/json"
        ),
        body = "{}"
    )

    /** One-time code for the sign-in token, traded for an Android client token. */
    fun androidCode(loginToken: String): EpicRequest = LaunchTokenRequests.exchange(loginToken)

    /** Trade the code for an Android client bearer. Proved live 2026-12-15: 200. */
    fun androidMint(code: String): EpicRequest = EpicRequest(
        method = "POST",
        url = SessionKeeper.ACCOUNT_HOST + SessionKeeper.TOKEN_PATH,
        headers = listOf(
            "Authorization" to "basic " + Base64.getEncoder().encodeToString(
                "$ANDROID_CLIENT_ID:$ANDROID_CLIENT_SECRET".toByteArray(Charsets.UTF_8)
            ),
            "Content-Type" to "application/x-www-form-urlencoded"
        ),
        body = form(
            listOf(
                "grant_type" to "exchange_code",
                "exchange_code" to code
            )
        )
    )

    /** Renew with the saved key. The Android client, and no login token. */
    fun renew(deviceId: String, accountId: String, secret: String): EpicRequest = EpicRequest(
        method = "POST",
        url = SessionKeeper.ACCOUNT_HOST + SessionKeeper.TOKEN_PATH,
        headers = listOf(
            "Authorization" to "basic " + Base64.getEncoder().encodeToString(
                "$ANDROID_CLIENT_ID:$ANDROID_CLIENT_SECRET".toByteArray(Charsets.UTF_8)
            ),
            "Content-Type" to "application/x-www-form-urlencoded"
        ),
        body = form(
            listOf(
                "grant_type" to "device_auth",
                "device_id" to deviceId,
                "account_id" to accountId,
                "secret" to secret
            )
        )
    )

    /**
     * Refresh the bearer the key minted, with its own refresh token.
     *
     * A refresh token belongs to the client that minted it, so this one is sent
     * with the Android client and never with the PC client.
     */
    fun refreshAndroid(refreshToken: String): EpicRequest = EpicRequest(
        method = "POST",
        url = SessionKeeper.ACCOUNT_HOST + SessionKeeper.TOKEN_PATH,
        headers = listOf(
            "Authorization" to "basic " + Base64.getEncoder().encodeToString(
                "$ANDROID_CLIENT_ID:$ANDROID_CLIENT_SECRET".toByteArray(Charsets.UTF_8)
            ),
            "Content-Type" to "application/x-www-form-urlencoded"
        ),
        body = form(
            listOf(
                "grant_type" to "refresh_token",
                "refresh_token" to refreshToken
            )
        )
    )

    /** A form body, written the way `urllib.parse.urlencode` writes one. */
    fun form(pairs: List<Pair<String, String>>): String =
        pairs.joinToString("&") { (name, value) ->
            name + "=" + URLEncoder.encode(value, "UTF-8")
        }
}
