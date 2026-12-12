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

/**
 * One reward row. An unclaimed row is the claim button itself, and [claimLabel]
 * is the spoken name of that button.
 */
data class RewardRowLine(
    val offerId: String,
    val name: String,
    /** The item kind, for example Outfit, Wrap or Loading Screen. */
    val typeName: String,
    /** `free`, or the cost in stars. */
    val priceText: String,
    val isFree: Boolean,
    val cost: Int,
    val claimed: Boolean,
    /** Said only when it adds words the name does not hold. */
    val description: String,
    val claimLabel: String
) {
    /** `Outfit, free reward, not claimed`. */
    val rowLine: String
        get() {
            val price = if (isFree) "free reward" else "$priceText, paid reward"
            val state = if (claimed) "claimed" else "not claimed"
            return if (typeName.isBlank()) "$price, $state" else "$typeName, $price, $state"
        }
}

/** One catalogue category and the rewards in it, in the catalogue's order. */
data class RewardGroupLine(val name: String, val rows: List<RewardRowLine>)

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
    /** The rewards, grouped by the catalogue's own categories. */
    val rewardGroups: List<RewardGroupLine> = emptyList(),
    /** `150 rewards.` Said once above the groups. */
    val rewardsLine: String = "",
    /** One line about the XP pool. Blank when it cannot be proved. */
    val poolLine: String = "",
    /** Other passes he owns, such as `LEGO Pass, Winter Wishes, level 22 of 29`. */
    val ownedPasses: List<String> = emptyList(),
    /** The quests inside the Battle Pass, grouped. Empty groups are not sent. */
    val questGroups: List<QuestGroupLine> = emptyList(),
    /** `12 quests in 5 groups.` Said once, above the groups. */
    val questLine: String = "",
    /** One short sentence when the quest text did not load. Otherwise blank. */
    val questNotice: String = "",
    /** True while the quest text is still being read. */
    val questsBusy: Boolean = false,
    /** The offer id waiting for a yes, or null. */
    val pendingClaim: String? = null,
    /** The name of the reward waiting for a yes. */
    val pendingName: String = "",
    /** True while a claim is in flight. */
    val claimBusy: Boolean = false,
    val notice: String = "",
    val noticeId: Long = 0L
) {
    /** The one question asked before a claim. */
    val claimQuestion: String
        get() = if (pendingName.isBlank()) "" else "Claim $pendingName? Say yes."
}

/** Every passes action. */
data class PassesActions(
    val load: () -> Unit = {},
    val refresh: () -> Unit = {},
    /** Say the name, the type and the description of one reward. */
    val openReward: (String) -> Unit = {},
    /** Ask before a claim. Nothing is sent until [confirmClaim]. */
    val askClaim: (String) -> Unit = {},
    val confirmClaim: () -> Unit = {},
    val cancelClaim: () -> Unit = {}
)
