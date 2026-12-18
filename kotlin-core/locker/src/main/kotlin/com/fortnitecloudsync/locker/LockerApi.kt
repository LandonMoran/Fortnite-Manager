package com.fortnitecloudsync.locker

import com.fortnitecloudsync.eosparties.EpicUserAgent
import com.fortnitecloudsync.eosparties.Json
import com.fortnitecloudsync.eosparties.PartyRequest
import com.fortnitecloudsync.eosparties.PartyResponse
import com.fortnitecloudsync.eosparties.PartyTransport
import kotlinx.datetime.Clock
import java.util.UUID

/**
 * The Locker service, with the Connect token on every call.
 *
 * The address is the live one (2026-12-12, his own account):
 *
 *   https://fngw-svc-gc-livefn.ol.epicgames.com
 *     /api/locker/v4/{deploymentId}/account/{accountId}
 *
 * The old MCP routes for equipping (`EquipBattleRoyaleCustomization`,
 * `SetCosmeticLockerSlot`) answer `operation_not_found` and are not used.
 */
class LockerApi(
    private val transport: PartyTransport,
    private val accessToken: () -> String?,
    private val accountId: String,
    /**
     * The transport for a whole-catalogue page. It carries the long read limit,
     * because a page of 100 items is a big read on a slow link. Every small call
     * stays on [transport], so one long read never changes a small one.
     */
    private val bigTransport: PartyTransport = transport,
    private val baseUrl: String = DEFAULT_BASE_URL,
    private val deploymentId: String = DEFAULT_DEPLOYMENT_ID,
    private val newCorrelationId: () -> String = { UUID.randomUUID().toString() },
    private val userAgent: String = EpicUserAgent.VALUE,
    /**
     * Asked once when the locker refuses the token with 401. It clears the saved
     * locker token, mints a fresh `eg1` token and one new locker token from it,
     * and the same call is sent once more. Null means the caller cannot mint one.
     */
    private val renewToken: (() -> String?)? = null
) {

    /** The account's locker address, before the route. */
    fun base(): String = baseUrl.trimEnd('/') + "/api/locker/v4/" + deploymentId +
        "/account/" + encode(accountId)

    fun url(path: String): String = base() + path

    /**
     * Send the call and answer with whatever came back. The caller reads the status.
     *
     * [big] picks the long read limit. It is used for one page of the whole
     * catalogue and for nothing else: a gift, a preset or a group read is small.
     */
    fun raw(
        method: String,
        path: String,
        body: String?,
        operation: String,
        big: Boolean = false
    ): PartyResponse {
        val token = accessToken()
        if (token.isNullOrBlank()) {
            throw LockerException.fromMessage(null, notSignedIn(operation))
        }
        val request = PartyRequest(
            method = method,
            url = url(path),
            headers = buildMap {
                put("Authorization", "Bearer $token")
                put("Accept", "application/json")
                put("X-Epic-Correlation-ID", newCorrelationId())
                put("User-Agent", userAgent)
                if (body != null) put("Content-Type", "application/json")
            },
            body = body,
            // A page of the whole catalogue is a big read, so it asks for a gzip
            // reply: the same page was plain text before and could time out on a
            // slow link. A small call keeps its exact proved headers, because a
            // ported call sends only the headers its reference sends.
            gzip = big
        )
        val sender = if (big) bigTransport else transport
        var response = try {
            sender.send(request)
        } catch (e: Exception) {
            throw LockerException.fromMessage(null, connectionFailed(operation))
        }

        // A 401 means the locker token is not accepted any more. The token is
        // cleared, one fresh one is minted, and the same call is sent once more.
        // A second 401 is one plain sentence: there is no loop.
        val renew = renewToken
        if (response.status == 401 && renew != null) {
            val renewed = runCatching { renew.invoke() }.getOrNull()
            if (!renewed.isNullOrBlank() && renewed != token) {
                val retry = PartyRequest(
                    method = method,
                    url = request.url,
                    headers = request.headers + ("Authorization" to "Bearer $renewed"),
                    body = body,
                    gzip = request.gzip
                )
                response = try {
                    sender.send(retry)
                } catch (e: Exception) {
                    throw LockerException.fromMessage(null, connectionFailed(operation))
                }
                if (response.status == 401) {
                    throw LockerException.fromMessage(401, LOCKER_REFUSED_AGAIN)
                }
            }
        }
        return response
    }

    /** One complete sentence for a missing sign-in, named for the action it stopped. */
    private fun notSignedIn(operation: String): String = when (operation) {
        "reading your locker" -> "You are not signed in, so I cannot read your locker."
        "reading your presets" -> "You are not signed in, so I cannot read your presets."
        "saving your locker" -> "You are not signed in, so I cannot save your locker."
        "reading what you own" -> "You are not signed in, so I cannot read what you own."
        else -> "You are not signed in, so I cannot do that."
    }

    /** One complete sentence for a connection failure, named for the action it stopped. */
    private fun connectionFailed(operation: String): String = when (operation) {
        "reading your locker" -> "The connection failed while reading your locker. Check your connection."
        "reading your presets" -> "The connection failed while reading your presets. Check your connection."
        "saving your locker" -> "The connection failed while saving your locker. Check your connection."
        "reading what you own" ->
            "The connection failed while reading what you own from the locker service. Check your connection."
        else -> "The connection failed while contacting the locker service. Check your connection."
    }

    /** Send the call and treat any status outside 2xx as a failure. */
    fun request(method: String, path: String, body: String?, operation: String): PartyResponse {
        val response = raw(method, path, body, operation)
        if (!response.isSuccess) throw LockerException.fromResponse(operation, response.status, response.body)
        return response
    }

    companion object {
        const val DEFAULT_BASE_URL = "https://fngw-svc-gc-livefn.ol.epicgames.com"
        const val DEFAULT_DEPLOYMENT_ID = "62a9473a2dca46b29ccf17577fcf42d7"
        const val ACTIVE_LOADOUT_GROUP = "/active-loadout-group"
        const val ITEMS = "/items"
        const val COSMETIC_PAGE = "/cosmetic-data?limit=100"

        /** Said when the fresh locker token was refused too. One sentence, no loop. */
        const val LOCKER_REFUSED_AGAIN =
            "Epic refused your locker again after a fresh sign-in. " +
                "Wait a moment, then try once more."
    }
}

