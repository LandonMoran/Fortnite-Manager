package com.fortnitecloudsync.progress

import java.time.Instant
import java.util.Locale

/**
 * The groups the Quests section shows under "By group", in the order it shows
 * them. Only a group that holds at least one quest is drawn.
 *
 * The marks are read from the quest's own data: its `bucket`, the template id of
 * its challenge bundle, its template id, and the text service's tags, name and
 * description. No group is invented and no quest is moved out of the list.
 */
enum class QuestCategory(val label: String) {
    BATTLE_PASS("Battle Pass"),
    STORY("Story"),
    MAP_MASTERY("Map Mastery"),
    RELOAD_MASTERY("Reload map mastery"),
    WEEKLY("Weekly"),
    CREATIVE_WEEKLY("Creative weekly"),
    MOBILE_APP("Mobile app"),
    SPRITE("Sprite and mastery"),
    EVENTS("Events"),
    OTHER("Other")
}

/** Where a quest is played, for the "Where you play" filter. */
enum class QuestPlace(val label: String) {
    BATTLE_ROYALE("Battle Royale"),
    RELOAD("Reload"),
    BLITZ("Blitz"),
    SURF_CITY("Surf City"),
    SQUID_GROUNDS("Squid Grounds"),
    SPRINGFIELD("Springfield"),
    OTHER("Other places")
}

/**
 * The seven filters, in the order the one control reads them out.
 *
 * The stored choice is the enum name, so a change to the spoken words does not
 * lose his choice.
 */
enum class QuestFilter(val spoken: String) {
    CLOSEST_TO_DONE("Closest to done"),
    MOST_XP_FIRST("Most XP first"),
    BY_GROUP("By group"),
    ONLY_STARTED("Only started"),
    NOT_STARTED("Not started"),
    WHERE_YOU_PLAY("Where you play"),
    RESETS_SOON("Resets soon");

    companion object {
        /** The filter the screen starts with, and falls back to. */
        val default: QuestFilter = CLOSEST_TO_DONE

        fun of(name: String?): QuestFilter =
            values().firstOrNull { it.name == name } ?: default

        fun ofSpoken(text: String?): QuestFilter =
            values().firstOrNull { it.spoken == text } ?: default

        /** The seven spoken names, in the control's order. */
        fun labels(): List<String> = values().map { it.spoken }
    }
}

/** How often a quest resets, as far as its own data says. */
enum class QuestRhythm { DAILY, WEEKLY, NONE }

/**
 * How much of a quest's target is filled.
 *
 * An objective whose `count` is above 1 is a count and adds up. An objective
 * whose `count` is 1 is a step, so it is done or not done, never "3 of 1".
 */
data class QuestTarget(val done: Int, val target: Int) {

    val complete: Boolean get() = target > 0 && done >= target

    val fraction: Double get() = if (target <= 0) 0.0 else filled.toDouble() / target

    /** `1,358 of 2,000`. A plain fraction, the way a progress bar reads. */
    fun line(): String =
        ProgressText.grouped(filled) + " of " + ProgressText.grouped(target)

    private val filled: Int get() = done.coerceIn(0, target)
}

/**
 * One quest with the three things the filters need: where it belongs, how much
 * of its target is filled, and what it pays.
 *
 * Nothing is dropped here. A quest with no text, no target or no XP is still an
 * entry; it only says less.
 */
