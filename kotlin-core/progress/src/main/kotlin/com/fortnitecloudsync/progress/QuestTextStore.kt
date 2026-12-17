package com.fortnitecloudsync.progress

import com.fortnitecloudsync.eosparties.Json
import java.io.File

/**
 * Where the joined quest text waits between launches.
 *
 * The whole-list read is one 9 MB answer. When it works, the words are kept on
 * the phone, so the next start draws real rows before the network is asked
 * again, and a failed list read still leaves the rows he already had.
 *
 * The store holds words only: a quest name, a description, an objective
 * description and a count. It holds no token, no account id and no secret.
 */
interface QuestTextStore {

    fun read(): Map<String, QuestText>

    fun write(texts: Map<String, QuestText>)
}

/** A store that keeps nothing, for a caller that does not want a cache. */
object NoQuestTextStore : QuestTextStore {

    override fun read(): Map<String, QuestText> = emptyMap()

    override fun write(texts: Map<String, QuestText>) = Unit
}

/** A store in memory, for tests. */
class MemoryQuestTextStore(initial: Map<String, QuestText> = emptyMap()) : QuestTextStore {

    private var saved: Map<String, QuestText> = initial

    var writes: Int = 0
        private set

    override fun read(): Map<String, QuestText> = saved

    override fun write(texts: Map<String, QuestText>) {
        saved = texts
        writes += 1
    }
}

/**
 * The real store: one JSON file in the app's private files folder.
 *
 * A write goes to a temporary file first and is then renamed, so a process that
 * stops in the middle never leaves half a file behind. A file that cannot be
 * read is treated as no cache; nothing is ever said to him about it.
 */
class FileQuestTextStore(private val file: File) : QuestTextStore {

    override fun read(): Map<String, QuestText> {
        if (!file.isFile || file.length() == 0L) return emptyMap()
        val body = runCatching { file.readText() }.getOrNull() ?: return emptyMap()
        return runCatching { decode(body) }.getOrDefault(emptyMap())
    }

    override fun write(texts: Map<String, QuestText>) {
        if (texts.isEmpty()) return
        val body = runCatching { encode(texts) }.getOrNull() ?: return
        runCatching {
            file.parentFile?.mkdirs()
            val temp = File(file.parentFile, file.name + ".new")
            temp.writeText(body)
            if (file.exists()) file.delete()
            if (!temp.renameTo(file)) {
                file.writeText(body)
                temp.delete()
            }
        }
    }

    companion object {

        fun encode(texts: Map<String, QuestText>): String {
            val quests = LinkedHashMap<String, Any?>()
            for ((key, text) in texts) {
                val objectives = LinkedHashMap<String, Any?>()
                for ((id, objective) in text.objectives) {
                    objectives[id] = linkedMapOf<String, Any?>(
                        "d" to objective.description,
                        "c" to objective.count,
                        "st" to objective.stage,
                        "ms" to objective.maxStage
                    )
                }
                quests[key] = linkedMapOf<String, Any?>(
                    "n" to text.name,
                    "d" to text.description,
                    "s" to text.subtype,
                    "t" to text.tags,
                    "o" to objectives
                )
            }
            return Json.write(linkedMapOf<String, Any?>("version" to 1, "quests" to quests))
        }

        fun decode(body: String): Map<String, QuestText> {
            val root = Json.mapOrNull(Json.parse(body)) ?: return emptyMap()
            val quests = Json.mapOrNull(root["quests"]) ?: return emptyMap()
            val out = LinkedHashMap<String, QuestText>()
            for ((key, raw) in quests) {
                val record = Json.mapOrNull(raw) ?: continue
                val objectives = LinkedHashMap<String, QuestObjective>()
                for ((id, item) in Json.mapOrNull(record["o"]).orEmpty()) {
                    val objective = Json.mapOrNull(item) ?: continue
                    objectives[id] = QuestObjective(
                        id = id,
                        description = Json.text(objective["d"]).orEmpty(),
                        // A cached count the record did not hold stays unknown.
                        count = Numbers.int(objective["c"]),
                        stage = Numbers.int(objective["st"]),
                        maxStage = Numbers.int(objective["ms"])
                    )
                }
                out[key] = QuestText(
                    name = Json.text(record["n"]).orEmpty(),
                    description = Json.text(record["d"]).orEmpty(),
                    objectives = objectives,
                    tags = Json.listOrNull(record["t"]).orEmpty().mapNotNull { Json.text(it) },
                    subtype = Json.text(record["s"]).orEmpty()
                )
            }
            return out
        }
    }
}