// One cosmetic he owns, from GET /cosmetic-data.
data class CosmeticItem(
    val templateId: String,
    val ownedVariants: List<LockerVariant>
) {
    val name: String get() = LockerName.tidy(templateId)
}

/**
 * The owned cosmetics, read a page at a time.
 *
 * The service answers 100 items per page with a `nextToken`, and it answers 429
 * with a Retry-After while paging. That is not a failure: the page is read again
 * after the wait, so a long locker still loads.
 */
class LockerCatalog(
    private val api: LockerApi,
    private val sleep: (Long) -> Unit = { Thread.sleep(it) },
    private val maxRetries: Int = MAX_RETRIES,
    /**
     * The most one page may wait in total for 429 retries.
     *
     * Without a total, five waits of 30 seconds on each of up to 200 pages could
     * hold the item read for hours, and the screen had no way to stop it.
     */
    private val maxTotalWaitMs: Long = MAX_TOTAL_WAIT_MS
) {

    /**
     * Every owned cosmetic, once, and whether the read stopped at the page limit.
     *
     * The service can answer the same page twice, and a page can repeat an item.
     * The same template id twice made two rows with the same key, and Compose
     * throws on a repeated key: that closed the app when a slot was opened. The
     * list is folded by template id, keeping the first row and every variant.
     *
     * The page limit is a guard against a reply that never ends. When it is
     * reached the service still holds pages, so the answer is marked as partial
     * instead of being handed over as his whole locker.
     */
    fun read(): CatalogRead {
        val items = LinkedHashMap<String, CosmeticItem>()
        var token: String? = null
        val seen = HashSet<String>()
        var pages = 0
        var stoppedEarly = false
        while (true) {
            val page = page(token)
            merge(items, page)
            val next = page.nextToken
            pages++
            if (next.isNullOrBlank()) break
            if (!seen.add(next)) {
                // The service repeated a page token, so the list is not whole.
                stoppedEarly = true
                break
            }
            if (pages >= MAX_PAGES) {
                // More pages are waiting, so this list is not his whole locker.
                stoppedEarly = true
                break
            }
            token = next
        }
        return CatalogRead(items.values.toList(), stoppedEarly)
    }

    /**
     * The same read, for a screen: a page that fails stops the read and keeps
     * every page already read. Nothing is thrown, so the list he sees is the list
     * that arrived, and the notice says it may be short.
     */
    fun readKeepingPages(): CatalogRead {
        val items = LinkedHashMap<String, CosmeticItem>()
        var token: String? = null
        val seen = HashSet<String>()
        var pages = 0
        var stoppedEarly = false
        var failedStatus: Int? = null
        var failedSentence: String? = null
        var pageUnreadable = false
        while (true) {
            val page = try {
                page(token)
            } catch (e: LockerException) {
                if (e.status == null && e.speakable == LockerCatalog.PAGE_UNREADABLE) {
                    // The page arrived, but its body could not be read. This is
                    // not a lost link, so status 0 stays for "no answer".
                    pageUnreadable = true
                } else {
                    failedStatus = e.status ?: 0
                    failedSentence = e.speakable.takeIf { it.isNotBlank() }
                }
                break
            } catch (e: Exception) {
                // No status came back at all: the link failed, not the service.
                failedStatus = 0
                break
            }
            merge(items, page)
            val next = page.nextToken
            pages++
            if (next.isNullOrBlank()) break
            if (!seen.add(next)) {
                // The service repeated a page token, so the list is not whole.
                stoppedEarly = true
                break
            }
            if (pages >= MAX_PAGES) {
                stoppedEarly = true
                break
            }
            token = next
        }
        return CatalogRead(
            items.values.toList(),
            stoppedEarly,
            failedStatus,
            pageUnreadable,
            failedSentence
        )
    }

    /** One page added to the map, folded by template id. */
    private fun merge(into: LinkedHashMap<String, CosmeticItem>, page: CosmeticPage) {
        for (item in page.items) {
            if (item.templateId.isBlank()) continue
            val kept = into[item.templateId]
            into[item.templateId] = if (kept == null) {
                item
            } else {
                kept.copy(ownedVariants = (kept.ownedVariants + item.ownedVariants).distinct())
            }
        }
    }

    /**
     * The items alone, for a caller that only needs to know which items he owns.
     * A caller that shows the list says [read] and the notice with it.
     */
    fun all(): List<CosmeticItem> = read().items

    /** One page, with a 429 retry that honours Retry-After. */
    fun page(nextToken: String?): CosmeticPage {
        val path = if (nextToken.isNullOrBlank()) {
            LockerApi.COSMETIC_PAGE
        } else {
            LockerApi.COSMETIC_PAGE + "&nextToken=" + encode(nextToken)
        }
        var attempt = 0
        var waited = 0L
        while (true) {
            // A whole page of items is a big read, so it gets the long limit.
            val response = api.raw("GET", path, null, "reading what you own", big = true)
            if (response.status != 429) {
                if (!response.isSuccess) {
                    throw LockerException.fromResponse("reading what you own", response.status, response.body)
                }
                return parsePage(response.body)
            }
            attempt++
            if (attempt > maxRetries) {
                throw LockerException.fromResponse("reading what you own", response.status, response.body)
            }
            val wait = waitMs(response.header("Retry-After"))
            // The wait is bounded as a whole, not only per attempt, so a busy
            // service ends the read with a sentence instead of holding it.
            if (waited + wait > maxTotalWaitMs) {
                throw LockerException.fromMessage(response.status, BUSY_SENTENCE)
            }
            waited += wait
            sleep(wait)
        }
    }

    /** The Retry-After value in milliseconds, in seconds or as a date. */
    fun waitMs(header: String?): Long {
        val raw = header?.trim().orEmpty()
        val seconds = raw.toLongOrNull()
        if (seconds != null) return (seconds * 1000L).coerceIn(0L, MAX_WAIT_MS)
        val date = runCatching {
            java.time.ZonedDateTime.parse(raw, java.time.format.DateTimeFormatter.RFC_1123_DATE_TIME)
        }.getOrNull()
        if (date != null) {
            val ms = date.toInstant().toEpochMilli() - Clock.System.now().toEpochMilliseconds()
            return ms.coerceIn(0L, MAX_WAIT_MS)
        }
        return DEFAULT_WAIT_MS
    }

    companion object {
        const val MAX_RETRIES = 5
        const val MAX_PAGES = 200
        const val DEFAULT_WAIT_MS = 2_000L
        const val MAX_WAIT_MS = 30_000L

        /** The most one page waits for 429 retries, over every attempt. */
        const val MAX_TOTAL_WAIT_MS = 60_000L

        /** Said when the wait budget is spent: the read stops, and says why. */
        const val BUSY_SENTENCE =
            "Epic is busy with your locker, so the item list may be short. Try again in a moment."

        /** Said when a 200 page is not a readable locker page. */
        const val PAGE_UNREADABLE =
            "Epic sent a reply the locker could not read. Refresh the locker and try again."

        fun parsePage(text: String): CosmeticPage {
            val root = runCatching { Json.mapOrNull(Json.parse(text)) }.getOrNull()
                ?: throw LockerException.fromMessage(null, PAGE_UNREADABLE)
            // The service answers `cosmeticItems` for an owned page. `items` is
            // read too, so an older reply shape still parses. A body with neither
            // list is an unreadable reply, not an empty locker.
            val rawItems = when {
                root.containsKey("cosmeticItems") -> root["cosmeticItems"]
                root.containsKey("items") -> root["items"]
                else -> throw LockerException.fromMessage(null, PAGE_UNREADABLE)
            }
            val rawList = Json.listOrNull(rawItems)
                ?: throw LockerException.fromMessage(null, PAGE_UNREADABLE)
            val items = rawList.map { entry ->
                val item = Json.mapOrNull(entry)
                    ?: throw LockerException.fromMessage(null, PAGE_UNREADABLE)
                val templateId = Json.text(item["templateId"]).orEmpty()
                if (templateId.isBlank()) throw LockerException.fromMessage(null, PAGE_UNREADABLE)
                val owned = if (item.containsKey("ownedVariants")) readVariants(item["ownedVariants"]) else emptyList()
                val variants = if (item.containsKey("variants")) readVariants(item["variants"]) else emptyList()
                CosmeticItem(templateId, owned + variants)
            }
            val nextToken = if (root.containsKey("nextToken")) {
                Json.text(root["nextToken"])
                    ?: throw LockerException.fromMessage(null, PAGE_UNREADABLE)
            } else {
                null
            }
            return CosmeticPage(items, nextToken)
        }

        /**
         * A present variants value must be readable with no malformed entry.
         *
         * The live locker page sends `ownedVariants` as an object keyed by
         * channel, where each value is a list of variant maps. Older replies
         * send a flat list. Both shapes are accepted; a wrong shape or a
         * malformed entry fails the whole page.
         */
        private fun readVariants(raw: Any?): List<LockerVariant> {
            val list = Json.listOrNull(raw)
            if (list != null) return list.map { entry -> variantFrom(entry, null) }
            val map = Json.mapOrNull(raw)
                ?: throw LockerException.fromMessage(null, PAGE_UNREADABLE)
            val out = ArrayList<LockerVariant>()
            for ((channel, value) in map) {
                if (channel.isBlank()) throw LockerException.fromMessage(null, PAGE_UNREADABLE)
                val entries = Json.listOrNull(value)
                if (entries != null) {
                    for (entry in entries) out.add(variantFrom(entry, channel))
                    continue
                }
                if (Json.mapOrNull(value) != null) {
                    out.add(variantFrom(value, channel))
                    continue
                }
                throw LockerException.fromMessage(null, PAGE_UNREADABLE)
            }
            return out
        }

        private fun variantFrom(entry: Any?, channelOverride: String?): LockerVariant {
            val variant = Json.mapOrNull(entry) ?: throw LockerException.fromMessage(null, PAGE_UNREADABLE)
            val channel = channelOverride
                ?: Json.text(variant["channelTag"])
                ?: Json.text(variant["channel"])
            if (channel.isNullOrBlank()) throw LockerException.fromMessage(null, PAGE_UNREADABLE)
            val tag = Json.text(variant["variantTag"])
                ?: Json.text(variant["tag"])
                ?: Json.text(variant["active"])
            if (tag.isNullOrBlank()) throw LockerException.fromMessage(null, PAGE_UNREADABLE)
            return LockerVariant(channel, tag)
        }
    }
}

