package com.fortnitecloudsync.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.fortnitecloudsync.data.PassesUiState
import com.fortnitecloudsync.data.QuestGroupLine
import com.fortnitecloudsync.data.QuestRowLine
import com.fortnitecloudsync.data.RewardGroupLine
import com.fortnitecloudsync.data.RewardRowLine
import com.fortnitecloudsync.data.Session
import com.fortnitecloudsync.eosparties.PartyTransport
import com.fortnitecloudsync.eosparties.UrlConnectionTransport
import com.fortnitecloudsync.progress.AthenaProgress
import com.fortnitecloudsync.progress.ClaimText
import com.fortnitecloudsync.progress.OwnedSummary
import com.fortnitecloudsync.progress.PassesText
import com.fortnitecloudsync.progress.QuestGroups
import com.fortnitecloudsync.progress.QuestList
import com.fortnitecloudsync.progress.QuestSection
import com.fortnitecloudsync.progress.QuestText
import com.fortnitecloudsync.progress.QuestTextApi
import com.fortnitecloudsync.progress.SeasonPass
import com.fortnitecloudsync.progress.SeasonPassPayload
import com.fortnitecloudsync.progress.SeasonPasses
import com.fortnitecloudsync.progress.SeasonXpApi
import com.fortnitecloudsync.progress.SeasonXpText
import com.fortnitecloudsync.progress.SeasonOffers
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The Battle Pass tab: the season, the rewards, the claim and his quests.
 *
 * The two catalogue replies are read once and kept for the session, so no row
 * makes a call. The claimed flag comes from the athena profile's
 * `purchased_offers`, and a claim is only ever reported as done when a profile
 * read after the claim holds the offer id.
 *
 * The quests come from the same profile read. Each quest needs one text call for
 * its words and its target, so the rows are drawn first and the text arrives in
 * small batches.
 */