data class QuestEntry(
    val quest: QuestProgress,
    val text: QuestText?,
    val xp: Int?,
    val category: QuestCategory,
    val place: QuestPlace
) {
    val templateId: String get() = quest.templateId

    val claimed: Boolean get() = quest.claimed

    /** The target from the text service, or null when no target is known. */
    fun target(): QuestTarget? = quest.targetOf(text)

    /**
     * The words for the row: the objective's description, else the quest's
     * description, else its friendly name. A template name is not words.
     */
    val description: String?
        get() = text?.rowText()

    /**
     * The label the row shows. A quest whose words have not arrived says its
     * template id, so the row is never blank and never invented.
     */
    val label: String
        get() = description?.takeIf { it.isNotBlank() } ?: templateId

    /** True when the quest is done: claimed by him, or at its target. */
    val complete: Boolean get() = claimed || target()?.complete == true

    /** The share of the target filled, or null when the target is not known. */
    val fraction: Double? get() = target()?.fraction

    val rhythm: QuestRhythm
        get() {
            val data = searchText()
            return when {
                data.contains("daily") || data.contains("dailies") -> QuestRhythm.DAILY
                category == QuestCategory.WEEKLY ||
                    category == QuestCategory.CREATIVE_WEEKLY ||
                    data.contains("weekly") -> QuestRhythm.WEEKLY
                else -> QuestRhythm.NONE
            }
        }

    /** The reset time Epic stored, in epoch milliseconds. "max" is no reset. */
    val expiryMs: Long?
        get() {
            val value = quest.expiry?.trim().orEmpty()
            if (value.isEmpty() || value.equals("max", ignoreCase = true)) return null
            return runCatching { Instant.parse(value).toEpochMilli() }.getOrNull()
        }

    /** True when the text named an objective with no count: no target can be said. */
    val countUnknown: Boolean get() = quest.countUnknown(text)

    /** The one sentence the row says. A multi-stage quest names its stage. */
    fun sentence(): String =
        QuestSentence.of(description, target(), xp, claimed, text?.stageLine(), countUnknown)

    /** Every word the group, place and reset rules may read, in lower case. */
    fun searchText(): String {
        val words = text
        return (listOfNotNull(quest.bucket, quest.templateId, words?.name, words?.description) +
            words?.tags.orEmpty())
            .joinToString(" ")
            .lowercase(Locale.US)
    }
}

/** The group and the place a quest's own data names. */
object QuestCategories {

    fun of(
        bucket: String?,
        bundleTemplate: String?,
        templateId: String,
        text: QuestText?
    ): QuestCategory {
        val data = (
            listOfNotNull(bucket, bundleTemplate, templateId, text?.name, text?.description) +
                text?.tags.orEmpty()
            ).joinToString(" ").lowercase(Locale.US)

        return when {
            // Creative is read before Weekly: a weekly creative quest is Creative weekly.
            data.contains("creative") -> QuestCategory.CREATIVE_WEEKLY
            data.contains("reload") && data.contains("mastery") -> QuestCategory.RELOAD_MASTERY
            data.contains("mobile") || data.contains("mobileapp") -> QuestCategory.MOBILE_APP
            data.contains("sprite") -> QuestCategory.SPRITE
            data.contains("mapmastery") || data.contains("map_mastery") ||
                data.contains("map mastery") -> QuestCategory.MAP_MASTERY
            // Only the quest's own Battle Pass marks count. A quest whose text
            // happens to hold the word `character` is not a Battle Pass quest.
            data.contains("battlepass") || data.contains("bpquests") ||
                data.contains("_bp_") || data.contains("s44_bp") -> QuestCategory.BATTLE_PASS
            data.contains("story") || data.contains("narrative") -> QuestCategory.STORY
            data.contains("weekly") -> QuestCategory.WEEKLY
            // A mastery quest that names no map is a sprite or mastery quest.
            data.contains("mastery") -> QuestCategory.SPRITE
            data.contains("event") || data.contains("bonusgoal") ||
                data.contains("ff_ev") || data.contains("_ev_") -> QuestCategory.EVENTS
            else -> QuestCategory.OTHER
        }
    }
}

/** The place a quest's own data names. A known island is said by its name. */
object QuestPlaces {

    fun of(
        bucket: String?,
        bundleTemplate: String?,
        templateId: String,
        text: QuestText?
    ): QuestPlace {
        val data = (
            listOfNotNull(bucket, bundleTemplate, templateId, text?.name, text?.description) +
                text?.tags.orEmpty()
            ).joinToString(" ").lowercase(Locale.US)

        return when {
            data.contains("surfcity") || data.contains("surf_city") ||
                data.contains("surf city") -> QuestPlace.SURF_CITY
            data.contains("squidgrounds") || data.contains("squid_grounds") ||
                data.contains("squid grounds") -> QuestPlace.SQUID_GROUNDS
            data.contains("springfield") -> QuestPlace.SPRINGFIELD
            data.contains("reload") -> QuestPlace.RELOAD
            data.contains("blitz") -> QuestPlace.BLITZ
            data.contains("battleroyale") || data.contains("_br_") ||
                data.contains("br_") -> QuestPlace.BATTLE_ROYALE
            else -> QuestPlace.OTHER
        }
    }
}

