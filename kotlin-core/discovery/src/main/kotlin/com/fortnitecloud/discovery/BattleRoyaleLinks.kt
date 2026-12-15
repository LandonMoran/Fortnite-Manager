package com.fortnitecloud.discovery

import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.net.URLEncoder

/**
 * One playlist link, as Epic's links service sends it.
 *
 * `GET /links/api/fn/mnemonic/{mnemonic}` answers with one playlist: `linkType`
 * `BR:Playlist`, a `mnemonic` (the app sends this when he picks it),
 * `metadata.title` (the words Epic uses for the team size) and
 * `metadata.product_tag` (the experience, Build or Zero Build, Ranked or not).
 *
 * The app holds no playlist list of its own: a playlist that a live reply does
 * not carry is not in the mode list.
 */
data class BrPlaylist(
    val mnemonic: String,
    val title: String,
    val productTag: String,
    val parentExperience: String = "",
    val linkState: String = "",
    /** The parent experience this playlist was read under, for example `experience_br`. */
    val experience: String = "",
    /** The map the mnemonic names, spelled for TalkBack, or empty. */
    val mapName: String = ""
) {

    /** The parent experience, from the read that asked for it, then from the reply. */
    val experienceKey: String
        get() = experience.ifEmpty { parentExperience }

    /** Build, Zero Build, Ranked or Ranked Zero Build, read from the tag and the mnemonic. */
    val variant: String
        get() {
            val ranked = mnemonic.contains(HABANERO, ignoreCase = true) ||
                productTag.contains(HABANERO, ignoreCase = true)
            val noBuild = productTag.contains(NO_BUILD, ignoreCase = true) ||
                mnemonic.contains(NO_BUILD, ignoreCase = true)
            return when {
                ranked && noBuild -> RANKED_ZERO_BUILD
                ranked -> RANKED
                noBuild -> ZERO_BUILD
                else -> BUILD
            }
        }

    /** Build, or Zero Build. A Ranked playlist keeps the Build or Zero Build it is played in. */
    val modeKey: String
        get() = if (variant == ZERO_BUILD || variant == RANKED_ZERO_BUILD) ZERO_BUILD else BUILD

    /**
     * The team size: from the mnemonic's own ending, then the title, then the tag.
     *
     * A Reload or Blitz tag carries no team size (`Product.BlastBerry.Build`), so
     * the mnemonic is what places those playlists.
     */
    val teamKey: String?
        get() = teamIn(mnemonic) ?: teamIn(title) ?: teamIn(productTag)

    /** The experience's name, for example `Battle Royale`, `Reload`, `Blitz Royale`. */
    val experienceName: String
        get() = when (experienceKey) {
            "experience_br" -> "Battle Royale"
            "experience_reload" -> "Reload"
            "experience_blitz" -> "Blitz Royale"
            else -> ""
        }

    /** The words for the variant, or empty for plain Build and for Blitz Royale. */
    val variantLabel: String
        get() = when {
            experienceKey == "experience_blitz" -> ""
            variant == ZERO_BUILD -> "Zero Build"
            variant == RANKED -> "Ranked"
            variant == RANKED_ZERO_BUILD -> "Ranked Zero Build"
            else -> ""
        }

    /** The team size word: the reply's own title, then the word for the mnemonic's ending. */
    val teamWord: String
        get() = title.trim().ifEmpty {
            when (teamKey) {
                "solo" -> "Solo"
                "duo" -> "Duo"
                "trio" -> "Trio"
                "squad" -> "Squad"
                "stack" -> "Six Stack"
                else -> ""
            }
        }

    /** The name the links reply gave this playlist, trimmed. */
    val name: String
        get() = title.trim()

    /**
     * The one thing TalkBack says for this row: the experience, the map, the
     * variant and the team size. One playlist never reads like another.
     */
    val spokenName: String
        get() = listOf(experienceName, mapName, variantLabel, teamWord)
            .filter { it.isNotBlank() }
            .joinToString(", ")

    companion object {
        const val BUILD = "BUILD"
        const val ZERO_BUILD = "ZERO_BUILD"
        const val RANKED = "RANKED"
        const val RANKED_ZERO_BUILD = "RANKED_ZERO_BUILD"

        /** The one word in a product tag that makes a playlist Zero Build. */
        const val NO_BUILD = "NoBuild"

        /** The one word that marks a playlist Ranked. */
        const val HABANERO = "Habanero"

        /** The team size a mnemonic, a title or a tag ends with, or null. */
        fun teamIn(text: String): String? {
            val lower = text.trim().lowercase()
            if (lower.isEmpty()) return null
            return when {
                lower.endsWith("sixstack") || lower.endsWith("stack") -> "stack"
                lower.endsWith("solo") -> "solo"
                lower.endsWith("duos") || lower.endsWith("duo") -> "duo"
                lower.endsWith("trios") || lower.endsWith("trio") -> "trio"
                lower.endsWith("squads") || lower.endsWith("squad") -> "squad"
                else -> null
            }
        }
    }
}

