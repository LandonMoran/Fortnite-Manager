package com.fortnitecloudsync.progress

import kotlinx.datetime.Clock

import com.fortnitecloudsync.eosparties.EpicUserAgent
import com.fortnitecloudsync.eosparties.Json
import com.fortnitecloudsync.eosparties.PartyException
import com.fortnitecloudsync.eosparties.PartyRequest
import com.fortnitecloudsync.eosparties.PartyTransport
import java.util.Locale

// One objective in a quest.
//
// [stage] and [maxStage] are Epic's own `displayStage` and `displayMaxStage`. A
// multi-stage quest names the stage he is on; a quest with no stage data has
// nulls, and then no stage is said at all.
data class QuestObjective(
    val id: String,
    val description: String,
    /**
     * The count the text gave, or null when it gave none.
     *
     * A missing count is never filled in with 1: one completed step would then
     * read as `1 of 1. Completed`, which is a target he was never sent.
     */
    val count: Int?,
    val stage: Int? = null,
    val maxStage: Int? = null
)

// The words of one quest. Epic's own profile carries no name or description,
// so these come from fn-api.cc.
data class QuestText(
    val name: String,
    val description: String,
    val objectives: Map<String, QuestObjective>,
    val tags: List<String>,
    val subtype: String
)

/** One objective with the number the profile holds and the number the text holds. */
data class ObjectiveProgress(val id: String, val value: Int, val needed: Int?)

/**
 * The quest text service.
 *
 *   GET https://prod.fn-api.cc/v1/quests?lang=en
 *
 * The whole list is one call, and its answer is
 * `data.quests["quest:<template id lower case>"].objectives[<objectiveId>].count`.
 * One quest can still be asked for on its own, for a row that appears after the
 * list was read:
 *
 *   GET https://prod.fn-api.cc/v1/quests/{templateId}?lang=en
 *
 * The count is the only place the number a quest must reach comes from: Epic's
 * own profile holds the progress but never the target. The answer is kept for
 * the session, and a failed read answers null, so the screen says "progress not
 * available" instead of a made-up number.
 *
 * The answer is data. Nothing in it is ever run or followed.
 */
