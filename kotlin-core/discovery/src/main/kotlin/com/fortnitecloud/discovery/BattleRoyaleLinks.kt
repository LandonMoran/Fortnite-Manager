package com.fortnitecloud.discovery

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.net.URLEncoder

/**
 * One Battle Royale playlist link, as Epic's links service sends it.
 *
 * `GET /links/api/fn/mnemonic/{experience}/related` answers with the whole family
 * of one experience. Each playlist carries `linkType` `BR:Playlist`, a `mnemonic`
 * (the app sends this when he picks it), `metadata.title` (the name he hears) and
 * `metadata.product_tag` (which mode and which team size the playlist is).
 *
 * The app holds no playlist list of its own: a playlist that a live reply does
 * not carry is not in the mode list.
 */
data class BrPlaylist(
    val mnemonic: String,
    val title: String,
    val productTag: String,
    val parentExperience: String = "",
    val linkState: String = ""
) {

    /** The mode the playlist belongs to: Build, or Zero Build. */
    val modeKey: String
        get() = if (productTag.contains(NO_BUILD, ignoreCase = true)) ZERO_BUILD else BUILD

    /** The team size from the tag's last word: `solo`, `duo`, `trio`, `squad`. */
    val teamKey: String?
        get() = when (productTag.substringAfterLast('.').lowercase()) {
            "solo" -> "solo"
            "duo", "duos" -> "duo"
            "trio", "trios" -> "trio"
            "squad", "squads" -> "squad"
            else -> null
        }

    /** The name the links reply gave this playlist, trimmed. */
    val name: String
        get() = title.trim()

    companion object {
        const val BUILD = "BUILD"
        const val ZERO_BUILD = "ZERO_BUILD"

        /** The one word in a product tag that makes a playlist Zero Build. */
        private const val NO_BUILD = "NoBuild"
    }
}

/** One links call that did not carry a playable playlist. */
data class BrCall(val experience: String, val status: Int)

/**
 * The answer of the Battle Royale links reads.
 *
 * [playlists] is every playlist the live calls sent, in his order. [answered]
 * names the experiences that carried at least one playlist. [notes] is one
 * sentence per experience that did not answer, so a wrong list always says what
 * came back. [failure] is the first call that failed, for the sentence said when
 * no experience answers at all.
 */
data class BrRead(
    val playlists: List<BrPlaylist>,
    val answered: List<String>,
    val notes: List<String>,
    val failure: BrCall? = null
) {

    /** True when no live call sent one playlist. */
    val isEmpty: Boolean get() = playlists.isEmpty()
}

/**
 * The Battle Royale family, read from Epic's links service.
 *
 * This call takes no game version: `GET
 * /links/api/fn/mnemonic/{experience}/related` answers with the whole family of
 * one experience (proved live on 2026-12-15: `experience_br` answers 200 with
 * 54,647 bytes holding the Battle Royale playlists). Every experience is read
 * the same way, and only the ones that answer are in the mode list.
 *
 * A 401 is thrown as [DiscoveryHttpException], so the one repair path renews the
 * sign-in and reads again. A 200 with no playlist is said in one sentence that
 * names the call and the status; it is never drawn as an empty mode list.
 */
object BattleRoyaleLinks {

    const val LINKS_HOST = "https://links-public-service-live.ol.epicgames.com"

    /** The one link type that is a Battle Royale playlist. */
    const val PLAYLIST_TYPE = "BR:Playlist"

    /**
     * The experiences tried, in order. Battle Royale is first, so the list starts
     * with it. Only the experiences that answer join the list.
     */
    val EXPERIENCES: List<String> = listOf(
        "experience_br",
        "experience_reload",
        "experience_blastberry",
        "experience_nobuildbr",
        "experience_habanero"
    )

    /** One experience's playlist family, in the exact shape the live call proved. */
    fun relatedRequest(experience: String, token: String): DiscoveryRequest = DiscoveryRequest(
        method = "GET",
        url = "$LINKS_HOST/links/api/fn/mnemonic/${encode(experience)}/related",
        headers = listOf("Authorization" to "bearer $token"),
        body = ""
    )

