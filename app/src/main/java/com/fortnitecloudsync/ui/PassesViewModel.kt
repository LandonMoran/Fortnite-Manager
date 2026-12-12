package com.fortnitecloudsync.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fortnitecloudsync.data.PassesActions
import com.fortnitecloudsync.data.PassesUiState
import com.fortnitecloudsync.data.RewardGroupLine
import com.fortnitecloudsync.data.RewardRowLine
import com.fortnitecloudsync.progress.PassesText
import com.fortnitecloudsync.progress.QuestGroupLine
import com.fortnitecloudsync.progress.QuestRowLine
import com.fortnitecloudsync.progress.SeasonPass
import com.fortnitecloudsync.progress.SeasonPassReward
import com.fortnitecloudsync.progress.SeasonPassService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * The Battle Pass tab: his passes, his stars, the quests and the rewards.
 *
 * One read fills the screen: the profile, the catalogue, the quest text and the
 * currency. A claim sends one request and then reads the profile again, so the
 * word "claimed" is only said when the profile proves it.
 */
class PassesViewModel(
    private val service: SeasonPassService
) : ViewModel() {

    private val _state = MutableStateFlow(PassesUiState())
    val state: StateFlow<PassesUiState> = _state.asStateFlow()

    val actions = PassesActions(
        onRefresh = { load() },
        onClaim = { offerId, name -> claim(offerId, name) },
        onAskClaim = { offerId, name -> askClaim(offerId, name) },
        onAnswerClaim = { yes -> answerClaim(yes) },
        onClaimQuests = { load() }
    )

    /** Read the pass, its quests and its rewards. */
    fun load() {
        viewModelScope.launch {
            _state.update { it.copy(loading = true, note = "") }
            val result = runCatching { service.read() }
            result.onSuccess { read ->
                _state.update {
                    it.copy(
                        loading = false,
                        loaded = true,
                        level = read.level,
                        stars = read.stars,
                        passes = read.passes.map { pass ->
                            PassesText.passLine(pass.name, pass.season, pass.level, pass.cap)
                        },
                        ownedPasses = read.otherPasses.map { pass ->
                            PassesText.passLine(pass.name, pass.season, pass.level, pass.cap)
                        },
                        xpLine = PassesText.xpPool(read.otherPasses.size),
                        questGroups = read.questGroups,
                        questLine = PassesText.questLine(read.questGroups),
                        rewardGroups = read.rewardGroups,
                        rewardsLine = PassesText.rewardLine(read.rewardGroups),
                        note = read.note
                    )
                }
            }.onFailure { error ->
                _state.update {
                    it.copy(
                        loading = false,
                        loaded = true,
                        note = error.message ?: PassesText.READ_FAILED
                    )
                }
            }
        }
    }

    private fun askClaim(offerId: String, name: String) {
        _state.update { it.copy(pendingOfferId = offerId, pendingName = name) }
    }

    private fun answerClaim(yes: Boolean) {
        val offerId = _state.value.pendingOfferId ?: return
        val name = _state.value.pendingName
        _state.update { it.copy(pendingOfferId = null, pendingName = "") }
        if (yes) claim(offerId, name)
    }

    private fun claim(offerId: String, name: String) {
        viewModelScope.launch {
            _state.update { it.copy(claiming = offerId, note = "") }
            val result = runCatching { service.claim(offerId, name) }
            result.onSuccess { note ->
                _state.update { it.copy(claiming = null, note = note) }
                load()
            }.onFailure { error ->
                _state.update {
                    it.copy(claiming = null, note = error.message ?: PassesText.CLAIM_FAILED)
                }
            }
        }
    }
}

/** `Outfits, 12 rewards`: a group says how big it is before its rows. */
internal fun rewardGroupHeading(name: String, count: Int): String =
    name + ", " + if (count == 1) "1 reward" else "$count rewards"

/** The rewards heading says how many rows it holds, when they were read. */
internal fun rewardsHeading(groups: List<RewardGroupLine>, countLine: String): String {
    val count = countLine
        .substringBefore(".")
        .removePrefix("Showing ")
        .replace(" rewards", "")
        .replace(" reward", "")
        .trim()
    return if (count.isBlank()) "Rewards" else "Rewards, $count rewards"
}

/** The one sentence a reward row says: what it is, and whether he has it. */
internal fun rewardSentence(row: RewardRowLine): String {
    val parts = ArrayList<String>()
    parts.add("${row.name}.")
    val kind = row.typeName.trim()
    val price = when {
        row.isFree -> "free reward"
        row.priceText.isBlank() -> ""
        else -> row.priceText
    }
    val kindAndPrice = listOf(kind, price).filter { it.isNotBlank() }.joinToString(", ")
    if (kindAndPrice.isNotBlank()) {
        parts.add(kindAndPrice + ", " + if (row.claimed) "claimed." else "not claimed.")
    } else {
        parts.add(if (row.claimed) "Claimed." else "Not claimed.")
    }
    if (row.description.isNotBlank()) parts.add(row.description)
    return parts.joinToString(" ").replace("  ", " ")
}