class QuestTextApi(
    private val transport: PartyTransport,
    private val baseUrl: String = DEFAULT_BASE_URL,
    private val userAgent: String = EpicUserAgent.VALUE,
    /** One line per failed read, with the status and Epic's own code. */
    private val log: (String) -> Unit = {},
    /** The reason a read failed, for the copy log only. */
    private val logDetail: (String) -> Unit = {},
    /**
     * The transport for the whole list: the one call that asks for gzip and
     * waits longer than the rest. It is a separate transport because the shared
     * one must keep its short timeout for every other call.
     */
    private val listTransport: PartyTransport = QuestTransport(),
    /** Where the joined text waits between launches. None means no cache. */
    private val store: QuestTextStore = NoQuestTextStore,
    /** How many quest ids one fallback read asks for. */
    private val batchSize: Int = DEFAULT_BATCH_SIZE,
    /** A short wait between fallback batches, so the service is not crowded. */
    private val batchPauseMs: Long = 0L,
    /** How long a failed list waits before it is tried again without a Refresh. */
    private val listRetryMs: Long = DEFAULT_LIST_RETRY_MS,
    /** The clock, so a test can move time forward. */
    private val clock: () -> Long = { Clock.System.now().toEpochMilliseconds() }
) {

    /** template id, in any case and with or without `Quest:`, -> its words. */
    private val cache = HashMap<String, QuestText>()
    private val failed = HashSet<String>()
    private var listLoaded = false
    private var listFailed = false
    /** When the list last failed. 0 before the first failure. */
    private var listFailedAt = 0L
    /** The words are not asked for again before this time after a 429. */
    private var rateLimitedUntil = 0L
    /** The last reason one quest read failed, so the same reason is logged once. */
    private var lastSingleFailure = ""
    /** True when the last single read threw, so the fallback stops instead of trying all ids. */
    private var lastFetchHitTransport = false

    /** The saved words are read once, on first use. */
    private var storeRead = false

    fun url(templateId: String): String =
        baseUrl.trimEnd('/') + "/v1/quests/" + templateId + "?lang=en"

    /** The one route for every quest at once. */
    fun listUrl(): String = baseUrl.trimEnd('/') + "/v1/quests?lang=en"

    /** The text already read, without a call. The saved words are read first. */
    fun cached(templateId: String): QuestText? {
        loadSaved()
        return cache[key(templateId)]
    }

    /** True when the words came from the phone, not from this session's calls. */
    fun fromStore(templateId: String): Boolean {
        loadSaved()
        return savedKeys.contains(key(templateId))
    }

    /** Read the saved words now, so a caller on the main thread never touches the file. */
    fun preload() {
        loadSaved()
    }

    /** True while the service asked the app to wait before the next quest read. */
    fun isRateLimited(): Boolean = clock() < rateLimitedUntil

    /** Read the saved words once, and only once. */
    private fun loadSaved() {
        if (storeRead) return
        storeRead = true
        val saved = runCatching { store.read() }.getOrDefault(emptyMap())
        if (saved.isEmpty()) return
        for ((key, text) in saved) {
            cache.putIfAbsent(key, text)
            savedKeys.add(key)
        }
    }

    private val savedKeys = HashSet<String>()

    /**
     * A Refresh he asked for: the memos that stop a repeated read are cleared,
     * so the whole list and every quest whose read failed are tried again.
     *
     * Words already read are kept, so a Refresh never throws good text away.
     * The automatic path does not call this: a read that failed on its own is
     * still not repeated on every tick.
     */
    fun retryFailed() {
        listFailed = false
        listFailedAt = 0L
        failed.clear()
        rateLimitedUntil = 0L
        lastSingleFailure = ""
    }

    /**
     * Read the whole list once. True when the list was read.
     *
     * A failed list is not sent again on every tick, so the service is not
     * crowded. It is tried again on a Refresh, or on its own once
     * [listRetryMs] has passed, so one failure never lasts the whole session.
     */
    fun fetchAll(): Boolean {
        loadSaved()
        if (listLoaded) return true
        if (listFailed) {
            if (clock() - listFailedAt < listRetryMs || isRateLimited()) return false
            // The wait is over. Clear the memo and make one new try, and let
            // the fallback try the quests it failed before as well.
            listFailed = false
            failed.clear()
            lastSingleFailure = ""
        }
        val response = try {
            listTransport.send(
                PartyRequest(
                    method = "GET",
                    url = listUrl(),
                    headers = listHeaders(),
                    body = null,
                    // The list is 9.4 MB plain, so gzip is asked for by name.
                    gzip = true
                )
            )
        } catch (e: Exception) {
            log("Quest text: the list did not answer.")
            logDetail("Quest text: the list read failed: ${causeOf(e)}")
            markListFailed()
            return false
        }
        if (!response.isSuccess) {
            val code = PartyException.epicErrorCode(response.body)
            val codePart = if (code.isNullOrBlank()) "" else " [$code]"
            log("Quest text: the list failed (HTTP ${response.status})$codePart.")
            val retryAfter = response.header("Retry-After")
            logDetail(
                "Quest text: the list read failed: HTTP ${response.status}" +
                    (codePart.ifBlank { "" }) +
                    (if (retryAfter.isNullOrBlank()) "" else " Retry-After $retryAfter")
            )
            if (response.status == 429) {
                // The whole-list route has the same server wait as a single quest.
                // The fallback and the list retry both honor it.
                val wait = retryAfterMs(retryAfter)
                rateLimitedUntil = maxOf(rateLimitedUntil, clock() + wait)
            }
            markListFailed()
            return false
        }
        val parsed = parseAll(response.body) ?: run {
            log("Quest text: the list answer carried no quests.")
            logDetail(
                "Quest text: the list answer was not the expected shape " +
                    "(${response.body.length} characters)."
            )
            markListFailed()
            return false
        }
        cache.putAll(parsed)
        savedKeys.clear()
        failed.clear()
        rateLimitedUntil = 0L
        lastSingleFailure = ""
        listLoaded = true
        // Kept on the phone, so the next start has real rows at once.
        runCatching { store.write(cache) }
        log("Quest text: the list carried ${parsed.size} quests.")
        return true
    }

    private fun markListFailed() {
        listFailed = true
        listFailedAt = clock()
    }

    /**
     * The fallback when the whole list fails: ask for the words of the quests he
     * owns, in small batches, and keep every answer that arrives.
     *
     * Nothing is asked for a quest whose words are already known. One failed id
     * is remembered, so a long list never repeats a failed read.
     */
    fun fetchMissing(templateIds: List<String>): Int {
        loadSaved()
        lastSingleFailure = ""
        val wanted = LinkedHashMap<String, String>()
        for (id in templateIds) {
            val key = key(id)
            if (cache.containsKey(key) || key in failed) continue
            wanted.putIfAbsent(key, id)
        }
        if (wanted.isEmpty()) return 0
        val size = batchSize.coerceAtLeast(1)
        var read = 0
        var waited = false
        var stoppedAt = 0
        var tried = 0
        var first = true
        for (batch in wanted.values.chunked(size)) {
            if (isRateLimited()) {
                waited = true
                break
            }
            if (!first && batchPauseMs > 0) runCatching { Thread.sleep(batchPauseMs) }
            first = false
            var batchRead = 0
            for (id in batch) {
                if (isRateLimited()) {
                    waited = true
                    break
                }
                tried += 1
                if (fetch(id) != null) {
                    read += 1
                    batchRead += 1
                }
                if (lastFetchHitTransport) {
                    // The host or link did not answer. Asking the other ids
                    // would only repeat the same failure and use the phone's
                    // data. The reason is already logged once by fetch.
                    stoppedAt = tried
                    break
                }
            }
            // Save every finished batch, so a later open is instant even if
            // this run stops early or the app is closed.
            if (batchRead > 0) {
                savedKeys.clear()
                runCatching { store.write(cache) }
            }
            if (waited || stoppedAt > 0) break
        }
        if (stoppedAt > 0) {
            logDetail(
                "Quest text: the fallback stopped after a connection failure at " +
                    "request $stoppedAt of ${wanted.size}; the rest were not tried."
            )
        }
        if (waited) {
            log("Quest text: the service asked to wait, so $read of ${wanted.size} quests were read one at a time.")
        } else {
            log("Quest text: $read of ${wanted.size} quests were read one at a time.")
        }
        return read
    }

    /** The whole-list headers: gzip is asked for, because the answer is big. */
    fun listHeaders(): Map<String, String> = mapOf(
        "Accept" to "application/json",
        "User-Agent" to userAgent,
        "Accept-Encoding" to "gzip"
    )

    /** The text, or null when the read failed or the quest has none. */
    fun fetch(templateId: String): QuestText? {
        lastFetchHitTransport = false
        val key = key(templateId)
        cache[key]?.let { return it }
        if (key in failed) return null
        if (isRateLimited()) return null
        val response = try {
            transport.send(
                PartyRequest(
                    method = "GET",
                    url = url(templateId),
                    headers = mapOf(
                        "Accept" to "application/json",
                        "User-Agent" to userAgent,
                        // Small gzip replies keep mobile data use low, as for the list.
                        "Accept-Encoding" to "gzip"
                    ),
                    body = null,
                    gzip = true
                )
            )
        } catch (e: Exception) {
            lastFetchHitTransport = true
            failed.add(key)
            noteSingleFailure(causeOf(e))
            return null
        }
        if (response.status == 429) {
            val wait = retryAfterMs(response.header("Retry-After"))
            rateLimitedUntil = maxOf(rateLimitedUntil, clock() + wait)
            // Not marked failed: the quest is tried again once the wait is over.
            noteSingleFailure("HTTP 429; waiting ${wait / 1000} seconds")
            return null
        }
        if (!response.isSuccess) {
            failed.add(key)
            noteSingleFailure("HTTP ${response.status}")
            return null
        }
        val text = parse(response.body) ?: run {
            failed.add(key)
            noteSingleFailure("the answer carried no quest words")
            return null
        }
        cache[key] = text
        return text
    }

    /** One copy-log line per distinct single-quest failure, never one per quest. */
    private fun noteSingleFailure(reason: String) {
        if (reason == lastSingleFailure) return
        lastSingleFailure = reason
        logDetail("Quest text: a quest read failed: $reason")
    }

    private fun causeOf(e: Exception): String =
        e.message?.trim()?.takeIf { it.isNotEmpty() } ?: e.javaClass.simpleName

    private fun retryAfterMs(value: String?): Long {
        val seconds = value?.trim()?.toLongOrNull()
        val wait = if (seconds != null && seconds > 0L) seconds * 1000L else DEFAULT_RATE_LIMIT_MS
        return wait.coerceIn(1_000L, MAX_RATE_LIMIT_MS)
    }

    companion object {
        const val DEFAULT_BASE_URL = "https://prod.fn-api.cc"

        /** Twenty ids one request: small enough for a phone, big enough to finish. */
        const val DEFAULT_BATCH_SIZE = 20

        /** Two minutes: long enough not to crowd the service, short enough to recover. */
        const val DEFAULT_LIST_RETRY_MS = 120_000L

        /**
         * A short wait between fallback batches. The service's reply header
         * allows 240 requests in one minute, so 20 requests and a five-second
         * wait keep the fallback under that limit.
         */
        const val DEFAULT_BATCH_PAUSE_MS = 5_000L

        /** How long a plain 429 asks the app to wait when no Retry-After is given. */
        const val DEFAULT_RATE_LIMIT_MS = 60_000L

        /** A bad Retry-After header cannot stop the app for longer than this. */
        const val MAX_RATE_LIMIT_MS = 300_000L

        /** `Quest:quest_s44_bp_br_c1_04` and `quest_s44_bp_br_c1_04` are one key. */
        fun key(templateId: String): String =
            templateId
                .removePrefix("Quest:")
                .removePrefix("quest:")
                .lowercase(Locale.US)

        /**
         * Read the whole-list answer: `data.quests` keyed by
         * `quest:<id lower case>`. A body with a bare `quests` object is read
         * the same way, so a shape change says no text rather than throwing.
         */
        fun parseAll(body: String): Map<String, QuestText>? {
            val root = runCatching { Json.mapOrNull(Json.parse(body)) }.getOrNull() ?: return null
            val data = Json.mapOrNull(root["data"])
            val quests = Json.mapOrNull(data?.get("quests"))
                ?: Json.mapOrNull(root["quests"])
                ?: return null
            val out = LinkedHashMap<String, QuestText>()
            for ((id, raw) in quests) {
                // A malformed quest entry fails the whole answer; a valid quest
                // that carries no words is simply omitted.
                val quest = Json.mapOrNull(raw) ?: return null
                val outcome = readOutcome(quest)
                if (outcome.malformed) return null
                val text = outcome.text ?: continue
                out[key(id)] = text
            }
            // A non-empty list that parses to nothing is a failed answer, not
            // a successful empty list.
            if (quests.isNotEmpty() && out.isEmpty()) return null
            return out
        }

        /**
         * Read one answer: name, description, objectives {<objectiveId>:
         * {description, count}}, tags and subtype.
         *
         * A live name can carry markup, for example
         * `<img id="BlitzEvergreenTier2"/> Search Golden Chests`, so the tags are
         * removed before anything is read out.
         */
        fun parse(body: String): QuestText? {
            val root = runCatching { Json.mapOrNull(Json.parse(body)) }.getOrNull() ?: return null
            // A whole-list entry is the quest itself. The single-quest route
            // answers `{"status":200,"data":{...}}`, so the quest is unwrapped
            // when the bare shape carries no words. Without this the fallback
            // read every single-quest answer as no text.
            val rootOutcome = readOutcome(root)
            if (rootOutcome.malformed) return null
            rootOutcome.text?.let { return it }
            val data = Json.mapOrNull(root["data"]) ?: return null
            val dataOutcome = readOutcome(data)
            if (dataOutcome.malformed) return null
            return dataOutcome.text
        }

        private data class ReadOutcome(val text: QuestText?, val malformed: Boolean)

        private data class TextRead(val ok: Boolean, val value: String)

        /**
         * A missing field and an explicit JSON null are both absent text. The
         * live list sends null for absent names, descriptions and objective
         * descriptions in thousands of entries, so null is never malformed. Any
         * other non-string value is malformed.
         */
        private fun optionalText(root: Map<String, Any?>, key: String): TextRead {
            if (!root.containsKey(key)) return TextRead(true, "")
            val raw = root[key] ?: return TextRead(true, "")
            val text = Json.text(raw) ?: return TextRead(false, "")
            return TextRead(true, text)
        }

        private fun readOutcome(root: Map<String, Any?>): ReadOutcome {
            val nameRead = optionalText(root, "name")
            if (!nameRead.ok) return ReadOutcome(null, true)
            val descriptionRead = optionalText(root, "description")
            if (!descriptionRead.ok) return ReadOutcome(null, true)
            val name = plain(nameRead.value)
            val description = plain(descriptionRead.value)
            val objectivesMap = if (root.containsKey("objectives") && root["objectives"] != null) {
                Json.mapOrNull(root["objectives"]) ?: return ReadOutcome(null, true)
            } else {
                emptyMap()
            }
            val objectives = LinkedHashMap<String, QuestObjective>()
            for ((id, raw) in objectivesMap) {
                val objective = Json.mapOrNull(raw) ?: return ReadOutcome(null, true)
                val objectiveDescription = optionalText(objective, "description")
                if (!objectiveDescription.ok) return ReadOutcome(null, true)
                objectives[id] = QuestObjective(
                    id = id,
                    description = plain(objectiveDescription.value),
                    // No count in the text stays null: it is never made 1.
                    count = Numbers.int(objective["count"]),
                    stage = Numbers.int(objective["displayStage"]),
                    maxStage = Numbers.int(objective["displayMaxStage"])
                )
            }
            // A quest with no words at all is not a row's text. A quest whose
            // objectives carry the words is still read.
            if (name.isBlank() && description.isBlank() &&
                objectives.values.none { it.description.isNotBlank() }
            ) {
                return ReadOutcome(null, false)
            }
            val tags = if (root.containsKey("tags") && root["tags"] != null) {
                val rawTags = Json.listOrNull(root["tags"]) ?: return ReadOutcome(null, true)
                rawTags.map { tag -> Json.text(tag) ?: return ReadOutcome(null, true) }
            } else {
                emptyList()
            }
            val subtypeRead = optionalText(root, "subtype")
            if (!subtypeRead.ok) return ReadOutcome(null, true)
            return ReadOutcome(
                QuestText(
                    name = name,
                    description = description,
                    objectives = objectives,
                    tags = tags,
                    subtype = subtypeRead.value
                ),
                false
            )
        }

        /** The text without markup tags, and with the spaces they leave behind tidied. */
        fun plain(value: String): String =
            value.replace(Regex("<[^>]*>"), " ")
                .replace(Regex("\\s+"), " ")
                .trim()
    }
}

