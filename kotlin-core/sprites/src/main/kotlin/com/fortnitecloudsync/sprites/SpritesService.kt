package com.fortnitecloudsync.sprites

import com.fortnitecloudsync.eosparties.EpicUserAgent
import com.fortnitecloudsync.eosparties.PartyRequest
import com.fortnitecloudsync.eosparties.PartyResponse
import com.fortnitecloudsync.eosparties.PartyTransport

/** One Sprite as the screen says it: a plain name, a level and a mastery. */
data class SpriteFact(
    /** The inventory key. Kept for the tests, never drawn and never said. */
    val key: String,
    val name: String,
    val level: Int?,
    val mastered: Boolean?
) {
    val sentence: String get() = SpritesText.sprite(name, level, mastered)
}

/** Everything one Sprites read gives the screen. */
data class SpriteReading(
    val sprites: List<SpriteFact>,
    val dust: Int?,
    /** The plain name of his starter Sprite, when the module metadata named one. */
    val starter: String?
) {
    val dustLine: String? get() = dust?.let { SpritesText.dust(it) }
    val starterLine: String? get() = starter?.let { SpritesText.starter(it) }
}

/**
 * The one Sprites read: an EOS token, the Sprite module of his inventory, and the
 * free catalogue for the plain names.
 *
 * It is read only. Nothing here claims, extracts, equips or buys anything, and
 * every call is a GET except the one POST that mints the token.
 *
 * The inventory is read once per read; the catalogue and the token are kept for
 * the session, because the catalogue is 1.4 MB and never changes within a day.
 */
class SpritesService(
    private val transport: PartyTransport,
    private val userAgent: String = EpicUserAgent.VALUE,
    private val nowSeconds: () -> Long = { System.currentTimeMillis() / 1_000L }
) {

    private val token = SpriteToken(
        transport = transport,
        nowSeconds = nowSeconds,
        userAgent = userAgent
    )

    private var catalog: SpriteCatalog? = null

    /** Throw the cached token away, so the next read mints a fresh one. */
    fun forgetToken() = token.clear()

    fun read(epicAccessToken: String?, accountId: String?): SpriteReading {
        if (epicAccessToken.isNullOrBlank() || accountId.isNullOrBlank()) {
            throw SpriteException(null, SpritesText.NOT_SIGNED_IN)
        }
        val bearer = token.valid(epicAccessToken)
        val inventory = readInventory(accountId, bearer)
        val names = catalogue()
        val sprites = inventory.sprites.map { owned ->
            val name = names?.name(owned.key) ?: SpriteKey.plain(owned.key)
            SpriteFact(
                key = owned.key,
                name = name,
                level = owned.xp?.let { SpriteLevels.level(it) },
                mastered = owned.mastered
            )
        }
        val starter = inventory.starterKey?.let { key ->
            names?.name(key) ?: SpriteKey.plain(key)
        }
        return SpriteReading(sprites = sprites, dust = inventory.dust, starter = starter)
    }

    /**
     * The Sprite module, read once. The app's own agent goes first. A Cloudflare
     * refusal of that agent is retried once with the game's own agent; any other
     * refusal, and a second refusal, is one failure sentence and never an empty
     * collection.
     */
    private fun readInventory(accountId: String, bearer: String): SpriteInventory {
        var response = send(SpriteCall.inventoryRequest(accountId, bearer, userAgent))
        if (SpriteCall.isAgentRefusal(response.status, response.body)) {
            response = send(SpriteCall.inventoryRequest(accountId, bearer, SpriteCall.GAME_USER_AGENT))
        }
        if (!response.isSuccess) throw SpriteException(response.status, SpritesText.FAILED)
        return SpriteInventoryParser.parse(response.body)
            ?: throw SpriteException(response.status, SpritesText.FAILED)
    }

    /** The catalogue, once per session. A refusal answers null, and names fall back. */
    private fun catalogue(): SpriteCatalog? {
        catalog?.let { return it }
        val response = try {
            transport.send(SpriteCatalog.request(userAgent))
        } catch (e: Exception) {
            return null
        }
        if (!response.isSuccess) return null
        return SpriteCatalog.parse(response.body)?.also { catalog = it }
    }

    private fun send(request: PartyRequest): PartyResponse = try {
        transport.send(request)
    } catch (e: Exception) {
        throw SpriteException(null, SpritesText.FAILED)
    }
}
