package com.fortnitecloudsync.sprites

import com.fortnitecloudsync.eosparties.PartyRequest

// The one inventory read, byte for byte as it was proved live on his account at
// 13:33 on 2026-12-12.
//
//   GET https://gc.svc.live.fngw.ol.epicgames.com
//       /api/magpie/v2/deployment/62a9473a2dca46b29ccf17577fcf42d7
//       /domain/FN1/account/<accountId>/workspace/default/linkMode/live/inventory
//       ?moduleFilters=70329e8f-f377-4a73-90cf-76b7ace87a07%3A*
//       &includeMetadata=true
//   Authorization: Bearer <EOS token>
//   User-Agent: <a real agent, never a library default>
//
// The `User-Agent` is why this read failed before. Cloudflare sits in front of
// the gateway and answers a library default such as `Python-urllib/3.13` with
// `403` and the five plain words `error code: 1010` before Epic ever sees the
// token. So the header is explicit here, and the app's own agent is used first.
// If Cloudflare still refuses it, one second read uses the game's own agent,
// which is the other agent this route was proved with.
object SpriteCall {

    const val INVENTORY_BASE_URL = "https://gc.svc.live.fngw.ol.epicgames.com"
    const val FORTNITE_DEPLOYMENT_ID = "62a9473a2dca46b29ccf17577fcf42d7"

    /** The Sprite module of the Magpie inventory. */
    const val SPRITE_MODULE_ID = "70329e8f-f377-4a73-90cf-76b7ace87a07"

    /** The one count in the Sprite module that is Dust, not a Sprite. */
    const val DUST_KEY = "Currency_ExtractionPoints"

    /** The filter segment, with its percent-encoded colon, exactly as proved. */
    const val MODULE_FILTER = "70329e8f-f377-4a73-90cf-76b7ace87a07%3A*"

    /** The game's own agent. The second agent this route was proved with. */
    const val GAME_USER_AGENT =
        "EOS-SDK/1.16 Fortnite/++Fortnite+Release-44.00 Windows/10.0.19041.1.256.64bit"

    fun inventoryUrl(accountId: String): String =
        INVENTORY_BASE_URL +
            "/api/magpie/v2/deployment/" + FORTNITE_DEPLOYMENT_ID +
            "/domain/FN1/account/" + accountId +
            "/workspace/default/linkMode/live/inventory" +
            "?moduleFilters=" + MODULE_FILTER +
            "&includeMetadata=true"

    /** The one read. [userAgent] is always explicit, so no library default goes out. */
    fun inventoryRequest(accountId: String, bearer: String, userAgent: String): PartyRequest =
        PartyRequest(
            method = "GET",
            url = inventoryUrl(accountId),
            headers = mapOf(
                "Authorization" to "Bearer $bearer",
                "User-Agent" to userAgent
            ),
            body = null
        )

    /**
     * Cloudflare refused the agent before the request reached Epic. The body is
     * the five plain words `error code: 1010`, not JSON, so this answer must be
     * reported as a failure and never as an empty collection.
     */
    fun isAgentRefusal(status: Int, body: String): Boolean =
        status == 403 && body.contains("error code: 1010", ignoreCase = true)
}
