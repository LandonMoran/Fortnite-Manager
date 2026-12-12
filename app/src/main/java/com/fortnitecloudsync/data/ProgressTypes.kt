package com.fortnitecloudsync.data

/** One quest row. The label is the quest name, or its id when no text arrived. */
data class QuestLine(
    val templateId: String,
    val label: String,
    val progressText: String,
    val claimed: Boolean,
    val description: String,
    val expiry: String
)

/** Everything the Progress tab draws. */
data class ProgressUiState(
    val loaded: Boolean = false,
    val busy: Boolean = false,
    val levelText: String = "",
    val xpText: String = "",
    val accountLevelText: String = "",
    val seasonText: String = "",
    val winsText: String = "",
    val quests: List<QuestLine> = emptyList(),
    val notice: String = "",
    val noticeId: Long = 0L
)

/** Every progress action the screen can take. */
data class ProgressActions(
    val load: () -> Unit = {},
    val refresh: () -> Unit = {},
    /** Read the words for one quest, when its row is shown. */
    val questText: (String) -> Unit = {},
    /** Say the description and the expiry of one quest. */
    val openQuest: (String) -> Unit = {}
)

/** One reward row. This screen is read only, so there is no claim action. */
data class PassRewardLine(
    val offerId: String,
    val name: String,
    val priceText: String,
    val description: String,
    val claimed: Boolean
)

/** One page of a season pass, in the payload's own order. */
data class PassPageLine(
    val number: Int,
    val label: String,
    val rewards: List<PassRewardLine>
)

/** One quest row inside the Battle Pass list, already said as one sentence. */
data class QuestRowLine(val templateId: String, val sentence: String)

/** One group of quest rows, under its own heading. */
data class QuestGroupLine(val name: String, val rows: List<QuestRowLine>)

/** Everything the Passes tab draws. */
data class PassesUiState(
    val loaded: Boolean = false,
    val busy: Boolean = false,
    val seasonName: String = "",
    val levelText: String = "",
    val starsText: String = "",
    val pages: List<PassPageLine> = emptyList(),
    /** Other passes he owns, such as `LEGO Pass, level 20 of 29`. */
    val ownedPasses: List<String> = emptyList(),
    /** The quests inside the Battle Pass, grouped. Empty groups are not sent. */
    val questGroups: List<QuestGroupLine> = emptyList(),
    /** `12 quests in 5 groups.` Said once, above the groups. */
    val questLine: String = "",
    /** One short sentence when the quest text did not load. Otherwise blank. */
    val questNotice: String = "",
    /** True while the quest text is still being read. */
    val questsBusy: Boolean = false,
    val notice: String = "",
    val noticeId: Long = 0L
)

/** Every passes action. There is no claim, on purpose. */
data class PassesActions(
    val load: () -> Unit = {},
    val refresh: () -> Unit = {},
    /** Say the name and the description of one reward. */
    val openReward: (String) -> Unit = {}
)