/** One links call that did not carry a playable playlist. */
data class BrCall(val experience: String, val status: Int)

/**
 * The answer of the Battle Royale links reads.
 *
 * [playlists] is every playlist the live calls sent, in his order. [answered]
 * names the experiences that carried at least one playlist. [notes] is one
 * sentence per call that did not answer or sent no playlist, so a wrong list
 * always says what came back. [failure] is the first call that failed, for the
 * sentence said when no experience answers at all.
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
 * This call takes no game version. `GET
 * /links/api/fn/mnemonic/{experience}/related` answers with the parent
 * experience, and its `metadata.ccu_source_links` holds the playlists that are
 * live now, in Epic's order. Each mnemonic is then read on its own at `GET
 * /links/api/fn/mnemonic/{mnemonic}`, which carries `linkType` `BR:Playlist`,
 * `metadata.title` and `metadata.product_tag`.
 *
 * Proved live on 2026-12-15 against his account: `experience_br` 200 with
 * 61,826 bytes and 15 links, `experience_reload` 200 with 85,263 bytes and 36
 * links, `experience_blitz` 200 with 35,061 bytes and 4 links. No `BR:Playlist`
 * object sits in the `/related` reply any more.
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
     * The experiences called, in order. Battle Royale is first, so the list starts
     * with it. Only these three answer: `experience_blastberry`, `experience_nobuildbr`,
     * `experience_habanero`, `experience_nobuild`, `experience_showdown`,
     * `experience_juno`, `experience_swb`, `experience_stw` and `experience_creative`
     * answer 404 `errors.com.epicgames.links.no_active_version` and are not called.
     */
    val EXPERIENCES: List<String> = listOf(
        "experience_br",
        "experience_reload",
        "experience_blitz"
    )

    /**
     * The map slugs a mnemonic carries, spelled the way the game spells them.
     *
     * A map is never listed on its own: a row only has a map when the live mnemonic
     * names one of these slugs. A new map still shows its experience, variant and
     * team size.
     */
    val MAP_NAMES: Map<String, String> = mapOf(
        "timberstake" to "Timber Stake",
        "piperboot" to "Piper Boot",
        "ropesmile" to "Rope Smile",
        "sunflower" to "Sunflower"
    )

    /** One experience's parent link and its playlist list, in the exact shape proved live. */
    fun relatedRequest(experience: String, token: String): DiscoveryRequest = DiscoveryRequest(
        method = "GET",
        url = "$LINKS_HOST/links/api/fn/mnemonic/${encode(experience)}/related",
        headers = listOf("Authorization" to "bearer $token"),
        body = ""
    )

    /** One playlist's own link, in the exact shape proved live. */
    fun resolveRequest(mnemonic: String, token: String): DiscoveryRequest = DiscoveryRequest(
        method = "GET",
        url = "$LINKS_HOST/links/api/fn/mnemonic/${encode(mnemonic)}",
        headers = listOf("Authorization" to "bearer $token"),
        body = ""
    )

    /**
     * The playlist mnemonics a `/related` reply names in `metadata.ccu_source_links`,
     * in the order Epic sends them, each once.
     *
     * The reply is `{"parentLinks":[],"links":{"<experience>":{...}}}`: one parent
     * object of `linkType` `valkyrie:application`. An older reply put the playlists
     * in the same array, and a `BR:Playlist` object there is kept too.
     */
    fun sourceLinks(body: String): List<String> {
        val root = parse(body) ?: return emptyList()
        val links = root.get("links") ?: return emptyList()
        val out = LinkedHashSet<String>()
        if (links.isJsonObject) {
            for ((_, value) in links.asJsonObject.entrySet()) addFrom(value, out)
        } else if (links.isJsonArray) {
            for (element in links.asJsonArray) addFrom(element, out)
        }
        return out.toList()
    }

    private fun addFrom(element: JsonElement, out: MutableSet<String>) {
        if (!element.isJsonObject) return
        val link = element.asJsonObject
        val metadata = link.get("metadata")?.takeIf { it.isJsonObject }?.asJsonObject
        val ccu = metadata?.get("ccu_source_links")?.takeIf { it.isJsonArray }?.asJsonArray
        if (ccu != null) {
            for (item in ccu) {
                val text = item.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }
                    ?.asString?.trim().orEmpty()
                if (text.isNotEmpty()) out += text
            }
        }
        if (link.string("linkType").orEmpty().equals(PLAYLIST_TYPE, ignoreCase = true)) {
            val mnemonic = link.string("mnemonic")?.trim().orEmpty()
            if (mnemonic.isNotEmpty()) out += mnemonic
        }
    }

    /**
     * One playlist from its own links reply, or null when the reply is not a
     * `BR:Playlist`. The map name is kept only for a slug the game spells.
     */
    fun playlist(body: String, requested: String, experience: String): BrPlaylist? {
        val root = parse(body) ?: return null
        if (!root.string("linkType").orEmpty().equals(PLAYLIST_TYPE, ignoreCase = true)) return null
        val mnemonic = root.string("mnemonic")?.trim().orEmpty().ifEmpty { requested }
        if (mnemonic.isEmpty()) return null
        val metadata = root.get("metadata")?.takeIf { it.isJsonObject }?.asJsonObject
        val base = BrPlaylist(
            mnemonic = mnemonic,
            title = metadata?.string("title")?.trim().orEmpty(),
            productTag = metadata?.string("product_tag")?.trim().orEmpty(),
            parentExperience = metadata?.string("parent_experience")?.trim().orEmpty(),
            linkState = root.string("linkState")?.trim().orEmpty(),
            experience = experience
        )
        return base.copy(mapName = MAP_NAMES[mapSlug(base)] ?: "")
    }

    /** The map a mnemonic names, with the mode words and the team size cut off. */
    fun mapSlug(playlist: BrPlaylist): String {
        var text = playlist.mnemonic.lowercase().removePrefix("playlist_")
        val teams = listOf("sixstack", "stack", "squads", "squad", "trios", "trio", "duos", "duo", "solo")
        for (team in teams) {
            if (text.endsWith(team)) {
                text = text.removeSuffix(team)
                break
            }
        }
        text = text
            .replace(BrPlaylist.HABANERO.lowercase(), "")
            .replace(BrPlaylist.NO_BUILD.lowercase(), "")
            .replace("build", "")
        return text.trim('_')
    }

    /**
     * Every experience read, then every playlist in its `ccu_source_links`
     * resolved, and the playlists placed in his order: Battle Royale first, then
     * Reload, then Blitz Royale; inside each, Build, Zero Build, Ranked, Ranked
     * Zero Build; inside each, Solo, Duo, Trio, Squad, Six Stack.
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
            val mnemonics = sourceLinks(response.body)
            if (mnemonics.isEmpty()) {
                failure = failure ?: BrCall(experience, response.status)
                notes += sentenceFor(experience, response.status)
                continue
            }
            var kept = 0
            for (mnemonic in mnemonics) {
                if (held.containsKey(mnemonic)) {
                    kept++
                    continue
                }
                val linkRequest = resolveRequest(mnemonic, token)
                val answer = runCatching { transport.send(linkRequest) }.getOrNull()
                if (answer == null) {
                    notes += "The $mnemonic links call did not answer, so it is not in the mode list."
                    continue
                }
                if (answer.status == 401) throw DiscoveryHttpException(linkRequest, answer)
                if (answer.status !in 200..299) {
                    notes += missingSentence(mnemonic, answer.status)
                    continue
                }
                val playlist = playlist(answer.body, mnemonic, experience) ?: continue
                held[playlist.mnemonic] = playlist
                kept++
            }
            if (kept > 0) {
                answered += experience
            } else {
                failure = failure ?: BrCall(experience, response.status)
                notes += sentenceFor(experience, response.status)
            }
        }

        return BrRead(place(held.values.toList()), answered, notes, failure)
    }

    /** His order, in one place: experience, then variant, then team size. */
    fun place(playlists: List<BrPlaylist>): List<BrPlaylist> =
        playlists.sortedWith(
            compareBy(
                { experienceRank(it) },
                { variantRank(it) },
                { teamRank(it) }
            )
        )

    /** Said for one experience that answered with no playlist. Names the call and the status. */
    fun sentenceFor(experience: String, status: Int): String = if (status in 200..299) {
        "The $experience links call answered $status with no playlists, " +
            "so it is not in the mode list."
    } else {
        "The $experience links call answered $status, so it is not in the mode list."
    }

    /** Said for one playlist the parent names that did not resolve. Names the mnemonic and the status. */
    fun missingSentence(mnemonic: String, status: Int): String = if (status in 200..299) {
        "The $mnemonic links call answered $status with no playlist, " +
            "so it is not in the mode list."
    } else {
        "The $mnemonic links call answered $status, so it is not in the mode list."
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

    private fun experienceRank(playlist: BrPlaylist): Int = when (playlist.experienceKey) {
        "experience_br" -> 0
        "experience_reload" -> 1
        "experience_blitz" -> 2
        else -> 3
    }

    private fun variantRank(playlist: BrPlaylist): Int = when (playlist.variant) {
        BrPlaylist.BUILD -> 0
        BrPlaylist.ZERO_BUILD -> 1
        BrPlaylist.RANKED -> 2
        BrPlaylist.RANKED_ZERO_BUILD -> 3
        else -> 4
    }

    private fun teamRank(playlist: BrPlaylist): Int = when (playlist.teamKey) {
        "solo" -> 0
        "duo" -> 1
        "trio" -> 2
        "squad" -> 3
        "stack" -> 4
        else -> 5
    }

    private fun encode(value: String): String =
        URLEncoder.encode(value, "UTF-8").replace("+", "%20")

    private fun parse(body: String): JsonObject? {
        val root = runCatching { JsonParser.parseString(body) }.getOrNull() ?: return null
        return root.takeIf { it.isJsonObject }?.asJsonObject
    }

    private fun JsonObject.string(name: String): String? =
        get(name)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.asString
}
