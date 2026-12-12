package com.fortnitecloudsync.data.token

import com.fortnitecloudsync.data.EpicRequest
import java.net.URLEncoder
import java.util.Base64

/**
 * The two device-key requests, proved live on 2026-12-12.
 *
 * * create: `POST /account/public/account/{accountId}/deviceAuth` with the login
 *   token as a bearer, and `{}` as the body. Epic answers with `deviceId`,
 *   `accountId` and `secret`.
 * * renew: `POST /account/api/oauth/token` with `grant_type=device_auth` and the
 *   three values, as one form body.
 *
 * The renew request uses the **Android game client** credentials. Epic refuses
 * that grant for the PC client with 400 `unauthorized_client`, so the Android id
 * is used for this step only. Every other call keeps the client it uses today.
 */
internal object DeviceAuthRequests {

    const val ANDROID_CLIENT_ID = "3f69e56c7649492c8cc29f1af08a8a12"
    const val ANDROID_CLIENT_SECRET = "b51ee9cb12234f50a69efa67ef53812e"

    private const val DEVICE_PATH = "/account/public/account/"
    private const val DEVICE_TAIL = "/deviceAuth"

    fun createUrl(accountId: String): String =
        SessionKeeper.ACCOUNT_HOST + DEVICE_PATH + accountId + DEVICE_TAIL

    /** Make the one device key for this phone. Needs a fresh login token. */
    fun create(accountId: String, loginToken: String): EpicRequest = EpicRequest(
        method = "POST",
        url = createUrl(accountId),
        headers = listOf(
            "Authorization" to "bearer $loginToken",
            "Content-Type" to "application/json"
        ),
        body = "{}"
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

    /** A form body, written the way `urllib.parse.urlencode` writes one. */
    fun form(pairs: List<Pair<String, String>>): String =
        pairs.joinToString("&") { (name, value) ->
            name + "=" + URLEncoder.encode(value, "UTF-8")
        }
}
