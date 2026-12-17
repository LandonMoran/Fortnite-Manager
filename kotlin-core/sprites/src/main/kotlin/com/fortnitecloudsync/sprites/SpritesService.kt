package com.fortnitecloudsync.sprites

import com.fortnitecloudsync.eosparties.EpicUserAgent
import com.fortnitecloudsync.eosparties.PartyRequest
import com.fortnitecloudsync.eosparties.PartyResponse
import com.fortnitecloudsync.eosparties.PartyTransport
import java.util.concurrent.atomic.AtomicLong

/** One Sprite as the screen says it: a plain name, a level and a mastery. */
data class SpriteFact(
    /** The inventory key. Kept for the tests, never drawn and never said. */
    val key: String,
    val name: String,
    val level: Int?,
    val mastered: Boolean?,
    /** The season the Sprite came from, or null when the catalogue named none. */
    val seasonCode: String? = null,
    /** The season in words, such as `Chapter 7 Season 3`. */
    val seasonLabel: String? = null,
    /** The catalogue's own number, used only to put the newest season first. */
    val dexNumber: Int? = null,
    /**
     * The top level the catalogue's perk data reaches, or null when the reply
     * gave none. The level ceiling is said only when this is not null.
     */
    val levelCap: Int? = null
) {
    val sentence: String get() = SpritesText.sprite(name, level, mastered, levelCap)
}

/** Everything one Sprites read gives the screen. */
data class SpriteReading(
    val sprites: List<SpriteFact>,
    val dust: Int?,
    /** The plain name of his starter Sprite, when the module metadata named one. */
    val starter: String?,
    /** The season code the reply marks as this season's, or null when it marks none. */
    val currentSeasonCode: String? = null,
    /** The words for that season, from the reply. */
    val currentSeasonName: String = "",
    /** How many Sprites the catalogue lists for that season. */
    val seasonTotal: Int? = null,
    /**
     * The level ceiling the catalogue's own perk data gave for his Sprites, or
     * null when it gave none. Null means the screen says the ceiling is not
     * known; it never falls back to a number typed into the app.
     */
    val levelCap: Int? = null,
    /**
     * True when the catalogue answered. A Sprite with no season from a catalogue
     * that never answered is not one Epic dropped; the app simply does not know.
     */
    val catalogueRead: Boolean = false
) {
    val dustLine: String? get() = dust?.let { SpritesText.dust(it) }
    val starterLine: String? get() = starter?.let { SpritesText.starter(it) }
}

/**
 * The one Sprites read: an EOS token, the Sprite module of his inventory, and the
 * free catalogue for the plain names and the seasons.
 *
 * It is read only. Nothing here claims, extracts, equips or buys anything, and
 * every call is a GET except the one POST that mints the token.
 *
 * The inventory is read once per read; the catalogue and the token are kept for
 * the session, because the catalogue is 1.4 MB and never changes within a day.
 * A catalogue that failed is not kept, so the next read tries it again.
 */
