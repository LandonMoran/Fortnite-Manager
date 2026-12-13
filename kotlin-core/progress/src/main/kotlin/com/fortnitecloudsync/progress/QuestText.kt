package com.fortnitecloudsync.progress

import com.fortnitecloudsync.eosparties.EpicUserAgent
import com.fortnitecloudsync.eosparties.Json
import com.fortnitecloudsync.eosparties.PartyException
import com.fortnitecloudsync.eosparties.PartyRequest
import com.fortnitecloudsync.eosparties.PartyTransport
import java.util.Locale

// One objective in a quest.
data class QuestObjective(val id: String, val description: String, val count: Int)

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
data class ObjectiveProgress(val id: String, val value: Int, val needed: Int)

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
    private val log: (String) -> Unit = {}
) {

    /** template id, in any case and with or without `Quest:`, -> its words. */
    private val cache = HashMap<String, QuestText>()
    private val failed = HashSet<String>()
    private var listLoaded = false
    private var listFailed = false

    fun url(templateId: String): String =
        baseUrl.trimEnd('/') + "/v1/quests/" + templateId + "?lang=en"

    /** The one route for every quest at once. */
    fun listUrl(): String = baseUrl.trimEnd('/') + "/v1/quests?lang=en"

    /** The text already read, without a call. */
    fun cached(templateId: String): QuestText? = cache[key(templateId)]

    /**
     * Read the whole list once. True when the list was read; a failed list is
     * not asked again, so a live screen does not send the same failed read every
     * minute.
     */
    fun fetchAll(): Boolean {
        if (listLoaded) return true
        if (listFailed) return false
        val response = try {
            transport.send(
                PartyRequest(
                    method = "GET",
                    url = listUrl(),
                    headers = mapOf(
                        "Accept" to "application/json",
                        "User-Agent" to userAgent
                    ),
                    body = null
                )
            )
        } catch (e: Exception) {
            log("Quest text: the list did not answer.")
            listFailed = true
            return false
        }
        if (!response.isSuccess) {
            val code = PartyException.epicErrorCode(response.body)
            val codePart = if (code.isNullOrBlank()) "" else " [$code]"
            log("Quest text: the list failed (HTTP ${response.status})$codePart.")
            listFailed = true
            return false
        }
        val parsed = parseAll(response.body) ?: run {
            log("Quest text: the list answer carried no quests.")
            listFailed = true
            return false
        }
        cache.putAll(parsed)
        listLoaded = true
        return true
    }

    /** The text, or null when the read failed or the quest has none. */
    fun fetch(templateId: String): QuestText? {
        val key = key(templateId)
        cache[key]?.let { return it }
        if (key in failed) return null
        val response = try {
            transport.send(
                PartyRequest(
                    method = "GET",
                    url = url(templateId),
                    headers = mapOf(
                        "Accept" to "application/json",
                        "User-Agent" to userAgent
                    ),
                    body = null
                )
            )
        } catch (e: Exception) {
            failed.add(key)
            return null
        }
        if (!response.isSuccess) {
            failed.add(key)
            return null
        }
        val text = parse(response.body) ?: run {
            failed.add(key)
            return null
        }
        cache[key] = text
        return text
    }

    companion object {
        const val DEFAULT_BASE_URL = "https://prod.fn-api.cc"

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
                val quest = Json.mapOrNull(raw) ?: continue
                val text = read(quest) ?: continue
                out[key(id)] = text
            }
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
            return read(root)
        }

        private fun read(root: Map<String, Any?>): QuestText? {
            val name = plain(Json.text(root["name"]).orEmpty())
            val description = plain(Json.text(root["description"]).orEmpty())
            val objectives = LinkedHashMap<String, QuestObjective>()
            for ((id, raw) in Json.mapOrNull(root["objectives"]).orEmpty()) {
                val objective = Json.mapOrNull(raw) ?: continue
                objectives[id] = QuestObjective(
                    id = id,
                    description = plain(Json.text(objective["description"]).orEmpty()),
                    count = Numbers.int(objective["count"]) ?: 1
                )
            }
            // A quest with no words at all is not a row's text. A quest whose
            // objectives carry the words is still read.
            if (name.isBlank() && description.isBlank() &&
                objectives.values.none { it.description.isNotBlank() }
            ) {
                return null
            }
            return QuestText(
                name = name,
                description = description,
                objectives = objectives,
                tags = Json.listOrNull(root["tags"]).orEmpty().mapNotNull { Json.text(it) },
                subtype = Json.text(root["subtype"]).orEmpty()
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
            target += objective.count
            done += if (objective.count <= 1) {
                if (value >= 1) 1 else 0
            } else {
                value.coerceIn(0, objective.count)
            }
        }
        if (target <= 0) return null
        return QuestTarget(done.coerceIn(0, target), target)
    }

    // Nothing recorded yet: the target is known from the text alone.
    val targets = text.objectives.values.filter { !isSkip(it) }
    if (targets.isEmpty()) return null
    return QuestTarget(0, targets.sumOf { it.count })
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
    return targetOf(text)?.line()
}

/** The objectives of this quest that the profile names and the text counts. */
fun QuestProgress.objectives(text: QuestText?): List<ObjectiveProgress> {
    if (text == null) return emptyList()
    val out = ArrayList<ObjectiveProgress>()
    for ((id, value) in ownCompletions()) {
        val objective = text.objectives[id] ?: continue
        if (isSkip(objective)) continue
        out += ObjectiveProgress(
            id = id,
            value = if (objective.count <= 1) {
                if (value >= 1) 1 else 0
            } else {
                value.coerceIn(0, objective.count)
            },
            needed = objective.count
        )
    }
    return out
}

/** An objective with no count, or the hidden "impossible" one a quest carries. */
private fun isSkip(objective: QuestObjective): Boolean =
    objective.count <= 0 || isSkippedId(objective.id)

/** The id of a hidden objective, which is not progress a player can make. */
private fun isSkippedId(id: String): Boolean = id.endsWith("_impossible", ignoreCase = true)
