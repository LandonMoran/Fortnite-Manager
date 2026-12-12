package com.fortnitecloudsync.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.fortnitecloudsync.data.PassChoiceLine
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
import com.fortnitecloudsync.progress.PassesText
import com.fortnitecloudsync.progress.QuestGroups
import com.fortnitecloudsync.progress.QuestList
import com.fortnitecloudsync.progress.QuestSection
import com.fortnitecloudsync.progress.QuestText
import com.fortnitecloudsync.progress.QuestTextApi
import com.fortnitecloudsync.progress.SeasonOffers
import com.fortnitecloudsync.progress.SeasonPass
import com.fortnitecloudsync.progress.SeasonPassKind
import com.fortnitecloudsync.progress.SeasonPassPayload
import com.fortnitecloudsync.progress.SeasonPasses
import com.fortnitecloudsync.progress.SeasonXpApi
import com.fortnitecloudsync.progress.SeasonXpText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The Passes tab: the three passes, the rewards of the open one, the claim and
 * his quests.
 *
 * Each pass has its own catalogue (proved live on 2026-12-12) and its own
 * `AthenaSeason:` item in the athena profile. A reward is claimed only from that
 * pass's item: its `purchased_offers` holds the claimed ids and its
 * `currency_season_total` holds the currency. The rewards replies are kept for
 * the session, so choosing a pass again makes no call.
 *
 * Claiming is on for the Battle Pass, whose claim is proved live. The LEGO Pass
 * and the Music Pass have no proved claim, so their rows are plain text and one
 * sentence says why. Nothing here buys a pass, a tier or a level.
 *
 * The quests are Battle Royale quests: they show on the Battle Pass and are
 * unchanged by this screen's pass choice. Each quest needs one text call for its
 * words, so the rows are drawn first and the text arrives in small batches.
 */
