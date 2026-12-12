package com.fortnitecloudsync.progress

import com.fortnitecloudsync.eosparties.EpicUserAgent
import com.fortnitecloudsync.eosparties.Json
import com.fortnitecloudsync.eosparties.PartyRequest
import com.fortnitecloudsync.eosparties.PartyTransport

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
 *   GET https://prod.fn-api.cc/v1/quests/{templateId}?lang=en
 *
 * The answer carries the name, the description and one `count` per objective.
 * That count is the only place the number a quest must reach comes from: Epic's
 * own profile holds the progress but never the target.
 *
 * There are several hundred quests, so a page is read only when a row needs it
 * and the answer is kept for the session. A failed read answers null, and the
 * screen then says "progress not available" instead of a made-up number.
 *
 * The answer is data. Nothing in it is ever run or followed.
 */
class QuestTextApi(
    private val transport: PartyTransport,
    private val baseUrl: String = DEFAULT_BASE_URL,
    private val userAgent: String = EpicUserAgent.VALUE
) {

    private val cache = HashMap<String, QuestText>()
    private val failed = HashSet<String>()

    fun url(templateId: String): String = baseUrl.trimEnd('/') + "/v1/quests/" + templateId + "?lang=en"

    /** The text already read, without a call. */
    fun cached(templateId: String): QuestText? = cache[templateId]

    /** The text, or null when the read failed or the quest has none. */
    fun fetch(templateId: String): QuestText? {
        cache[templateId]?.let { return it }
        if (templateId in failed) return null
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
            failed.add(templateId)
            return null
        }
        if (!response.isSuccess) {
            failed.add(templateId)
            return null
        }
        val text = parse(response.body) ?: run {
            failed.add(templateId)
            return null
        }
        cache[templateId] = text
        return text
    }

    companion object {
        const val DEFAULT_BASE_URL = "https://prod.fn-api.cc"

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
            val name = plain(Json.text(root["name"]).orEmpty())
            val description = plain(Json.text(root["description"]).orEmpty())
            if (name.isBlank() && description.isBlank()) return null
            val objectives = LinkedHashMap<String, QuestObjective>()
            for ((id, raw) in Json.mapOrNull(root["objectives"]).orEmpty()) {
                val objective = Json.mapOrNull(raw) ?: continue
                objectives[id] = QuestObjective(
                    id = id,
                    description = plain(Json.text(objective["description"]).orEmpty()),
                    count = Numbers.int(objective["count"]) ?: 1
                )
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

/** The objectives of this quest that the profile names and the text counts. */
fun QuestProgress.objectives(text: QuestText?): List<ObjectiveProgress> {
    if (text == null) return emptyList()
    val out = ArrayList<ObjectiveProgress>()
    for ((id, value) in ownCompletions()) {
        val objective = text.objectives[id] ?: continue
        if (isSkip(objective)) continue
        out += ObjectiveProgress(
            id = id,
            value = value.coerceIn(0, objective.count),
            needed = objective.count
        )
    }
    return out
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

    val named = ownCompletions().filterKeys { !isSkippedId(it) }
    if (named.isNotEmpty()) {
        if (text == null) return null
        var now = 0
        var needed = 0
        for ((id, value) in named) {
            val objective = text.objectives[id] ?: return null
            if (objective.count <= 0) return null
            now += value.coerceIn(0, objective.count)
            needed += objective.count
        }
        if (needed <= 0) return null
        return ProgressText.progress(now, needed)
    }

    // Nothing recorded yet: the target is known from the text alone, so the
    // line is "0 of <target>".
    val targets = usefulObjectives(text)
    if (targets.isEmpty()) return null
    return ProgressText.progress(0, targets.sumOf { it.count })
}

/** The objectives a player can actually work on. */
private fun usefulObjectives(text: QuestText?): List<QuestObjective> =
    text?.objectives?.values?.filter { !isSkip(it) }.orEmpty()

/** An objective with no count, or the hidden "impossible" one a quest carries. */
private fun isSkip(objective: QuestObjective): Boolean =
    objective.count <= 0 || isSkippedId(objective.id)

/** The id of a hidden objective, which is not progress a player can make. */
private fun isSkippedId(id: String): Boolean = id.endsWith("_impossible", ignoreCase = true)