/**
 * The target of one quest, from Epic's number and the text's count.
 *
 * An objective whose count is above 1 is a count: its value adds up, capped at
 * the count. An objective whose count is 1 is a step: it is done or not done.
 * Null means no target can be stated, so no percent is said.
 */
fun QuestProgress.targetOf(text: QuestText?): QuestTarget? {
    if (text == null) return null

    val named = ownCompletions().filterKeys { !isSkippedId(it) }
    if (named.isNotEmpty()) {
        var done = 0
        var target = 0
        for ((id, value) in named) {
            val objective = text.objectives[id] ?: return null
            if (isSkip(objective)) return null
            // A count the text did not give is not a target. No fraction is said.
            val count = objective.count ?: return null
            target += count
            done += if (count <= 1) {
                if (value >= 1) 1 else 0
            } else {
                value.coerceIn(0, count)
            }
        }
        if (target <= 0) return null
        return QuestTarget(done.coerceIn(0, target), target)
    }

    // Nothing recorded yet: the target is known from the text alone, and only
    // when every countable objective gave its count.
    val targets = text.objectives.values.filter { !isSkip(it) }
    if (targets.isEmpty()) return null
    if (targets.any { it.count == null }) return null
    return QuestTarget(0, targets.mapNotNull { it.count }.sum())
}

