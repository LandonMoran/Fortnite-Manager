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
    /** `39,398 XP to level 23.` and the one sentence about the cost. Blank when unproved. */
    val nextLevelText: String = "",
    val accountLevelText: String = "",
    val seasonText: String = "",
    val winsText: String = "",
    val quests: List<QuestLine> = emptyList(),
    /**
     * When these numbers were last read: `Read 4 minutes ago.` Empty before the
     * first read. An old number always carries its age.
     */
    val ageText: String = "",
    val notice: String = "",
    val noticeId: Long = 0L
)

/** Every progress action the screen can take. */
data class ProgressActions(
    val load: () -> Unit = {},
    val refresh: () -> Unit = {},
    /** Say the numbers' age again, so an old number never reads as a fresh one. */
    val refreshAge: () -> Unit = {},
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
    /** `free`, or the cost in stars or pass currency. */
    val priceText: String,
    val isFree: Boolean,
    /** The price, or null when the catalogue sent none. Null is never a zero. */
    val cost: Int?,
    val claimed: Boolean,
    /** Said only when it adds words the name does not hold. */
    val description: String,
    val claimLabel: String,
    /** True only on a pass whose claim is proved. A plain row sends nothing. */
    val canClaim: Boolean = true,
    /** False when the catalogue sent no cost for a paid tier: it is never claimable. */
    val costKnown: Boolean = true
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

/** One pass choice. [modeId] is never read aloud; [name] is. */
data class PassChoiceLine(
    val modeId: String,
    val name: String,
    val chosen: Boolean
)

/** Everything the Passes tab draws. */
data class PassesUiState(
    val loaded: Boolean = false,
    val busy: Boolean = false,
    /** The three passes, in the order they are said. */
    val passChoices: List<PassChoiceLine> = emptyList(),
    /** The pass on screen, for example `LEGO Pass`. */
    val passName: String = "",
    val seasonName: String = "",
    /** `Level 22 of 29`. */
    val levelText: String = "",
    /** `3 pass currency`, or `21 Battle Stars`. */
    val currencyText: String = "",
    /** `LEGO Pass: owned.` Blank until the profile answers ownership. */
    val passLine: String = "",
    /** Why this pass has no claim button. Blank when it has one. */
    val claimLine: String = "",
    /** Said instead of rewards when this pass has no catalogue. */
    val rewardsNotice: String = "",
    /** The rewards, grouped by the catalogue's own categories. */
    val rewardGroups: List<RewardGroupLine> = emptyList(),
    /** `15 rewards.` Said once above the groups. */
    val rewardsLine: String = "",
    /** One line about the XP pool. Blank when it cannot be proved. */
    val poolLine: String = "",
    /** The quests inside the Battle Pass, grouped. Empty groups are not sent. */
    val questGroups: List<QuestGroupLine> = emptyList(),
    /** `298 quests.` Every quest the account has, before the filter shortens it. */
    val questLine: String = "",
    /** The filter that is on, by its spoken name. Never a template name. */
    val questFilter: String = com.fortnitecloudsync.progress.QuestFilter.default.spoken,
    /** `Closest to done. 298 quests.` Or `No quests match Not started.` */
    val questFilterLine: String = "",
    /** `Updated 1 minute ago.` Said above the rows. Blank before the first read. */
    val questAgeText: String = "",
    /** One short sentence when the quest text did not load. Otherwise blank. */
    val questNotice: String = "",
    /** Bumped each time a quest notice is set, so the same sentence twice is said twice. */
    val questNoticeId: Long = 0L,
    /** True while the quest text is still being read. */
    val questsBusy: Boolean = false,
    /** The offer id waiting for a yes, or null. */
    val pendingClaim: String? = null,
    /** The name of the reward waiting for a yes. */
    val pendingName: String = "",
    /** The mode id of the pass the pending claim belongs to. */
    val pendingPass: String = "",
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
    /** Open one pass by its mode id. Nothing is claimed. */
    val choose: (String) -> Unit = {},
    /** Say the name, the type and the description of one reward. */
    val openReward: (String) -> Unit = {},
    /** Ask before a claim. Nothing is sent until [confirmClaim]. */
    val askClaim: (String) -> Unit = {},
    val confirmClaim: () -> Unit = {},
    val cancelClaim: () -> Unit = {},
    /** Choose one of the seven filters by its enum name. */
    val setQuestFilter: (String) -> Unit = {},
    /** The Quests section is on screen: read now, then once a minute. */
    val questSectionOpened: () -> Unit = {},
    /** The Quests section left the screen: no more reads. */
    val questSectionClosed: () -> Unit = {},
    /** The app came back to the front: read now if the section is open. */
    val questForeground: () -> Unit = {},
    /** The app went behind another app: no reads. */
    val questBackground: () -> Unit = {}
)