class SpritesService(
    private val transport: PartyTransport,
    private val userAgent: String = EpicUserAgent.VALUE,
    private val newNonce: () -> String = { java.util.UUID.randomUUID().toString() }
) {

    private val token = SpriteToken(
        transport = transport,
        newNonce = newNonce,
        userAgent = userAgent
    )

    private var catalog: SpriteCatalog? = null
    private val readGeneration = AtomicLong(0L)

    /** Throw the cached token away, so the next read mints a fresh one. */
    fun forgetToken() {
        readGeneration.incrementAndGet()
        token.clear()
    }

    fun read(
        epicAccessToken: String?,
        accountId: String?,
        isCurrent: () -> Boolean = { true }
    ): SpriteReading {
        if (epicAccessToken.isNullOrBlank() || accountId.isNullOrBlank()) {
            throw SpriteException(null, SpritesText.NOT_SIGNED_IN)
        }
        val readAt = readGeneration.get()
        fun live(): Boolean = readGeneration.get() == readAt && isCurrent()
        if (!live()) throw SpriteException(null, SpritesText.NOT_SIGNED_IN)
        val inventory = readInventory(accountId, epicAccessToken, ::live)
        if (!live()) throw SpriteException(null, SpritesText.NOT_SIGNED_IN)
        val names = catalogue()
        if (!live()) throw SpriteException(null, SpritesText.NOT_SIGNED_IN)
        val currentCode = names?.currentSeasonCode
        val currentName = SpriteSeasons.gameName(currentCode, names?.seasonLabel(currentCode))
        val sprites = inventory.sprites.map { owned ->
            val entry = names?.sprite(owned.key)
            SpriteFact(
                key = owned.key,
                // A blank catalogue name is no name. It must never reach a row,
                // because a row that starts with a comma says nothing at all.
                name = entry?.name?.takeIf { it.isNotBlank() } ?: SpriteKey.plain(owned.key),
                level = owned.xp?.let { SpriteLevels.level(it) },
                mastered = owned.mastered,
                seasonCode = entry?.seasonCode,
                seasonLabel = entry?.seasonLabel,
                dexNumber = entry?.dexNumber,
                levelCap = entry?.levelCap
            )
        }
        val starter = inventory.starterKey?.let { key ->
            names?.name(key)?.takeIf { it.isNotBlank() } ?: SpriteKey.plain(key)
        }
        return SpriteReading(
            sprites = sprites,
            dust = inventory.dust,
            starter = starter,
            currentSeasonCode = currentCode,
            currentSeasonName = currentName,
            seasonTotal = names?.countInSeason(currentCode),
            levelCap = sprites.mapNotNull { it.levelCap }.maxOrNull(),
            catalogueRead = names != null
        )
    }

    /**
     * The Sprite module, read once.
     *
     * The app's own agent goes first. A Cloudflare refusal of that agent is
     * retried once with the game's own agent. A refused token is dropped and
     * minted once more, because a saved EOS token can end before its own expiry.
     * Any other refusal, and a second refusal, is one true sentence and never an
     * empty collection.
     */
    private fun readInventory(
        accountId: String,
        epicAccessToken: String,
        isCurrent: () -> Boolean
    ): SpriteInventory {
        if (!isCurrent()) throw SpriteException(null, SpritesText.NOT_SIGNED_IN)
        var response = read(accountId, token.valid(epicAccessToken, accountId, isCurrent))
        if (response.status == 401) {
            // The saved token is dead. One fresh mint, then one more read.
            if (!isCurrent()) throw SpriteException(null, SpritesText.NOT_SIGNED_IN)
            token.clear()
            if (!isCurrent()) throw SpriteException(null, SpritesText.NOT_SIGNED_IN)
            response = read(accountId, token.valid(epicAccessToken, accountId, isCurrent))
        }
        if (!response.isSuccess) {
            val spoken = if (SpriteCall.isAgentRefusal(response.status, response.body)) {
                // Cloudflare refused the agent, not the token and not the account.
                SpritesText.FAILED
            } else {
                SpritesText.refusedInventory(response.status)
            }
            throw SpriteException(response.status, spoken)
        }
        return SpriteInventoryParser.parse(response.body)
            ?: throw SpriteException(response.status, SpritesText.SERVICE_UNANSWERED)
    }

    /** One inventory read, with the game's own agent when Cloudflare refuses ours. */
    private fun read(accountId: String, bearer: String): PartyResponse {
        val response = send(SpriteCall.inventoryRequest(accountId, bearer, userAgent))
        if (!SpriteCall.isAgentRefusal(response.status, response.body)) return response
        return send(SpriteCall.inventoryRequest(accountId, bearer, SpriteCall.GAME_USER_AGENT))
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
        throw SpriteException(null, SpritesText.SERVICE_UNANSWERED)
    }
}