/**
 * True when the text named an objective with no count, so no target can be said.
 *
 * The row then says the count is not known instead of a fraction. An objective
 * the text hides, or one with a count of 0 or less, is not this case: it is not
 * progress he can make.
 */
fun QuestProgress.countUnknown(text: QuestText?): Boolean {
    if (text == null) return false
    val named = ownCompletions().filterKeys { !isSkippedId(it) }
    val ids = if (named.isNotEmpty()) {
        named.keys
    } else {
        text.objectives.keys.filter { !isSkippedId(it) }
    }
    return ids.any { id ->
        val objective = text.objectives[id] ?: return@any false
        !isSkippedId(objective.id) && objective.count == null
    }
}

/**
 * The progress line for one quest, or null when it is not known.
 *
 * Epic's profile holds the number done. The number needed comes only from the
 * quest text. When either side is missing for any objective the profile names,
 * there is no number to say, so this answers null and the screen says
 * "progress not available" rather than a wrong figure.
 */
fun QuestProgress.progressLine(text: QuestText?): String? {
    if (claimed) return ProgressText.DONE
    val target = targetOf(text) ?: return if (countUnknown(text)) {
        // The text named the quest but not its count, so the row says that
        // instead of nothing. It never falls back to a number.
        QuestSentence.COUNT_NOT_KNOWN + "."
    } else {
        null
    }
    return target.line()
}