/** Builds one entry per quest in the profile. Nothing is dropped. */
object QuestCatalogue {

    fun entries(
        progress: AthenaProgress?,
        texts: (String) -> QuestText?,
        xp: Map<String, Int>?,
        log: (String) -> Unit = {},
        /** Kept so an older caller still compiles. A row is never dropped now. */
        dropWithoutText: Boolean = true
    ): List<QuestEntry> {
        val source = progress ?: return emptyList()
        return source.quests.map { quest ->
            val text = texts(quest.templateId)
            if (text?.rowText().isNullOrBlank()) {
                // No objective, no description and no name. The quest is still
                // one of his, so the row stays under its template id and that
                // id goes to the log, so it can be found.
                log("Quest text: no words for ${quest.templateId}, so the row says its template id.")
            }
            val bundle = quest.bundleTemplate(source.bundles)
            QuestEntry(
                quest = quest,
                text = text,
                xp = SeasonXpApi.of(xp, quest.templateId),
                category = QuestCategories.of(quest.bucket, bundle, quest.templateId, text),
                place = QuestPlaces.of(quest.bucket, bundle, quest.templateId, text)
            )
        }
    }
}

/**
 * The filters. Each one only shortens or reorders the entries it is given; the
 * rows it returns are always rows that came from the profile.
 */
object QuestFilters {

    /**
     * The window is the app's own rule, not a value from Epic: a weekly or daily
     * quest due inside this window is "soon". No reset time is ever stated
     * unless Epic's own `expiry_time` gave it.
     */
    const val RESET_WINDOW_MS = 48L * 60L * 60L * 1000L

    /** The words that name the rule as the app's own, never as Epic's. */
    const val RESET_RULE = "Resets soon, meaning due within two days, by this app's own rule."

    /** A list older than this is said to be old, not only dated. */
    const val OLD_AFTER_MS = 120_000L

    fun sections(entries: List<QuestEntry>, filter: QuestFilter, now: Long): List<QuestGroupRows> {
        if (entries.isEmpty()) return emptyList()
        return when (filter) {
            QuestFilter.CLOSEST_TO_DONE -> flat(closestOrder(entries))

            QuestFilter.MOST_XP_FIRST -> flat(
                entries.sortedWith(
                    compareByDescending<QuestEntry> { it.xp ?: -1 }
                        .thenBy { if (it.claimed) 1 else 0 }
                        .thenByDescending { it.fraction ?: -1.0 }
                        .thenBy { it.templateId.lowercase(Locale.US) }
                )
            )

            QuestFilter.BY_GROUP -> QuestCategory.values().mapNotNull { category ->
                val rows = closestOrder(entries.filter { it.category == category })
                if (rows.isEmpty()) null else section(category.label, rows)
            }

            QuestFilter.ONLY_STARTED -> flat(closestOrder(entries.filter { isStarted(it) }))

            QuestFilter.NOT_STARTED -> flat(closestOrder(entries.filter { isNotStarted(it) }))

            QuestFilter.WHERE_YOU_PLAY -> QuestPlace.values().mapNotNull { place ->
                val rows = closestOrder(entries.filter { it.place == place })
                if (rows.isEmpty()) null else section(place.label, rows)
            }

            // The heading carries the real reset time from the profile, so the
            // section never claims a made-up number of hours.
            QuestFilter.RESETS_SOON -> resetsSection(entries, now)
        }
    }

    /** `298 quests.` The whole list, before any filter shortens it. */
    fun totalLine(total: Int): String =
        if (total == 1) "1 quest." else "$total quests."

    /** The line under the filter: what is shown, or that nothing matches. */
    fun resultLine(filter: QuestFilter, count: Int): String = when {
        count == 0 && filter == QuestFilter.RESETS_SOON ->
            "No weekly or daily quests are due within two days, by this app's own rule."
        count == 0 -> "No quests match " + filter.spoken + "."
        count == 1 -> filter.spoken + ". 1 quest."
        else -> filter.spoken + ". $count quests."
    }

    /**
     * The first quest that resets inside the window, in epoch milliseconds, from
     * the profile's own `expiry_time`. Null means none does.
     */
    fun soonestReset(entries: List<QuestEntry>, now: Long): Long? =
        resetsSoon(entries, now).mapNotNull { it.expiryMs }.minOrNull()