class PassesViewModel(
    application: Application,
    private val transport: PartyTransport = UrlConnectionTransport()
) : AndroidViewModel(application) {

    private val _state = MutableStateFlow(PassesUiState())
    val state: StateFlow<PassesUiState> = _state.asStateFlow()

    private val payload = SeasonPassPayload(transport)
    private val text = QuestTextApi(transport)
    private val xpService = SeasonXpApi(transport)

    private var noticeSeq = 0L

    /** The catalogue, kept for the session. Null means it was not read yet. */
    private var catalogue: SeasonPass? = null
    private var catalogueFailed = false
    private var summaries: List<OwnedSummary>? = null

    /** The season XP of each quest, kept for the session. Null means it failed. */
    private var xp: Map<String, Int>? = null
    private var xpAsked = false

    private var progress: AthenaProgress? = null
    private var questSections: List<QuestSection> = emptyList()
    private val questTexts = HashMap<String, QuestText?>()
    private var questJob: Job? = null
    private var claimJob: Job? = null

    private fun speak(sentence: String) {
        noticeSeq += 1
        _state.value = _state.value.copy(notice = sentence, noticeId = noticeSeq)
    }

    private fun token(): String? {
        val epic = Session.epicToken()
        if (epic.isNullOrBlank()) {
            speak(Session.lastFailureSentence() ?: "Not signed in. Sign in to read your Battle Pass.")
            return null
        }
        return epic
    }

    fun load() {
        if (_state.value.loaded || _state.value.busy) return
        refresh()
    }

    fun refresh() {
        _state.value = _state.value.copy(busy = true)
        viewModelScope.launch {
            val season = catalogue ?: withContext(Dispatchers.IO) { payload.battlePass() }
                ?.also { catalogue = it }
            if (season == null) catalogueFailed = true
            if (summaries == null) {
                summaries = withContext(Dispatchers.IO) { payload.passes() }
            }
            readXp()
            val account = Session.accountId()
            val bearer = withContext(Dispatchers.IO) { token() }
            val athena = if (account != null && bearer != null) {
                withContext(Dispatchers.IO) { AthenaQuery.read(transport, bearer, account) }
            } else {
                null
            }
            progress = athena
            publishSeason(season, athena)

            if (season == null && athena != null) {
                speak(CATALOGUE_FAILED)
            }
            startQuests(athena)
        }
    }

    /** One XP list for the session; a failed read is not asked again. */
    private suspend fun readXp() {
        if (xp != null || xpAsked) return
        xpAsked = true
        xp = withContext(Dispatchers.IO) { xpService.seasonXp() }
        if (xp == null) speak(SeasonXpText.FAILED)
    }

    /** The header, the stars and the reward rows, from the profile read. */
    private fun publishSeason(season: SeasonPass?, athena: AthenaProgress?) {
        val item = athena?.battlePassItem()
        val stars = item?.seasonTotal
        val marked = season?.withClaimed(item?.purchasedOffers.orEmpty().toSet())
        if (marked != null) catalogue = marked

        val owned = if (athena != null) {
            SeasonPasses.ownedPasses(summaries.orEmpty(), athena.seasonItems).mapNotNull { owned ->
                val level = owned.level ?: return@mapNotNull null
                val max = owned.maxLevel ?: return@mapNotNull null
                PassesText.ownedPass(owned.name, owned.seasonName, level, max)
            }
        } else {
            emptyList()
        }

        _state.value = _state.value.copy(
            loaded = true,
            busy = false,
            seasonName = marked?.seasonName.orEmpty(),
            levelText = item?.level?.let { PassesText.level(it) }.orEmpty(),
            starsText = stars?.let { PassesText.battleStars(it) }.orEmpty(),
            rewardGroups = marked?.let { groups(it, stars) }.orEmpty(),
            rewardsLine = marked?.let { rewardsCount(it.rewardCount) }.orEmpty(),
            // Said only when the profile shows he holds more than one pass with a level.
            poolLine = if (owned.size >= 1 && stars != null) SeasonXpText.POOL else "",
            ownedPasses = owned
        )
    }

    private fun groups(pass: SeasonPass, stars: Int?): List<RewardGroupLine> =
        pass.categories.map { category ->
            RewardGroupLine(
                name = category.title,
                rows = category.rewards.map { reward ->
                    // An id is never read as words. A reward with no name says so.
                    val name = reward.itemName.ifBlank { "Unnamed reward" }
                    RewardRowLine(
                        offerId = reward.offerId,
                        name = name,
                        typeName = reward.itemType,
                        priceText = PassesText.price(reward.cost, reward.currency, reward.isFree),
                        isFree = reward.freeForPlayer,
                        cost = reward.cost,
                        claimed = reward.claimed,
                        description = PassesText.description(name, reward.itemDescription).orEmpty(),
                        claimLabel = ClaimText.label(name, reward, stars)
                    )
                }
            )
        }

    private fun rewardsCount(count: Int): String =
        if (count == 1) "1 reward." else "$count rewards."

    /**
     * Draw the quest rows now, then read their text a few at a time. A failed
     * call leaves that row saying "progress not available": the list is never
     * held back by the text service.
     */
    private fun startQuests(athena: AthenaProgress?) {
        questJob?.cancel()
        questJob = null
        questTexts.clear()
        questSections = if (athena == null) {
            emptyList()
        } else {
            QuestGroups.sections(athena.orderedQuests(), athena.bundles)
        }
        val reading = LinkedHashSet<String>()
        for (quest in questSections.flatMap { it.quests }) {
            val words = text.cached(quest.templateId)
            if (words != null) questTexts[quest.templateId] = words else reading.add(quest.templateId)
        }
        _state.value = _state.value.copy(questNotice = "")
        publishQuests(reading)
        if (reading.isEmpty()) return

        questJob = viewModelScope.launch {
            val remaining = LinkedHashSet(reading)
            var answered = 0
            for (batch in reading.toList().chunked(TEXT_BATCH)) {
                val answers = withContext(Dispatchers.IO) {
                    batch.map { id -> id to text.fetch(id) }
                }
                for ((id, words) in answers) {
                    questTexts[id] = words
                    if (words != null) answered += 1
                    remaining.remove(id)
                }
                if (answered == 0 && remaining.size == reading.size - batch.size) {
                    _state.value = _state.value.copy(questNotice = TEXT_FAILED)
                }
                publishQuests(remaining)
            }
        }
    }

    /** Replace the quest rows with the words that are known now. */
    private fun publishQuests(reading: Set<String>) {
        val groups = QuestList.build(questSections, questTexts, reading, xp)
        _state.value = _state.value.copy(
            questGroups = groups.map { group ->
                QuestGroupLine(
                    name = group.name,
                    rows = group.rows.map { row -> QuestRowLine(row.templateId, row.sentence) }
                )
            },
            questLine = QuestList.countLine(groups),
            questsBusy = reading.isNotEmpty()
        )
    }

    /** Say one reward: its name, its description, its price and its state. */
    fun openReward(offerId: String) {
        val row = _state.value.rewardGroups.flatMap { it.rows }.firstOrNull { it.offerId == offerId }
        if (row == null) {
            speak("That reward is not in this Battle Pass. Refresh the Battle Pass.")
            return
        }
        val parts = ArrayList<String>()
        parts.add("Reward. " + row.name)
        if (row.description.isNotBlank()) parts.add(row.description)
        if (row.typeName.isNotBlank()) parts.add(row.typeName)
        parts.add(row.priceText)
        parts.add(if (row.claimed) "Claimed" else "Not claimed")
        speak(parts.joinToString(". ") + ".")
    }

    /**
     * Ask first, then claim one reward. A claimed reward and one he cannot
     * afford are answered at once, and nothing is sent for either.
     */
    fun askClaim(offerId: String) {
        val row = _state.value.rewardGroups.flatMap { it.rows }.firstOrNull { it.offerId == offerId }
        if (row == null) {
            speak("That reward is not in this Battle Pass. Refresh the Battle Pass.")
            return
        }
        if (row.claimed) {
            speak("${row.name} is already claimed.")
            return
        }
        val cost = row.cost
        val stars = SeasonOffers.stars(progress)
        if (!row.isFree && stars != null && stars < cost) {
            speak(ClaimText.tooDear(row.name, cost, stars))
            return
        }
        if (!row.isFree && stars == null) {
            speak("The Battle Star count is not read yet. Refresh the Battle Pass.")
            return
        }
        _state.value = _state.value.copy(pendingClaim = offerId, pendingName = row.name)
    }

    fun cancelClaim() {
        _state.value = _state.value.copy(pendingClaim = null, pendingName = "")
    }

    /** The yes path: one claim, then a profile read, then the one sentence. */
    fun confirmClaim() {
        val offerId = _state.value.pendingClaim ?: return
        val name = _state.value.pendingName
        _state.value = _state.value.copy(pendingClaim = null, pendingName = "", claimBusy = true)
        if (claimJob?.isActive == true) return
        claimJob = viewModelScope.launch {
            val account = Session.accountId()
            val bearer = withContext(Dispatchers.IO) { token() }
            if (account == null || bearer == null) {
                _state.value = _state.value.copy(claimBusy = false)
                return@launch
            }
            val response = withContext(Dispatchers.IO) {
                runCatching { transport.send(SeasonOffers.request(account, bearer, offerId)) }.getOrNull()
            }
            if (response == null || !response.isSuccess) {
                _state.value = _state.value.copy(claimBusy = false)
                speak(ClaimText.refused(response?.body.orEmpty()))
                return@launch
            }
            // A 200 is not proof: read the profile and the season item again.
            val after = withContext(Dispatchers.IO) { AthenaQuery.read(transport, bearer, account) }
            progress = after ?: progress
            publishSeason(catalogue, progress)
            _state.value = _state.value.copy(claimBusy = false)
            if (SeasonOffers.claimed(after, offerId)) {
                speak(ClaimText.done(name, SeasonOffers.stars(after)))
            } else {
                speak(ClaimText.unconfirmed(name))
            }
        }
    }

    companion object {
        /** How many quest texts are read before the rows are drawn again. */
        const val TEXT_BATCH = 4

        /** Said once when the text service answers nothing. */
        const val TEXT_FAILED = "Quest text did not load, so some progress is not available."

        /** Said once when the catalogue answers nothing. The quests still show. */
        const val CATALOGUE_FAILED =
            "The reward list did not load. Your quests are below."
    }
}
