package com.fortnitecloudsync.ui

import com.fortnitecloud.http.EpicTime

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.fortnitecloudsync.data.PassChoiceLine
import com.fortnitecloudsync.data.PassesUiState
import com.fortnitecloudsync.data.QuestFilterStore
import com.fortnitecloudsync.data.QuestGroupLine
import com.fortnitecloudsync.data.QuestRowLine
import com.fortnitecloudsync.data.RewardGroupLine
import com.fortnitecloudsync.data.RewardRowLine
import com.fortnitecloudsync.data.Session
import com.fortnitecloudsync.data.SignInWords
import com.fortnitecloudsync.data.StatusLog
import com.fortnitecloudsync.eosparties.PartyTransport
import com.fortnitecloudsync.eosparties.UrlConnectionTransport
import com.fortnitecloudsync.progress.AthenaProgress
import com.fortnitecloudsync.progress.ClaimText
import com.fortnitecloudsync.progress.FileQuestTextStore
import com.fortnitecloudsync.progress.PassesText
import com.fortnitecloudsync.progress.QuestCatalogue
import com.fortnitecloudsync.progress.QuestEntry
import com.fortnitecloudsync.progress.QuestFilter
import com.fortnitecloudsync.progress.QuestFilters
import com.fortnitecloudsync.progress.QuestSentence
import com.fortnitecloudsync.progress.QuestTextApi
import com.fortnitecloudsync.progress.QuestWatchGate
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * The Passes tab: the three passes, the rewards of the open one, the claim and
 * his quests.
 *
 * Each pass has its own catalogue (proved live on 2026-12-12) and its own
 * `AthenaSeason:` item in the athena profile. A reward is claimed only from that
 * pass's item: its `purchased_offers` holds the claimed ids, and the pass's
 * `AccountResource:` item holds its spendable currency. The rewards replies are
 * kept for the session, so choosing a pass again makes no call.
 *
 * Claiming is on for the Battle Pass, whose claim is proved live. The LEGO Pass
 * and the Music Pass have no proved claim, so their rows are plain text and one
 * sentence says why. Nothing here buys a pass, a tier or a level.
 *
 * The quests are Battle Royale quests: they show on the Battle Pass and are
 * unchanged by this screen's pass choice. Every quest in the profile stays in
 * the list; a filter only shortens or reorders the rows. While the section is
 * open the profile is read again once a minute, and the seven filters are held
 * by one control whose choice is kept between visits.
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

    // The list is read with gzip and a longer wait, and its words are cached on
    // the phone, so a failed list still leaves every row with real text.
    private val text = QuestTextApi(
        transport,
        log = { line ->
            StatusLog.withGeneration(StatusLog.currentGeneration()) { StatusLog.add(line) }
        },
        logDetail = { line ->
            StatusLog.withGeneration(StatusLog.currentGeneration()) { StatusLog.detail(line) }
        },
        store = FileQuestTextStore(File(application.filesDir, "quest-text.json")),
        batchPauseMs = QuestTextApi.DEFAULT_BATCH_PAUSE_MS
    )
    private val xpService = SeasonXpApi(transport)
    private val filterStore = QuestFilterStore(application)

    private var noticeSeq = 0L

    /** One catalogue per pass, kept for the session. Null means no catalogue. */
    private val catalogues = HashMap<SeasonPassKind, SeasonPass?>()

    /** The pass the screen shows now. */
    private var chosen = SeasonPassKind.BATTLE

    /** The season XP of each quest, kept for the session. Null means it failed. */
    private var xp: Map<String, Int>? = null

    private var progress: AthenaProgress? = null
    private var profileReadFailed = false
    private var claimJob: Job? = null
    private var loadJob: Job? = null
    private var chooseJob: Job? = null
    private var generation = 0
    private var profileEpoch = 0L

    /** The filter he chose last time. The default when nothing is stored. */
    private var filter: QuestFilter = filterStore.read()

    /** Every quest of the profile with its text and its XP. Nothing is dropped. */
    private var entries: List<QuestEntry> = emptyList()

    private var textLoaded = false
    private var textFailed = false

    /** When the quest numbers were last read. 0 before the first read. */
    private var lastQuestReadAt = 0L

    /** The quests that were complete on the last read. */
    private var lastComplete: Set<String> = emptySet()
    private var completeBaseline = false

    /** The section is on screen, and the app is in front. */
    private var watchOpen = false
    private val watchGate = QuestWatchGate()
    private var watchJob: Job? = null
    private var ageJob: Job? = null

    /**
     * A failure that is kept for the copy log and not spoken.
     *
     * A screen says one line for a failure; this keeps the reason for the log, so
     * a caught exception never disappears with no trace of what it was.
     */
    private fun logFailure(what: String, e: Exception, logGen: Long? = StatusLog.currentGeneration()) {
        StatusLog.withGeneration(logGen) {
            StatusLog.detail("$what: ${e.javaClass.simpleName}: ${e.message.orEmpty()}")
        }
    }

    private fun speak(sentence: String) {
        noticeSeq += 1
        _state.value = _state.value.copy(notice = sentence, noticeId = noticeSeq)
    }

    private fun clearNotice() {
        if (_state.value.notice.isBlank()) return
        noticeSeq += 1
        _state.value = _state.value.copy(notice = "", noticeId = noticeSeq)
    }

    private fun now(): Long = EpicTime.nowMillis()

    private fun token(): String? = Session.epicToken()?.takeIf { it.isNotBlank() }

    fun load() {
        if (_state.value.loaded || _state.value.busy) return
        refresh()
    }

    /**
     * Sign-out or account change: forget every pass row, claimed reward and
     * quest of the last account. The next open reads from scratch.
     */
    fun reset() {
        generation += 1
        loadJob?.cancel()
        loadJob = null
        chooseJob?.cancel()
        chooseJob = null
        claimJob?.cancel()
        claimJob = null
        watchJob?.cancel()
        watchJob = null
        ageJob?.cancel()
        ageJob = null
        watchOpen = false
        watchGate.onClose()
        catalogues.clear()
        chosen = SeasonPassKind.BATTLE
        xp = null
        progress = null
        profileReadFailed = false
        entries = emptyList()
        textLoaded = false
        textFailed = false
        lastQuestReadAt = 0L
        lastComplete = emptySet()
        completeBaseline = false
        _state.value = PassesUiState()
    }

    fun refresh() {
        if (loadJob?.isActive == true) return
        val gen = generation
        val epoch = profileEpoch
        val logGen = StatusLog.currentGeneration()
        _state.value = _state.value.copy(busy = true, questsBusy = true)
        loadJob = viewModelScope.launch {
            // A Refresh he asked for clears the quest-text failures, so a list
            // that failed once is tried again on this Refresh.
            text.retryFailed()
            textFailed = false
            try {
                val kind = chosen
                val season = catalogueOf(kind)
                val xpFailed = !readXp()
                val account = withContext(Dispatchers.IO) { Session.accountId() }
                val bearer = withContext(Dispatchers.IO) { token() }
                if (gen != generation) return@launch
                // This read is the section's opening read, so the watch waits a
                // minute before it reads again.
                if (account != null && bearer != null) watchGate.markRead(now())
                val answer = if (account != null && bearer != null) {
                    withContext(Dispatchers.IO) { AthenaQuery.answer(transport, bearer, account) }
                } else {
                    null
                }
                if (gen != generation) return@launch
                if (epoch != profileEpoch) {
                    _state.value = _state.value.copy(busy = false, questsBusy = false)
                    return@launch
                }
                if (account == null || bearer == null || answer == null) {
                    // No signed-in account or no working token: never fall through
                    // to publish with a null profile, which would show every reward
                    // and quest as unclaimed. Keep the real sign-in failure sentence
                    // instead of calling a missing sign-in a connection problem.
                    profileReadFailed = true
                    progress = null
                    entries = emptyList()
                    _state.value = failedReadState(_state.value)
                    if (watchOpen) startQuestWatch()
                    val failure = if (account == null || bearer == null) {
                        Session.lastFailureSentence()
                            ?: "Not signed in. Sign in to read your passes."
                    } else {
                        SignInWords.profileFailure(
                            refused = false,
                            unreadable = false
                        )
                    }
                    speak("The passes read failed. $failure")
                    return@launch
                }
                val athena = answer.progress
                if (athena == null) {
                    // The read was refused, unreachable or unreadable. No pass is
                    // shown: an empty pass would look like a real one.
                    profileReadFailed = true
                    progress = null
                    entries = emptyList()
                    _state.value = failedReadState(_state.value)
                    if (watchOpen) startQuestWatch()
                    speak("The passes read failed. " + SignInWords.profileFailure(
                        refused = answer.refused,
                        unreadable = answer.unreadable,
                        forbidden = answer.forbidden
                    ))
                    return@launch
                }
                profileReadFailed = false
                progress = athena
                if (gen != generation) return@launch
                val current = chosen
                if (current == kind) {
                    publish(kind, season, athena)
                    // Combine both failure lines into one notice: StateFlow
                    // conflates two separate speak() calls and drops the first.
                    val notice = listOfNotNull(
                        CATALOGUE_FAILED.takeIf { season == null },
                        SeasonXpText.FAILED.takeIf { xpFailed }
                    ).joinToString(" ")
                    if (notice.isNotBlank()) speak(notice)
                } else {
                    // He chose another pass while the profile was read. Show it
                    // with the fresh profile so its claimed flags and level are
                    // not left from the last read.
                    chooseJob?.cancel()
                    chooseJob = null
                    val currentSeason = catalogueOf(current)
                    if (gen != generation) return@launch
                    if (epoch != profileEpoch) {
                        _state.value = _state.value.copy(busy = false, questsBusy = false)
                        return@launch
                    }
                    if (chosen == current) {
                        publish(current, currentSeason, athena)
                        val notice = listOfNotNull(
                            CATALOGUE_FAILED.takeIf { currentSeason == null },
                            SeasonXpText.FAILED.takeIf { xpFailed }
                        ).joinToString(" ")
                        if (notice.isNotBlank()) speak(notice)
                    }
                }
                readQuests(athena, initial = !completeBaseline, gen = gen, epoch = epoch, logGen = logGen)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // A caught failure speaks one line, as the other screens do. It never closes.
                logFailure("passes read failed", e, logGen)
                if (gen != generation) return@launch
                if (epoch != profileEpoch) {
                    _state.value = _state.value.copy(busy = false, questsBusy = false)
                    return@launch
                }
                _state.value = _state.value.copy(loaded = true, busy = false, questsBusy = false)
                if (watchOpen) startQuestWatch()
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
        // After a refused profile read there is no pass to show until Refresh works.
        if (profileReadFailed) return
        publish(kind, catalogues[kind], progress)
        if (catalogues[kind] != null) return
        val gen = generation
        val logGen = StatusLog.currentGeneration()
        _state.value = _state.value.copy(busy = true)
        chooseJob?.cancel()
        chooseJob = viewModelScope.launch {
            try {
                val season = catalogueOf(kind)
                if (gen != generation || chosen != kind) return@launch
                publish(kind, season, progress)
                if (season == null) speak(CATALOGUE_FAILED)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logFailure("pass catalogue read failed", e, logGen)
                if (gen != generation) return@launch
                _state.value = _state.value.copy(busy = false)
                speak(PASSES_FAILED)
            }
        }
    }

    /** Read one catalogue once for the session, and keep the answer. */
    private suspend fun catalogueOf(kind: SeasonPassKind): SeasonPass? {
        catalogues[kind]?.let { return it }
        val loaded = withContext(Dispatchers.IO) { payload.pass(kind) }
        if (loaded != null) catalogues[kind] = loaded
        return loaded
    }

    /**
     * One XP list for the session. Only a good read is kept: a failed read is
     * asked again on the next refresh, because the first failure may have been one
     * lost request and the quest lines stay without XP until it works.
     */
    private suspend fun readXp(): Boolean {
        if (xp != null) return true
        val fresh = withContext(Dispatchers.IO) { xpService.seasonXp() }
        if (fresh == null) return false
        xp = fresh
        return true
    }

    /** The pass header, its currency, its ownership line and its rewards. */
    private fun publish(kind: SeasonPassKind, season: SeasonPass?, athena: AthenaProgress?) {
        clearNotice()
        val item = athena?.seasonItem(kind)
        val marked = season?.withClaimed(item?.purchasedOffers.orEmpty().toSet())
        if (marked != null) catalogues[kind] = marked

        val held = SeasonOffers.currency(athena, kind)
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
                        priceText = PassesText.price(
                            reward.cost,
                            reward.currency,
                            reward.isFree,
                            reward.costKnown
                        ),
                        isFree = reward.freeForPlayer,
                        cost = reward.cost,
                        claimed = reward.claimed,
                        description = PassesText.description(name, reward.itemDescription).orEmpty(),
                        claimLabel = ClaimText.label(name, reward, held),
                        canClaim = kind.canClaim,
                        costKnown = reward.costKnown
                    )
                }
            )
        }

    private fun rewardsCount(count: Int): String =
        if (count == 1) "1 reward." else "$count rewards."

    // --- The quests -------------------------------------------------------

    /**
     * Build the rows from a profile that was just read. The whole text list is
     * read once for the session; a failure leaves the rows saying what is not
     * known, and never holds back a row.
     */
    private suspend fun readQuests(
        athena: AthenaProgress?,
        initial: Boolean,
        gen: Int = generation,
        epoch: Long = profileEpoch,
        logGen: Long? = StatusLog.currentGeneration()
    ) {
        if (athena == null) {
            if (gen == generation && epoch == profileEpoch) {
                _state.value = _state.value.copy(questsBusy = false)
            }
            return
        }
        ensureQuestTexts(logGen)
        if (gen != generation || epoch != profileEpoch) {
            if (gen == generation) _state.value = _state.value.copy(questsBusy = false)
            return
        }
        entries = QuestCatalogue.entries(
            athena,
            { id -> text.cached(id) },
            xp,
            log = { line -> StatusLog.withGeneration(logGen) { StatusLog.add(line) } },
            dropWithoutText = !textFailed
        )
        lastQuestReadAt = now()
        if (initial || !completeBaseline) {
            lastComplete = completeIds()
            completeBaseline = true
        }
        publishQuests()
        // This read was the section's opening read. The watch now waits its minute.
        if (watchOpen) startQuestWatch()
    }

    private suspend fun ensureQuestTexts(logGen: Long? = StatusLog.currentGeneration()) {
        // A failure is not kept for the whole session. fetchAll waits its own
        // few minutes before it sends the list again, and a failure that is
        // still on its wait costs no call here.
        if (textLoaded) return
        textFailed = false
        val ok = withContext(Dispatchers.IO) {
            StatusLog.withGeneration(logGen) { text.fetchAll() }
        }
        if (!ok) {
            // One small batch at a time, for the quests he owns only.
            val owned = progress?.orderedQuests()?.map { it.templateId }.orEmpty()
            if (owned.isNotEmpty()) {
                withContext(Dispatchers.IO) {
                    StatusLog.withGeneration(logGen) { text.fetchMissing(owned) }
                }
            }
        }
        // The rows have text when the list or the fallback read any of it.
        // A fallback stopped by the service's limit keeps trying on the next tick.
        val ownedTextNow = ownedText()
        textLoaded = ok || (ownedTextNow && !text.isRateLimited())
        textFailed = !textLoaded
    }

    /** True when at least one quest of the profile now has its words. */
    private fun ownedText(): Boolean =
        progress?.orderedQuests()?.any { text.cached(it.templateId) != null } ?: false

    private fun publishQuests() {
        val now = now()
        val groups = QuestFilters.sections(entries, filter, now)
        val shown = groups.sumOf { it.rows.size }
        val questNotice = if (textFailed) TEXT_FAILED else ""
        _state.update { current ->
            current.copy(
                questGroups = groups.map { group ->
                    QuestGroupLine(
                        name = group.name,
                        rows = group.rows.map { row -> QuestRowLine(row.templateId, row.sentence) }
                    )
                },
                questLine = QuestFilters.totalLine(entries.size),
                questFilter = filter.spoken,
                questFilterLine = QuestFilters.resultLine(filter, shown),
                questAgeText = QuestFilters.ageText(now, lastQuestReadAt),
                questNotice = questNotice,
                // Say a failure once when it starts or changes. A minute later
                // the same failed read keeps the same id, so it is not said again.
                questNoticeId = if (questNotice.isNotBlank() && questNotice != current.questNotice) {
                    current.questNoticeId + 1
                } else {
                    current.questNoticeId
                },
                questsBusy = false
            )
        }
    }

    /** Choose a filter. Nothing is sent: only the rows already held are drawn again. */
    fun setQuestFilter(name: String) {
        val next = QuestFilter.of(name)
        if (next == filter) return
        filter = next
        filterStore.write(next)
        if (profileReadFailed && entries.isEmpty()) {
            _state.value = _state.value.copy(questFilter = filter.spoken)
            return
        }
        publishQuests()
        if (entries.isNotEmpty()) speak(_state.value.questFilterLine)
    }

    /** The section is on screen: read now, then once a minute, and keep the age. */
    fun questSectionOpened() {
        watchOpen = true
        watchGate.onOpen()
        startQuestWatch()
    }

    /** The section left the screen: nothing is read. */
    fun questSectionClosed() {
        watchOpen = false
        watchGate.onClose()
        watchJob?.cancel()
        watchJob = null
        ageJob?.cancel()
        ageJob = null
    }

    /** The app is in front again: read at once when a read is due. */
    fun questForeground() {
        if (!watchOpen) return
        watchGate.onResume()
        startQuestWatch()
    }

    /** The app went behind another app: nothing is read. */
    fun questBackground() {
        watchGate.onPause()
        watchJob?.cancel()
        watchJob = null
        ageJob?.cancel()
        ageJob = null
    }

    private fun startQuestWatch() {
        if (!watchOpen || !watchGate.isForeground) return

        // The age line is drawn from the timestamp, so it needs no network.
        if (ageJob?.isActive != true) {
            ageJob = viewModelScope.launch {
                while (isActive) {
                    publishAge()
                    delay(AGE_TICK_MS)
                }
            }
        }

        // The screen's own load is still reading the profile. It starts the watch
        // when its answer arrives, so opening the tab sends one profile read, not two.
        if (!_state.value.loaded) return

        if (watchJob?.isActive != true) {
            watchJob = viewModelScope.launch {
                while (isActive) {
                    val wait = watchGate.delayUntilRead(now()) ?: break
                    if (wait > 0L) delay(wait)
                    if (!watchGate.beginRead(now())) continue
                    val logGen = StatusLog.currentGeneration()
                    try {
                        readProfileForQuests()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        // A dropped read leaves the age line to say how old the list is.
                        logFailure("quest watch read failed", e, logGen)
                    } finally {
                        watchGate.endRead(now())
                        publishAge()
                    }
                }
            }
        }
    }

    /**
     * One live read. It says nothing unless a quest reaches its target: then it
     * says one line per quest. A changed number alone is not spoken.
     */
    private suspend fun readProfileForQuests() {
        // A claim bumps profileEpoch and a sign-out bumps generation. A watch
        // read that started before either must not overwrite the newer result.
        val logGen = StatusLog.currentGeneration()
        val gen = generation
        val epoch = profileEpoch
        val account = withContext(Dispatchers.IO) { Session.accountId() } ?: return
        if (gen != generation || epoch != profileEpoch) return
        val bearer = withContext(Dispatchers.IO) { Session.epicToken() }
        if (gen != generation || epoch != profileEpoch) return
        if (bearer.isNullOrBlank()) return
        val athena = withContext(Dispatchers.IO) {
            AthenaQuery.read(transport, bearer, account)
        } ?: return
        if (gen != generation || epoch != profileEpoch) return

        progress = athena
        ensureQuestTexts(logGen)
        if (gen != generation || epoch != profileEpoch) return
        entries = QuestCatalogue.entries(
            athena,
            { id -> text.cached(id) },
            xp,
            log = { line -> StatusLog.withGeneration(logGen) { StatusLog.add(line) } },
            dropWithoutText = !textFailed
        )
        val finished = completeIds() - lastComplete
        lastQuestReadAt = now()
        publishQuests()

        if (completeBaseline && finished.isNotEmpty()) {
            val said = entries
                .filter { it.templateId in finished }
                .mapNotNull { entry ->
                    entry.description
                        ?.takeIf { it.isNotBlank() }
                        ?.let { QuestSentence.completion(it) }
                }
            if (said.isNotEmpty()) speak(said.joinToString(" "))
        }
        lastComplete = completeIds()
        completeBaseline = true
    }

    private fun completeIds(): Set<String> =
        entries.filter { it.complete }.map { it.templateId }.toSet()

    private fun publishAge() {
        val line = QuestFilters.ageText(now(), lastQuestReadAt)
        if (line != _state.value.questAgeText) {
            _state.value = _state.value.copy(questAgeText = line)
        }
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
        // A second claim while one is in flight would send two claims for one
        // press, or claim a reward twice. One claim at a time, and it says so.
        if (_state.value.claimBusy || claimJob?.isActive == true) {
            speak(ClaimText.claimBusy())
            return
        }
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
        // A paid tier whose cost the catalogue did not send is not free and is
        // never claimable: the app would be guessing at his money.
        if (!row.isFree && !row.costKnown) {
            speak(ClaimText.costUnknown(row.name))
            return
        }
        // A row with no cost printed no number, so no number is compared here.
        val cost = if (row.isFree) null else row.cost
        val held = SeasonOffers.currency(progress, chosen)
        if (cost != null && held != null && held < cost) {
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
            speak(ClaimText.claimBusy())
            return
        }
        val seasonNumber = catalogues[kind]?.seasonNumber
        val seasonPassTemplateId = SeasonOffers.templateId(progress, kind, seasonNumber)
        if (seasonPassTemplateId == null) {
            _state.value = _state.value.copy(claimBusy = false)
            speak("The " + kind.spokenName + " is not read yet. Refresh your passes.")
            return
        }
        val gen = generation
        val logGen = StatusLog.currentGeneration()
        // Any older profile read is now stale and must not publish over this claim.
        profileEpoch += 1
        claimJob = viewModelScope.launch {
            try {
                val account = withContext(Dispatchers.IO) { Session.accountId() }
                val bearer = withContext(Dispatchers.IO) { token() }
                if (gen != generation) return@launch
                if (account == null || bearer == null) {
                    _state.value = _state.value.copy(claimBusy = false)
                    if (bearer == null) {
                        speak(Session.lastFailureSentence() ?: "Not signed in. Sign in to read your passes.")
                    }
                    return@launch
                }
                val response = withContext(Dispatchers.IO) {
                    runCatching {
                        transport.send(
                            SeasonOffers.request(account, bearer, offerId, seasonPassTemplateId)
                        )
                    }.getOrNull()
                }
                if (gen != generation) return@launch
                // Read the profile again after every outcome, including a refusal or
                // no answer. The claim response is not proof, and a stale count or
                // claimed flag must not stay on screen after a failed or partial claim.
                val after = withContext(Dispatchers.IO) { AthenaQuery.read(transport, bearer, account) }
                if (gen != generation) return@launch
                if (after != null) {
                    profileReadFailed = false
                    progress = after
                    if (kind == chosen) publish(kind, catalogues[kind], progress)
                }
                _state.value = _state.value.copy(claimBusy = false)
                when {
                    response == null -> speak(ClaimText.noAnswer())
                    !response.isSuccess -> speak(ClaimText.refused(response.body, kind))
                    else ->
                        // A null answer means the pass was not read again, so the
                        // claim may have spent his currency. Nothing here says it
                        // did not.
                        speak(
                            ClaimText.result(
                                SeasonOffers.claimed(after, kind, offerId),
                                name,
                                SeasonOffers.currency(after, kind),
                                kind
                            )
                        )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logFailure("claim failed", e, logGen)
                if (gen != generation) return@launch
                _state.value = _state.value.copy(claimBusy = false)
                speak(ClaimText.sentUnread())
            }
        }
    }

    companion object {
        /** Said once when the text service answers nothing. */
        const val TEXT_FAILED = "Quest text did not load, so some progress is not available."

        /** Said once when the catalogue answers nothing. */
        const val CATALOGUE_FAILED =
            "The reward list did not load. Refresh your passes."

        /** Said on the Quests tab after a failed profile read. */
        const val QUEST_READ_FAILED =
            "Your quests did not load. Refresh your passes."

        /** Said once when the passes screen fails. The app stays open. */
        const val PASSES_FAILED = "The passes did not load. Refresh your passes."

        /**
         * The state after a failed profile read. Every pass field is cleared, so
         * the screen says the read failed and draws no empty or fake pass.
         */
        fun failedReadState(
            state: PassesUiState,
            questNoticeId: Long = state.questNoticeId + 1
        ): PassesUiState = state.copy(
            loaded = true,
            busy = false,
            questsBusy = false,
            passChoices = emptyList(),
            passName = "",
            seasonName = "",
            levelText = "",
            currencyText = "",
            passLine = "",
            claimLine = "",
            rewardsNotice = "",
            rewardGroups = emptyList(),
            rewardsLine = "",
            poolLine = "",
            questGroups = emptyList(),
            questLine = "",
            questFilterLine = "",
            questAgeText = "",
            questNotice = QUEST_READ_FAILED,
            questNoticeId = questNoticeId
        )

        /** How often the age line is said again while the section is open. */
        const val AGE_TICK_MS = 15_000L
    }
}
