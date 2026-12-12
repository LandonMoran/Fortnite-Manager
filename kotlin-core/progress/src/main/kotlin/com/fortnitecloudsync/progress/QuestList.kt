package com.fortnitecloudsync.progress

/**
 * The groups the Battle Pass quest list uses, in the order it shows them.
 *
 * The names are the words a reader hears for a group heading.
 */
enum class QuestGroup(val label: String) {
    BATTLE_PASS("Battle Pass"),
    WEEKLY("Weekly"),
    STORY("Story"),
    MILESTONE("Milestone"),
    EVENT("Event"),
    DAILY("Daily"),
    CREATIVE("Creative"),
    OTHER("Other")
}

/** One group and the quests in it, in the profile's own order. */
data class QuestSection(val group: QuestGroup, val quests: List<QuestProgress>)

/** One row: the quest and the one sentence a reader hears for it. */
data class QuestRow(val templateId: String, val sentence: String)

/** One group of rows, ready for the screen. */
data class QuestGroupRows(val name: String, val rows: List<QuestRow>)

/**
 * Which group a quest belongs to.
 *
 * The quest's own data is read first: its `bucket`, then the template id of its
 * `ChallengeBundle:` item. Only when neither names a group are the words of the
 * quest's template id read. A quest that matches nothing is Other. No word is
 * invented: every mark below comes from the live profile or from the quest text.
 */
object QuestGroups {

    fun of(quest: QuestProgress, bundleTemplate: String?): QuestGroup =
        of(quest.bucket, bundleTemplate, quest.templateId)

    fun of(bucket: String?, bundleTemplate: String?, templateId: String): QuestGroup {
        val data = listOfNotNull(bucket, bundleTemplate).joinToString(" ")
        val name = templateId.removePrefix(QuestGroups.QUEST_PREFIX)
        return (if (data.isBlank()) null else match(data)) ?: match(name) ?: QuestGroup.OTHER
    }

    /** Only the groups that hold at least one quest, in screen order. */
    fun sections(quests: List<QuestProgress>, bundles: Map<String, String>): List<QuestSection> =
        QuestGroup.values()
            .map { group ->
                QuestSection(
                    group = group,
                    quests = quests.filter { of(it, it.bundleTemplate(bundles)) == group }
                )
            }
            .filter { it.quests.isNotEmpty() }

    const val QUEST_PREFIX = "Quest:"

    /**
     * The marks, in this order. Creative is read before Weekly, because a
     * `weeklycreative` quest is a Creative quest that happens to be weekly.
     */
    private fun match(text: String): QuestGroup? {
        val t = text.lowercase()
        return when {
            t.contains("creative") -> QuestGroup.CREATIVE
            t.contains("battlepass") || t.contains("bpquests") ||
                t.contains("_bp_") || t.contains("s44_bp") -> QuestGroup.BATTLE_PASS
            t.contains("story") || t.contains("narrative") -> QuestGroup.STORY
            t.contains("milestone") -> QuestGroup.MILESTONE
            t.contains("bonusgoal") || t.contains("ff_ev") ||
                t.contains("_ev_") || t.contains("quest_ev_") -> QuestGroup.EVENT
            t.contains("weekly") -> QuestGroup.WEEKLY
            t.contains("daily") || t.contains("dailies") -> QuestGroup.DAILY
            else -> null
        }
    }
}

/**
 * The one sentence a quest row says. It never holds a bare number: the progress
 * part is either both numbers, "done", or "progress not available".
 */
object QuestSentence {

    /** Said for a quest whose text has not been read yet. */
    const val READING = "Reading quest text"

    /** Said when the text service answered but the quest has no description. */
    const val NO_TEXT = "No quest text yet"

    fun reading(): String = "Quest. $READING."

    fun of(
        description: String?,
        progress: String,
        claimed: Boolean,
        seasonXp: Int? = null
    ): String {
        val parts = ArrayList<String>(5)
        parts.add("Quest")
        parts.add(description?.takeIf { it.isNotBlank() } ?: NO_TEXT)
        parts.add(sentenceCase(progress))
        // A quest that pays no XP says nothing about XP, and no amount is guessed.
        if (seasonXp != null && seasonXp > 0) parts.add(SeasonXpText.amount(seasonXp))
        parts.add(if (claimed) "Claimed" else "Not claimed")
        return parts.joinToString(". ") + "."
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

    private fun sentenceCase(value: String): String =
        value.replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
}

/** Builds the rows the Battle Pass quest section draws. */
object QuestList {

    /**
     * @param texts the text read for a quest, keyed by template id. A quest with
     *   no entry has not been asked yet; a quest with a null value was asked and
     *   the service answered nothing.
     * @param reading the quests whose text is being read right now.
     */
    fun build(
        sections: List<QuestSection>,
        texts: Map<String, QuestText?>,
        reading: Set<String> = emptySet(),
        /** Quest id in any case -> season XP, or null when the list did not load. */
        seasonXp: Map<String, Int>? = null
    ): List<QuestGroupRows> = sections.map { section ->
        QuestGroupRows(
            name = section.group.label,
            rows = section.quests.map { quest ->
                val sentence = when {
                    quest.templateId in reading -> QuestSentence.reading()
                    else -> {
                        val words = texts[quest.templateId]
                        QuestSentence.of(
                            description = words?.description?.takeIf { it.isNotBlank() }
                                ?: QuestSentence.words(words?.name),
                            progress = quest.progressLine(words) ?: ProgressText.NOT_AVAILABLE,
                            claimed = quest.claimed,
                            seasonXp = SeasonXpApi.of(seasonXp, quest.templateId)
                        )
                    }
                }
                QuestRow(quest.templateId, sentence)
            }
        )
    }

    /** `12 quests in 5 groups.` Said once above the groups. */
    fun countLine(groups: List<QuestGroupRows>): String {
        val count = groups.sumOf { it.rows.size }
        if (count == 0) return ""
        val quests = if (count == 1) "1 quest" else "$count quests"
        val many = groups.size
        val groupText = if (many == 1) "1 group" else "$many groups"
        return "$quests in $groupText."
    }
}