    /**
     * `The first resets in 6 hours.` The real time left, from `expiry_time`.
     * Never a typed-in number of hours.
     */
    fun resetInText(at: Long, now: Long): String {
        val left = (at - now).coerceAtLeast(0L)
        val minutes = left / 60_000L
        val body = when {
            minutes < 1L -> "less than a minute"
            minutes == 1L -> "1 minute"
            minutes < 60L -> "$minutes minutes"
            minutes < 120L -> "1 hour"
            minutes < 2880L -> "${minutes / 60L} hours"
            else -> "${minutes / 1440L} days"
        }
        return "The first resets in $body."
    }

    /**
     * When the progress numbers were last read: `Read 4 minutes ago.`
     *
     * A number with no age is a number he cannot trust, so an old read always
     * carries its age. Empty before the first read.
     */
    fun readAgeText(now: Long, readAt: Long): String {
        if (readAt <= 0L) return ""
        val seconds = ((now - readAt).coerceAtLeast(0L)) / 1000L
        return when {
            seconds < 60L -> "Read less than a minute ago."
            seconds < 120L -> "Read 1 minute ago."
            seconds < 3600L -> "Read " + (seconds / 60L) + " minutes ago."
            seconds < 7200L -> "Read 1 hour ago."
            else -> "Read " + (seconds / 3600L) + " hours ago."
        }
    }

    private fun resetsSection(entries: List<QuestEntry>, now: Long): List<QuestGroupRows> {
        val rows = resetsSoon(entries, now)
        if (rows.isEmpty()) return emptyList()
        val name = soonestReset(entries, now)
            ?.let { RESET_RULE + " " + resetInText(it, now) }
            ?: RESET_RULE
        return listOf(section(name, rows))
    }

    /**
     * `Updated 1 minute ago.` A list older than [OLD_AFTER_MS] says it is old
     * before the age, so an old list is never shown as if it were fresh.
     */
    fun ageText(now: Long, updatedAt: Long): String {
        if (updatedAt <= 0L) return ""
        val seconds = ((now - updatedAt).coerceAtLeast(0L)) / 1000L
        val body = when {
            seconds < 60L -> "Updated less than a minute ago."
            seconds < 120L -> "Updated 1 minute ago."
            seconds < 3600L -> "Updated " + (seconds / 60L) + " minutes ago."
            seconds < 7200L -> "Updated 1 hour ago."
            else -> "Updated " + (seconds / 3600L) + " hours ago."
        }
        val ageMs = now - updatedAt
        return if (ageMs >= OLD_AFTER_MS) "This list is old. $body" else body
    }

    private fun flat(entries: List<QuestEntry>): List<QuestGroupRows> =
        if (entries.isEmpty()) emptyList() else listOf(section("", entries))

    private fun section(name: String, entries: List<QuestEntry>): QuestGroupRows =
        QuestGroupRows(name, entries.map { QuestRow(it.templateId, it.sentence()) })

    /**
     * Highest share of the target first. A quest he can still finish comes before
     * a done one, because a done quest is not close: it is finished. A quest
     * whose target is not known has no share, so it goes last.
     */
    private fun closestOrder(entries: List<QuestEntry>): List<QuestEntry> =
        entries.sortedWith(
            compareBy<QuestEntry> {
                when {
                    it.fraction == null -> 2
                    it.complete -> 1
                    else -> 0
                }
            }
                .thenByDescending { it.fraction ?: -1.0 }
                .thenBy { it.templateId.lowercase(Locale.US) }
        )

    private fun isStarted(entry: QuestEntry): Boolean {
        if (entry.claimed) return false
        // Any completion above zero is a start, whether or not the quest text
        // has arrived to give it a target.
        val own = entry.quest.ownCompletions()
            .filterKeys { !it.endsWith("_impossible", ignoreCase = true) }
            .values.sum()
        if (own > 0) return true
        val target = entry.target() ?: return false
        return target.done > 0 && target.done < target.target
    }

    private fun isNotStarted(entry: QuestEntry): Boolean {
        if (entry.claimed) return false
        val own = entry.quest.ownCompletions()
            .filterKeys { !it.endsWith("_impossible", ignoreCase = true) }
            .values.sum()
        return own == 0 && (entry.target()?.done ?: 0) == 0
    }