data class CosmeticPage(val items: List<CosmeticItem>, val nextToken: String?)

/**
 * One read of the owned cosmetics. [stoppedEarly] is true when the service still
 * held pages after the page limit, so the list is real but not whole.
 */
data class CatalogRead(
    val items: List<CosmeticItem>,
    val stoppedEarly: Boolean,
    /** Epic's status for the page that failed, `0` when no answer arrived, null when no HTTP status failed. */
    val failedStatus: Int? = null,
    /** True when a 200 page arrived but its body was not a readable locker page. */
    val pageUnreadable: Boolean = false,
    /** The service's own failure sentence for the page, when it sent one. */
    val failureSentence: String? = null
) {

    /** True when a page failed, so the list he sees may be short. */
    val failed: Boolean get() = failedStatus != null || pageUnreadable

    /** The one sentence to say, or empty when every page was read. */
    val notice: String get() = when {
        stoppedEarly -> PARTIAL
        pageUnreadable -> LockerCatalog.PAGE_UNREADABLE
        failedStatus == null -> ""
        !failureSentence.isNullOrBlank() -> partialSentence(failureSentence)
        failedStatus == 0 -> PAGE_FAILED
        else -> partialSentence(
            "Epic answered $failedStatus when I read your items."
        )
    }

    private fun partialSentence(sentence: String): String =
        if (sentence.contains("may be short", ignoreCase = true)) sentence
        else "$sentence Your locker list may be short."

    companion object {
        /** Said when the read stopped at the page limit. It names no id and no code. */
        const val PARTIAL =
            "Your locker holds more items than I can read at one time, so this list is not all of them."

        /** Said when a page did not arrive. The list already read stays on screen. */
        const val PAGE_FAILED = "Epic did not answer. Your locker list may be short."
    }
}

// utf8 percent-encoding for one path or query value.
internal fun encode(value: String): String =
    java.net.URLEncoder.encode(value, "UTF-8").replace("+", "%20")