class PassesViewModel(
    application: Application,
    private val transport: PartyTransport
) : AndroidViewModel(application) {

    /**
     * The framework makes this view model by reflection and asks for exactly
     * `(Application)`. A default parameter makes no such constructor, so the
     * factory threw at start and the app closed. This one exists for that call;
     * the two-argument form stays for the tests.
     */
    constructor(application: Application) : this(application, UrlConnectionTransport())

    private val _state = MutableStateFlow(PassesUiState())
    val state: StateFlow<PassesUiState> = _state.asStateFlow()

    private val payload = SeasonPassPayload(transport)
    private val text = QuestTextApi(transport)
    private val xpService = SeasonXpApi(transport)

    private var noticeSeq = 0L

    /** One catalogue per pass, kept for the session. Null means no catalogue. */
    private val catalogues = HashMap<SeasonPassKind, SeasonPass?>()

    /** The pass the screen shows now. */
    private var chosen = SeasonPassKind.BATTLE

    /** The season XP of each quest, kept for the session. Null means it failed. */
    private var xp: Map<String, Int>? = null
    private var xpAsked = false

    private var progress: AthenaProgress? = null
    private var questSections: List<QuestSection> = emptyList()
    private val questTexts = HashMap<String, QuestText?>()
    private var questJob: Job? = null
    private var claimJob: Job? = null
    private var loadJob: Job? = null

    private fun speak(sentence: String) {
        noticeSeq += 1
        _state.value = _state.value.copy(notice = sentence, noticeId = noticeSeq)
    }

    private fun token(): String? {
        val epic = Session.epicToken()
        if (epic.isNullOrBlank()) {
            speak(Session.lastFailureSentence() ?: "Not signed in. Sign in to read your passes.")
            return null
        }
        return epic
    }

    fun load() {
        if (_state.value.loaded || _state.value.busy) return
        refresh()
    }

    fun refresh() {
        if (loadJob?.isActive == true) return
        _state.value = _state.value.copy(busy = true)
        loadJob = viewModelScope.launch {
            try {
                val kind = chosen
                val season = catalogueOf(kind)
                readXp()
                val account = Session.accountId()
                val bearer = withContext(Dispatchers.IO) { token() }
                val athena = if (account != null && bearer != null) {
                    withContext(Dispatchers.IO) { AthenaQuery.read(transport, bearer, account) }
                } else {
                    null
                }
                progress = athena
                publish(kind, season, athena)

                if (season == null && athena != null) {
                    speak(CATALOGUE_FAILED)
                }
                startQuests(athena)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // A caught failure speaks one line, as the other screens do. It never closes.
                _state.value = _state.value.copy(loaded = true, busy = false)
                speak(PASSES_FAILED)
            }
        }
    }

    /**
     * Open one pass. The cached catalogue is drawn at once; a pass with no
     * cached catalogue is read now, and only its own reply can fill its rows.
     */
    fun choose(modeId: String) {
        val kind = SeasonPassKind.ofMode(modeId) ?: return
        if (kind == chosen) return
        chosen = kind
        publish(kind, catalogues[kind], progress)
        if (catalogues.containsKey(kind)) return
        _state.value = _state.value.copy(busy = true)
        viewModelScope.launch {
            try {
                val season = catalogueOf(kind)
                if (chosen != kind) return@launch
                publish(kind, season, progress)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.value = _state.value.copy(busy = false)
                speak(PASSES_FAILED)
            }
        }
    }

    /** Read one catalogue once for the session, and keep the answer. */
    private suspend fun catalogueOf(kind: SeasonPassKind): SeasonPass? {
        if (catalogues.containsKey(kind)) return catalogues[kind]
        val loaded = withContext(Dispatchers.IO) { payload.pass(kind) }
        catalogues[kind] = loaded
        return loaded
    }

    /** One XP list for the session; a failed read is not asked again. */
    private suspend fun readXp() {
        if (xp != null || xpAsked) return
        xpAsked = true
        xp = withContext(Dispatchers.IO) { xpService.seasonXp() }
        if (xp == null) speak(SeasonXpText.FAILED)
    }

    /** The pass header, its currency, its ownership line and its rewards. */
    private fun publish(kind: SeasonPassKind, season: SeasonPass?, athena: AthenaProgress?) {
        val item = athena?.seasonItem(kind)
        val marked = season?.withClaimed(item?.purchasedOffers.orEmpty().toSet())
        if (marked != null) catalogues[kind] = marked

        val held = item?.seasonTotal
        val level = item?.level
        val max = marked?.maxLevel

        _state.value = _state.value.copy(
            loaded = true,
            busy = false,
            passChoices = SeasonPassKind.values().map { pass ->
                PassChoiceLine(pass.modeId, pass.spokenName, pass == kind)
            },
            passName = kind.spokenName,
            seasonName = marked?.seasonName.orEmpty(),
            levelText = level?.let { PassesText.levelOf(it, max) }.orEmpty(),
            currencyText = held?.let { PassesText.passCurrency(it, kind) }.orEmpty(),
            // Ownership comes from the read-only profile, never from a purchase.
            passLine = if (athena == null) "" else PassesText.ownership(kind, athena.owned(kind)),
            claimLine = if (kind.canClaim) "" else PassesText.claimOff(kind),
            rewardsNotice = if (marked == null) PassesText.rewardsUnavailable(kind) else "",
            rewardGroups = marked?.let { groups(it, held, kind) }.orEmpty(),
            rewardsLine = marked?.let { rewardsCount(it.rewardCount) }.orEmpty(),
            poolLine = if (athena != null && held != null) SeasonXpText.POOL else ""
        )
    }

    private fun groups(pass: SeasonPass, held: Int?, kind: SeasonPassKind): List<RewardGroupLine> =
        pass.categories.map { category ->
            RewardGroupLine(
                // `LEGO® Pass` reads as `LEGO Pass`: the mark is not a word he hears.
                name = SeasonPasses.plainName(category.title),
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
                        claimLabel = ClaimText.label(name, reward, held),
                        canClaim = kind.canClaim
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
            try {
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
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // The rows are already drawn; the words stay unavailable and one line says so.
                _state.value = _state.value.copy(questsBusy = false, questNotice = TEXT_FAILED)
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
            speak("That reward is not in the " + chosen.spokenName + ". Refresh your passes.")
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
     * Ask first, then claim one reward of the open pass. A pass with no proved
     * claim, a claimed reward and one he cannot afford are answered at once, and
     * nothing is sent for any of them.
     */
    fun askClaim(offerId: String) {
        val row = _state.value.rewardGroups.flatMap { it.rows }.firstOrNull { it.offerId == offerId }
        if (row == null) {
            speak("That reward is not in the " + chosen.spokenName + ". Refresh your passes.")
            return
        }
        if (!chosen.canClaim) {
            speak(PassesText.claimOff(chosen))
            return
        }
        if (row.claimed) {
            speak("${row.name} is already claimed.")
            return
        }
        val cost = row.cost
        val held = SeasonOffers.currency(progress, chosen)
        if (!row.isFree && held != null && held < cost) {
            speak(ClaimText.tooDear(row.name, cost, held, chosen))
            return
        }
        if (!row.isFree && held == null) {
            speak("The " + PassesText.currencyUnit(chosen) +
                " count is not read yet. Refresh your passes.")
            return
        }
        _state.value = _state.value.copy(
            pendingClaim = offerId,
            pendingName = row.name,
            pendingPass = chosen.modeId
        )
    }

    fun cancelClaim() {
        _state.value = _state.value.copy(pendingClaim = null, pendingName = "", pendingPass = "")
    }

    /** The yes path: one claim, then a profile read, then the one sentence. */
    fun confirmClaim() {
        val offerId = _state.value.pendingClaim ?: return
        val name = _state.value.pendingName
        val kind = SeasonPassKind.ofMode(_state.value.pendingPass) ?: chosen
        _state.value = _state.value.copy(
            pendingClaim = null,
            pendingName = "",
            pendingPass = "",
            claimBusy = true
        )
        if (!kind.canClaim) {
            _state.value = _state.value.copy(claimBusy = false)
            speak(PassesText.claimOff(kind))
            return
        }
        if (claimJob?.isActive == true) {
            _state.value = _state.value.copy(claimBusy = false)
            return
        }
        claimJob = viewModelScope.launch {
            try {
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
                    speak(ClaimText.refused(response?.body.orEmpty(), kind))
                    return@launch
                }
                // A 200 is not proof: read the profile and that pass's item again.
                val after = withContext(Dispatchers.IO) { AthenaQuery.read(transport, bearer, account) }
                progress = after ?: progress
                publish(kind, catalogues[kind], progress)
                _state.value = _state.value.copy(claimBusy = false)
                if (SeasonOffers.claimed(after, kind, offerId)) {
                    speak(ClaimText.done(name, SeasonOffers.currency(after, kind), kind))
                } else {
                    speak(ClaimText.unconfirmed(name))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.value = _state.value.copy(claimBusy = false)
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

        /** Said once when the passes screen fails. The app stays open. */
        const val PASSES_FAILED = "The passes did not load. Refresh your passes."
    }
}