    /**
     * Every experience read, one after another, and the playlists placed in his
     * order: Battle Royale first, then Build, then Zero Build, then the team size
     * inside each one.
     */
    fun read(
        transport: DiscoveryTransport,
        token: String,
        experiences: List<String> = EXPERIENCES
    ): BrRead {
        val held = LinkedHashMap<String, BrPlaylist>()
        val answered = mutableListOf<String>()
        val notes = mutableListOf<String>()
        var failure: BrCall? = null

        for (experience in experiences) {
            val request = relatedRequest(experience, token)
            val response = runCatching { transport.send(request) }.getOrNull()
            if (response == null) {
                failure = failure ?: BrCall(experience, 0)
                notes += "The $experience links call did not answer, so it is not in the mode list."
                continue
            }
            // A refused sign-in is the one repair path's job, not a missing family.
            if (response.status == 401) throw DiscoveryHttpException(request, response)
            if (response.status !in 200..299) {
                failure = failure ?: BrCall(experience, response.status)
                notes += sentenceFor(experience, response.status)
                continue
            }
            val found = playlists(response.body)
            if (found.isEmpty()) {
                failure = failure ?: BrCall(experience, response.status)
                notes += sentenceFor(experience, response.status)
                continue
            }
            answered += experience
            for (playlist in found) held.putIfAbsent(playlist.mnemonic, playlist)
        }

        return BrRead(place(held.values.toList()), answered, notes, failure)
    }

    /** The playlists in one links reply, in the order Epic sent them. */
    fun playlists(body: String): List<BrPlaylist> {
        val root = runCatching { JsonParser.parseString(body) }.getOrNull() ?: return emptyList()
        if (!root.isJsonObject) return emptyList()
        val links = root.asJsonObject.get("links")
        if (links == null || !links.isJsonArray) return emptyList()

        val out = mutableListOf<BrPlaylist>()
        for (element in links.asJsonArray) {
            if (!element.isJsonObject) continue
            val link = element.asJsonObject
            if (!link.string("linkType").orEmpty().equals(PLAYLIST_TYPE, ignoreCase = true)) continue
            val mnemonic = link.string("mnemonic")?.trim().orEmpty()
            if (mnemonic.isEmpty()) continue
            val metadata = link.get("metadata")?.takeIf { it.isJsonObject }?.asJsonObject
            out += BrPlaylist(
                mnemonic = mnemonic,
                title = metadata?.string("title")?.trim().orEmpty(),
                productTag = metadata?.string("product_tag")?.trim().orEmpty(),
                parentExperience = metadata?.string("parent_experience")?.trim().orEmpty(),
                linkState = link.string("linkState")?.trim().orEmpty()
            )
        }
        return out
    }

    /**
     * His order: Battle Royale first, then Build or Zero Build, then the team size
     * inside each one, then the playlist name.
     */
    fun place(playlists: List<BrPlaylist>): List<BrPlaylist> =
        playlists.sortedWith(
            compareBy(
                { modeRank(it) },
                { teamRank(it) },
                { it.name.lowercase() }
            )
        )

    /** Said for one experience that answered with no playlist. Names the call and the status. */
    fun sentenceFor(experience: String, status: Int): String = if (status in 200..299) {
        "The $experience links call answered $status with no playlists, " +
            "so it is not in the mode list."
    } else {
        "The $experience links call answered $status, so it is not in the mode list."
    }

    /** Said when no experience answered: one sentence naming the call and the status. */
    fun noPlaylistSentence(read: BrRead): String {
        val call = read.failure
        return if (call == null) {
            "Fortnite's Battle Royale links call answered 200 with no playlists, " +
                "so there is no mode list to show."
        } else if (call.status == 0) {
            "Fortnite's Battle Royale links call for ${call.experience} did not answer, " +
                "so there is no mode list to show."
        } else {
            "Fortnite's Battle Royale links call for ${call.experience} answered " +
                "${call.status} with no playlists, so there is no mode list to show."
        }
    }

    private fun modeRank(playlist: BrPlaylist): Int = when (playlist.modeKey) {
        BrPlaylist.BUILD -> 0
        BrPlaylist.ZERO_BUILD -> 1
        else -> 2
    }

    private fun teamRank(playlist: BrPlaylist): Int = when (playlist.teamKey) {
        "solo" -> 0
        "duo" -> 1
        "trio" -> 2
        "squad" -> 3
        else -> 4
    }

    private fun encode(value: String): String =
        URLEncoder.encode(value, "UTF-8").replace("+", "%20")

    private fun JsonObject.string(name: String): String? =
        get(name)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.asString
}