/** The objectives of this quest that the profile names and the text counts. */
fun QuestProgress.objectives(text: QuestText?): List<ObjectiveProgress> {
    if (text == null) return emptyList()
    val out = ArrayList<ObjectiveProgress>()
    for ((id, value) in ownCompletions()) {
        val objective = text.objectives[id] ?: continue
        if (isSkip(objective)) continue
        val count = objective.count
        out += ObjectiveProgress(
            id = id,
            value = when {
                count == null -> value
                count <= 1 -> if (value >= 1) 1 else 0
                else -> value.coerceIn(0, count)
            },
            needed = count
        )
    }
    return out
}

/**
 * The label of one quest row: the words when they arrived, and the template id
 * when they did not. A quest of his profile always keeps a row, so no quest can
 * vanish from the list because one read failed.
 */
fun QuestProgress.rowLabel(text: QuestText?): String =
    text?.rowText()?.takeIf { it.isNotBlank() } ?: templateId

/**
 * The stage a multi-stage quest is on, in words: `Stage 2 of 3.`
 *
 * Only Epic's own numbers are used. A quest whose objectives carry no stage is
 * not a multi-stage quest here, so no stage is invented and stage one is never
 * said for a quest that does not name it.
 */
fun QuestText.stageLine(): String? {
    val first = objectives.values.firstOrNull { (it.stage ?: 0) > 0 } ?: return null
    val stage = first.stage ?: return null
    val max = first.maxStage
    return if (max != null && max > stage) "Stage $stage of $max." else "Stage $stage."
}

/**
 * An objective the row does not count: a hidden "impossible" one, or one with a
 * count of 0 or less. A count the text did not give is not skipped; it is
 * unknown, and the row says so.
 */
private fun isSkip(objective: QuestObjective): Boolean =
    isSkippedId(objective.id) || (objective.count?.let { it <= 0 } == true)

/** The id of a hidden objective, which is not progress a player can make. */
private fun isSkippedId(id: String): Boolean = id.endsWith("_impossible", ignoreCase = true)
