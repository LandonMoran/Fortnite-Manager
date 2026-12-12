package com.fortnitecloudsync.sprites

import com.fortnitecloudsync.eosparties.Json
import com.fortnitecloudsync.eosparties.PartyRequest

/**
 * The free Sprite catalogue, keyless.
 *
 *   GET https://prod.fn-api.cc/v1/sprites
 *
 * It is 79 entries and about 1.4 MB. Each entry has an `id`, a plain `name`, and
 * a `variants` list whose `id` is the key the inventory uses. So
 * `Water_Variant_Base` is named by its own variant, and its name is
 * `Water Sprite`; `Spitfire_Variation_A` is `Fire Sprite` in this season's
 * catalogue. A raw key is never spoken: the catalogue's own name is.
 *
 * The answer is data. Nothing in it is run or followed.
 */
class SpriteCatalog(private val names: Map<String, String>) {

    /** The plain name of one inventory key, or null when the catalogue has none. */
    fun name(key: String): String? = names[key]

    val size: Int get() = names.size

    companion object {
        const val BASE_URL = "https://prod.fn-api.cc"
        const val PATH = "/v1/sprites"

        fun url(): String = BASE_URL + PATH

        fun request(userAgent: String): PartyRequest = PartyRequest(
            method = "GET",
            url = url(),
            headers = mapOf(
                "Accept" to "application/json",
                "User-Agent" to userAgent
            ),
            body = null
        )

        /**
         * Every `id` and variant `id` in the catalogue, mapped to its name. Null
         * when the body is not the catalogue, so a refusal is never read as an
         * empty list of names.
         */
        fun parse(body: String): SpriteCatalog? {
            val root = runCatching { Json.mapOrNull(Json.parse(body)) }.getOrNull() ?: return null
            val data = Json.listOrNull(root["data"]) ?: return null
            val names = LinkedHashMap<String, String>()
            for (raw in data) {
                val sprite = Json.mapOrNull(raw) ?: continue
                val name = Json.text(sprite["name"])?.trim().orEmpty()
                if (name.isNotEmpty()) {
                    Json.text(sprite["id"])?.let { names[it] = name }
                }
                for (rawVariant in Json.listOrNull(sprite["variants"]).orEmpty()) {
                    val variant = Json.mapOrNull(rawVariant) ?: continue
                    val variantName = Json.text(variant["name"])?.trim().orEmpty()
                    val key = Json.text(variant["id"]) ?: continue
                    // A variant with no name of its own keeps the Sprite's name.
                    names[key] = variantName.ifEmpty { name }
                }
            }
            return if (names.isEmpty()) null else SpriteCatalog(names)
        }
    }
}