    private fun resetsSoon(entries: List<QuestEntry>, now: Long): List<QuestEntry> =
        entries
            .filter { entry ->
                entry.rhythm != QuestRhythm.NONE &&
                    !entry.claimed &&
                    entry.target()?.complete != true
            }
            .mapNotNull { entry ->
                val at = entry.expiryMs ?: return@mapNotNull null
                val left = at - now
                if (left <= 0L || left > RESET_WINDOW_MS) null else entry to at
            }
            .sortedBy { it.second }
            .map { it.first }
}

/** One group of rows, ready for the screen. An empty name draws no heading. */
data class QuestGroupRows(val name: String, val rows: List<QuestRow>)

/** One row: the quest and the one sentence a reader hears for it. */
data class QuestRow(val templateId: String, val sentence: String)

/**
 * The one sentence a quest row says, in the order he asked for: the quest text,
 * then its progress as a plain fraction such as `3 of 5`, then `Completed` once
 * it is done, then the XP. A done quest keeps its fraction, `5 of 5`.
 *
 * A quest whose target is not known says no fraction and no guess. A quest that
 * pays no XP says nothing about XP. No id or template name is read.
 *
 * A quest has no claim step: Epic pays the XP when the quest is finished, so a
 * row never says claimed or not claimed.
 */
/** Objective text first, then the quest description, then a word-like name. */
fun QuestText.rowText(): String? {
    val objective = objectives.values
        .firstOrNull { it.description.isNotBlank() }
        ?.description
    if (!objective.isNullOrBlank()) return objective
    if (description.isNotBlank()) return description
    return QuestSentence.words(name)
}

/** True when a row can say words after all three places were tried. */
fun QuestText.hasRowText(): Boolean = !rowText().isNullOrBlank()

object QuestSentence {

    /** Said for a quest whose text has not been read yet. */
    const val READING = "Reading quest text"

    /** Said when the text service answered but the quest has no description. */
    const val NO_TEXT = "No quest text yet"

    fun reading(): String = "Quest. $READING."

    /**
     * Said instead of a fraction when the text named no count. The row never
     * says `1 of 1`: a target the app was not sent is not a target.
     */
    const val COUNT_NOT_KNOWN = "The count is not known"

    fun of(
        description: String?,
        target: QuestTarget?,
        xp: Int?,
        claimed: Boolean,
        /** `Stage 2 of 3.`, from Epic's own numbers, or null when there is none. */
        stage: String? = null,
        /** True when the text gave no count, so the row says it is not known. */
        countUnknown: Boolean = false
    ): String {
        val parts = ArrayList<String>(6)
        val head = (description?.takeIf { it.isNotBlank() } ?: NO_TEXT)
            .trim()
            .trimEnd('.')
            .ifBlank { NO_TEXT }
        parts.add(head)
        stage?.takeIf { it.isNotBlank() }?.let { parts.add(it.trim().trimEnd('.')) }
        // The count as a progress bar reads it. A done quest keeps its 5 of 5.
        if (target != null) parts.add(target.line())
        if (target == null && countUnknown) parts.add(COUNT_NOT_KNOWN)
        if (claimed || target?.complete == true) parts.add("Completed")
        // A quest that pays no XP says nothing about XP, and 0 is never said.
        xp?.takeIf { it > 0 }?.let { parts.add(SeasonXpText.amount(it)) }
        return parts.joinToString(". ") + "."
    }

    fun of(entry: QuestEntry): String =
        of(entry.description, entry.target(), entry.xp, entry.claimed, entry.text?.stageLine(), entry.countUnknown)

    /** `Damage opponents beyond 50 meters is complete.` Said once, on a live read. */
    fun completion(description: String?): String {
        val head = (description?.takeIf { it.isNotBlank() } ?: "A quest")
            .trim()
            .trimEnd('.')
            .ifBlank { "A quest" }
        return "$head is complete."
    }

    /**
     * Epic's `name` is often a template name, such as `Quest_S44_BP_BR_C1_04`,
     * which is not words a person reads. Only a name with spaces and no
     * underscores is used as the description.
     */
    fun words(name: String?): String? {
        val value = name?.trim().orEmpty()
        if (value.isEmpty()) return null
        if (value.contains('_') || !value.contains(' ')) return null
        return value
    }
}
