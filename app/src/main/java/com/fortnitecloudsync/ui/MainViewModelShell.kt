package com.fortnitecloudsync.ui

import android.app.Application
import android.content.Context
import android.net.Uri
import android.os.VibrationEffect
import android.os.Vibrator
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.fortnitecloudsync.data.AppBackend
import com.fortnitecloudsync.data.AppSettings
import com.fortnitecloudsync.data.AppSettingsStore
import com.fortnitecloudsync.data.AuthRepository
import com.fortnitecloudsync.data.BattleRoyale
import com.fortnitecloudsync.data.BattleRoyalePair
import com.fortnitecloudsync.data.ChangeGate
import com.fortnitecloudsync.data.ChangeRequest
import com.fortnitecloudsync.data.ChangeTarget
import com.fortnitecloudsync.data.ChangeVoice
import com.fortnitecloudsync.data.CloudStorageRepository
import com.fortnitecloudsync.data.DownloadSaver
import com.fortnitecloudsync.data.Fill
import com.fortnitecloudsync.data.InvitePermission
import com.fortnitecloudsync.data.Joinability
import com.fortnitecloudsync.data.ModeFeed
import com.fortnitecloudsync.data.SearchRow
import com.fortnitecloudsync.data.TargetKind
import com.fortnitecloudsync.data.ModeChange
import com.fortnitecloudsync.data.ModeNames
import com.fortnitecloudsync.data.ModeSwitch
import com.fortnitecloudsync.data.searchRow
import com.fortnitecloudsync.data.startTeam
import com.fortnitecloudsync.data.PartyChanges
import com.fortnitecloudsync.data.PartyFill
import com.fortnitecloudsync.data.PartyNow
import com.fortnitecloudsync.data.PartyNowReader
import com.fortnitecloudsync.data.PendingChange
import com.fortnitecloudsync.data.PartyPrivacy
import com.fortnitecloudsync.data.PartyStatusLine
import com.fortnitecloudsync.data.PartyTeamMemory
import com.fortnitecloudsync.data.ResultDetail
import com.fortnitecloudsync.data.DataStoreAppSettingsStore
import com.fortnitecloudsync.data.Session
import com.fortnitecloudsync.service.LinkService
import com.fortnitecloudsync.data.ShellState
import com.fortnitecloudsync.data.ShellTab
import com.fortnitecloudsync.data.StatusCache
import com.fortnitecloudsync.data.StatusLog
import com.fortnitecloudsync.data.TeamSize
import com.fortnitecloudsync.data.UsualMode
import com.fortnitecloudsync.data.Wording
import com.fortnitecloudsync.data.model.CloudFile
import com.fortnitecloudsync.data.token.SessionKeeper
import com.fortnitecloudsync.data.token.SignInProof
import com.fortnitecloudsync.data.model.FortniteSetting
import com.fortnitecloudsync.data.model.SettingsGroup
import com.fortnitecloudsync.data.model.SettingsTab
import com.fortnitecloud.discovery.ModeResult
import com.fortnitecloud.discovery.ModeSearch
import com.fortnitecloud.discovery.UrlConnectionTransport as DiscoveryTransport
import com.fortnitecloudsync.eosparties.AcceptPartyInvite
import com.fortnitecloudsync.eosparties.EosPartyApi
import com.fortnitecloudsync.eosparties.FetchPartyState
import com.fortnitecloudsync.eosparties.LegacyPartyRead
import com.fortnitecloudsync.eosparties.Friend
import com.fortnitecloudsync.eosparties.Friends
import com.fortnitecloudsync.eosparties.InvitePartyMember
import com.fortnitecloudsync.eosparties.KickPartyMember
import com.fortnitecloudsync.eosparties.PartyException
import com.fortnitecloudsync.eosparties.PartyInvite
import com.fortnitecloudsync.eosparties.PartyJoinRequest
import com.fortnitecloudsync.eosparties.PartyState
import com.fortnitecloudsync.eosparties.PromotePartyMember
import com.fortnitecloudsync.eosparties.RequestToJoinParty
import com.fortnitecloudsync.eosparties.UrlConnectionTransport
import com.fortnitecloudsync.partysocial.ChatApi
import com.fortnitecloudsync.partysocial.ChatException
import com.fortnitecloudsync.partysocial.ChatKey
import com.fortnitecloudsync.partysocial.ChatKeyStore
import com.fortnitecloudsync.partysocial.ChatMessage
import com.fortnitecloudsync.partysocial.EpicChat
import com.fortnitecloudsync.partysocial.Whisper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import com.fortnitecloud.http.EpicTime
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/** Said when a live search could not be made, so no matches are claimed. */
internal const val SEARCH_NOT_AVAILABLE = "Live search is not available. Showing your modes."

/** Said when a saved Reload code cannot be mapped to a live map, so nothing is sent. */
internal const val RELOAD_MAP_NOT_RESOLVED =
    "The live Reload map could not be loaded, so nothing was sent."

/** The tab bar and the Mode tab: the switch, the search, the switch question. */
abstract class MainViewModelShell(application: Application) : MainViewModelAppSettings(application) {

    // The shell ------------------------------------------------------------------

    fun selectTab(tab: ShellTab) {
        _state.value = _state.value.copy(shell = _state.value.shell.open(tab))
        if (tab == ShellTab.PARTY) {
            // The Party tab opened: a party failure from before is forgotten.
            Session.retryParty()
            loadFriends()
            refreshParty(announce = true)
            // The link is kept by the foreground service, so it stays up when the
            // app is not in front. A phone without a saved sign-in starts nothing.
            LinkService.startOffMain(getApplication())
        }
    }

    fun cancelModeChoice() {
        _state.value = _state.value.copy(shell = _state.value.shell.stopChoosing())
    }

    /**
     * A team size was said. A solo target has no fill step, so it asks privacy next;
     * a duo, trio or squad asks fill first. Nothing is sent until the last answer.
     */
    fun chooseTeam(teamKey: String) {
        val target = _state.value.shell.choosingTarget ?: return
        val team = TeamSize.byKey(teamKey) ?: return
        if (team !in target.teams) return
        _state.value = _state.value.copy(shell = _state.value.shell.startChange(team.key))
    }

    /** Fill was answered: ask privacy next, or send at once when a shortcut asked only Fill. */
    fun chooseFill(fill: Fill) {
        val pending = _state.value.shell.pendingChange ?: return
        if (pending.fillOnly) {
            val answered = pending.withFill(fill)
            _state.value = _state.value.copy(shell = _state.value.shell.stopChange())
            runChange(answered, privacy = null)
            return
        }
        _state.value = _state.value.copy(shell = _state.value.shell.withFill(fill))
    }

    /** Keep the current fill and continue to privacy, or send a Fill-only shortcut. */
    fun keepFill() {
        val pending = _state.value.shell.pendingChange ?: return
        val fill = FillForChange.of(null, _state.value.partyFill, usual.fill)
        if (fill == null) {
            // The Fill question offers Fill on and No fill directly, so keep it
            // open and explain that both answers are available.
            speak(FillForChange.CHOOSE)
            return
        }
        if (pending.fillOnly) {
            val answered = pending.withFill(fill)
            _state.value = _state.value.copy(shell = _state.value.shell.stopChange())
            runChange(answered, privacy = null)
            return
        }
        _state.value = _state.value.copy(shell = _state.value.shell.withFill(fill))
    }

    /** Privacy was answered: send the change now, in his order. */
    fun choosePrivacy(open: Boolean) {
        val pending = _state.value.shell.pendingChange ?: return
        _state.value = _state.value.copy(shell = _state.value.shell.stopChange())
        runChange(pending, if (open) Joinability.OPEN else Joinability.INVITE_ONLY)
    }

    /** Privacy was left alone: send the change without touching privacy. */
    fun keepPrivacy() {
        val pending = _state.value.shell.pendingChange ?: return
        _state.value = _state.value.copy(shell = _state.value.shell.stopChange())
        runChange(pending, null)
    }

    /** He stopped the change. Nothing is sent. */
    fun cancelChange() {
        if (_state.value.shell.pendingChange == null) return
        _state.value = _state.value.copy(shell = _state.value.shell.stopChange())
        speak("No change made.")
    }

    /**
     * Switch to the mode he picked last, by its own link code and its own name.
     *
     * Nothing is chosen here: the code and the name came from the reply that
     * listed the row. With no code kept, one sentence says so and nothing is sent.
     */
    fun switchMode(teamKey: String?) {
        val code = usual.code
        if (code.isBlank()) {
            speak(NO_MODE_KEPT)
            return
        }
        val name = usual.name.ifBlank { "this mode" }
        if (settings.askBeforeSwitch) {
            val team = TeamSize.byKey(teamKey ?: usual.teamKey) ?: TeamSize.SOLO
            _state.value = _state.value.copy(
                pendingSwitch = PendingSwitch(code, name, team.key, "$name, ${team.label}")
            )
            speak("Switch to $name, ${team.label}?")
            return
        }
        launchSwitch(code, name, teamKey)
    }

    /** He said yes to the switch question. */
    fun confirmSwitch() {
        val pending = _state.value.pendingSwitch ?: return
        _state.value = _state.value.copy(pendingSwitch = null)
        launchSwitch(pending.code, pending.name, pending.teamKey)
    }

    /** He said no. Nothing is sent. */
    fun cancelSwitch() {
        if (_state.value.pendingSwitch == null) return
        _state.value = _state.value.copy(pendingSwitch = null)
        speak("No switch made.")
    }

    /** A shortcut, a search result or a yes: switch with no questions. */
    internal fun launchSwitch(code: String, name: String, teamKey: String?) {
        val team = TeamSize.byKey(teamKey ?: usual.teamKey) ?: TeamSize.SOLO
        // A Reload code saved in an earlier slot names its old map. Send the
        // live map's code for the same play type, team size and Ranked state.
        // On a cold start the live list is not read yet, so read it once on IO
        // before resolving that old code.
        val reloadName = BattleRoyale.modeName(BattleRoyale.GAME_RELOAD, null)
        if (BattleRoyale.rows.isEmpty() &&
            (BattleRoyale.isReloadCode(code) || name == reloadName)
        ) {
            val gen = sessionGeneration
            viewModelScope.launch {
                withContext(Dispatchers.IO) {
                    runCatching { ModeFeed(tokenProvider = { Session.epicToken() }).load() }
                }
                if (gen != sessionGeneration) return@launch
                val liveReload = BattleRoyale.currentReloadCode(code)
                if (liveReload == null) {
                    speak(RELOAD_MAP_NOT_RESOLVED)
                    return@launch
                }
                launchResolvedSwitch(liveReload, reloadName, team)
            }
            return
        }
        val liveReload = BattleRoyale.currentReloadCode(code)
        launchResolvedSwitch(
            code = liveReload ?: code,
            name = if (liveReload != null) reloadName else name,
            team = team
        )
    }

    private fun launchResolvedSwitch(code: String, name: String, team: TeamSize) {
        val target = ChangeTarget(
            name = name,
            kind = TargetKind.PLAYLIST,
            code = code
        )
        runChange(PendingChange(target, team.key), privacy = null)
    }

    /**
     * One change, in his order: mode, team size, fill, privacy, then the read-back.
     *
     * The state sentence is spoken before anything is sent. A second tap while
     * this runs hears [ChangeGate.LOADING] and sends nothing.
     */
    internal fun runChange(pending: PendingChange, privacy: Joinability?) {
        if (!changeGate.begin()) {
            speak(ChangeGate.LOADING)
            return
        }
        val gen = sessionGeneration
        val pauseAtStart = partyPauseEpoch()
        if (!partyShellInFront()) {
            // The app is paused: refuse the change before it speaks or sends.
            changeGate.end()
            return
        }
        fun live(): Boolean =
            gen == sessionGeneration && partyShellInFront() && partyPauseEpoch() == pauseAtStart
        launchWithLoading {
            try {
                val target = pending.target
                val team = pending.teamKey?.let { TeamSize.byKey(it) }
                if (team == null) {
                    if (!live()) return@launchWithLoading
                    speak("That team size is not in the app's list. Nothing was sent.")
                    return@launchWithLoading
                }
                // A search row carries its own link title (for example "Squad"),
                // while the party record names the mode (for example "Battle
                // Royale"). Read back against the canonical mode name for the
                // target's playlist code.
                val modeName = target.code?.trim()?.takeIf { it.isNotEmpty() }
                    ?.let { ModeNames.title(it) } ?: target.name
                val account = withContext(Dispatchers.IO) { Session.accountId() }
                if (gen != sessionGeneration) return@launchWithLoading
                if (!live()) return@launchWithLoading
                val now = PartyNowReader.of(
                    partyState, usual, account.orEmpty(), _state.value.joinability
                )
                // Keep the live party's Fill for the "Now" line, even when the
                // target is Solo: the line describes the party before the change.
                // His answer wins, then the live party, then the value he chose to save.
                // A solo target has no fill step, so it never sends or speaks Fill.
                val chosenFill = if (pending.hasFillStep) {
                    FillForChange.of(pending.fill, _state.value.partyFill, usual.fill)
                } else null
                if (chosenFill == null && pending.hasFillStep) {
                    if (!live()) return@launchWithLoading
                    if (!fillControlVisible(_state.value)) {
                        // No Home Fill switch is on screen (no party, or a Solo party).
                        // Ask Fill with the existing question instead of dead-ending.
                        _state.value = _state.value.copy(shell = _state.value.shell.askFill(pending))
                        speak(FillForChange.ASK)
                    } else {
                        speak(FillForChange.MISSING)
                    }
                    return@launchWithLoading
                }
                // Keep the live party's Fill for the "Now" line. The chosen Fill
                // is used only for the write and the after-state.
                // A privacy write always carries a fresh invite permission: the
                // cached value may be stale, and an unknown value sends nothing.
                val invite = if (privacy != null) {
                    readInvitePermission(account.orEmpty())
                } else {
                    null
                }
                if (gen != sessionGeneration) return@launchWithLoading
                if (!live()) return@launchWithLoading
                if (privacy != null && invite == null) {
                    speak(PartyPrivacy.INVITE_NOT_READ)
                    return@launchWithLoading
                }
                speak(ChangeVoice.now(now))
                // Let the sentence be read before the first request starts.
                delay(1_200)
                if (gen != sessionGeneration) return@launchWithLoading
                if (!live()) return@launchWithLoading

                val runner = ModeChange(
                    launch = { key, chosenTeam ->
                        val switcher = ModeSwitch(
                            tokenProvider = { Session.launchToken() },
                            failure = { Session.launchFailureSentence() }
                        )
                        // The code the reply gave for this row, and its own name.
                        switcher.launchCode(target.code ?: key, chosenTeam, target.name)
                    },
                    setFill = { fill ->
                        PartyFill({ Session.epicToken() }, { account }).set(fill)
                    },
                    setPrivacy = { joinability ->
                        PartyPrivacy({ Session.epicToken() }, { account })
                            .set(joinability, invite ?: InvitePermission.ANY_MEMBER)
                    },
                    readBack = {
                        readBackNow(modeName, target.code, team.key, chosenFill, privacy) {
                            !live()
                        }
                    }
                )
                val outcome = withContext(Dispatchers.IO) {
                    runner.run(
                        ChangeRequest(
                            modeKey = target.code.orEmpty(),
                            modeName = modeName,
                            teamKey = team.key,
                            fill = chosenFill,
                            privacy = privacy
                        ),
                        now,
                        abort = { !live() }
                    )
                }
                if (gen != sessionGeneration) return@launchWithLoading
                if (!live()) return@launchWithLoading
                // The "Now" sentence was spoken before the change; the rest is new.
                speak(outcome.sentences.drop(1).joinToString(" "))
                if (!outcome.ok) {
                    log(outcome.detail)
                    return@launchWithLoading
                }
                if (!live()) return@launchWithLoading
                val acceptedPartyId = partyState.party?.id.orEmpty()
                if (acceptedPartyId.isNotBlank()) {
                    PartyTeamMemory.remember(acceptedPartyId, target.code, team.key)
                }
                val code = target.code
                if (!code.isNullOrBlank()) {
                    usual = UsualMode(
                        code = code,
                        name = modeName,
                        teamKey = team.key,
                        fill = chosenFill?.on ?: usual.fill
                    )
                    _state.value = _state.value.copy(usualMode = usual)
                }
                if (settings.vibrateOnSwitch) vibrate()
                afterModeSwitch(gen, live = { live() })
            } finally {
                changeGate.end()
            }
        }
    }

    /**
     * Read the party back after a change. Up to four reads, because the client
     * writes its new record a moment after the launch link reaches it.
     */
    private fun readBackNow(
        modeName: String,
        modeCode: String?,
        teamKey: String,
        fill: Fill?,
        privacy: Joinability?,
        aborted: () -> Boolean = { false }
    ): PartyNow? {
        // Runs on the worker thread inside ModeChange.run, so the token read here
        // is off the UI thread.
        val gen = sessionGeneration
        if (aborted()) return null
        val account = Session.accountId() ?: return null
        val token = Session.launchToken() ?: return null
        var last: PartyNow? = null
        repeat(4) { attempt ->
            if (aborted()) return null
            val state = runCatching {
                LegacyPartyRead(
                    transport = UrlConnectionTransport(),
                    accessToken = { token },
                    selfAccountId = account,
                    log = { line -> log(line, gen) },
                    renewToken = { Session.freshEpicToken() }
                ).state()
            }.getOrNull() ?: return@repeat
            if (aborted()) return null
            partyState = state
            val privacyState = runCatching {
                PartyPrivacy({ Session.epicToken() }, { account }).read().getOrNull()
            }.getOrNull()
            if (aborted()) return null
            val rawNow = PartyNowReader.of(state, usual, account, privacyState?.joinability)
            val partyCode = state.party?.let { PartyStatusLine.playlistCode(it, account) }
            val codeMatches = !modeCode.isNullOrBlank() &&
                partyCode?.equals(modeCode, ignoreCase = true) == true
            // A non-family code has no team-size suffix, so the party size is not
            // the team size: accept the team key that was requested when the code matches.
            val acceptRequestedTeam = codeMatches && PartyStatusLine.teamFromCode(partyCode) == null
            val now = rawNow.copy(
                modeName = if (codeMatches && !rawNow.modeName.equals(modeName, ignoreCase = true)) {
                    modeName
                } else {
                    rawNow.modeName
                },
                teamKey = if (acceptRequestedTeam) teamKey else rawNow.teamKey,
                teamWord = if (acceptRequestedTeam) {
                    TeamSize.byKey(teamKey)?.let { BattleRoyale.teamWord(it) } ?: rawNow.teamWord
                } else {
                    rawNow.teamWord
                },
                teamFromPartySize = if (acceptRequestedTeam) false else rawNow.teamFromPartySize
            )
            last = now
            val backTeam = now.teamKey
                ?: PartyStatusLine.teamFromCode(now.teamWord)
                ?: TeamSize.values().firstOrNull {
                    it.label.equals(now.teamWord, ignoreCase = true)
                }?.key
                ?: now.teamWord
            val matches = (now.modeName.equals(modeName, ignoreCase = true) || codeMatches) &&
                backTeam.equals(teamKey, ignoreCase = true) &&
                (fill == null || now.fill == fill) &&
                (privacy == null || now.joinability == privacy)
            if (matches) return now
            if (attempt < 3) {
                Thread.sleep(900)
                if (aborted()) return null
            }
        }
        return if (aborted()) null else last
    }

    /** A short buzz, so he feels that the switch worked. */
    internal fun vibrate() {
        runCatching {
            val vibrator = getApplication<Application>()
                .getSystemService(Vibrator::class.java) ?: return
            vibrator.vibrate(VibrationEffect.createOneShot(40L, VibrationEffect.DEFAULT_AMPLITUDE))
        }
    }

    /** One tap on a search result: the same steps as a live mode row. */
    fun switchToResult(result: ModeResult) {
        openTarget(searchRow(result))
    }

    internal suspend fun afterModeSwitch(
        gen: Long = sessionGeneration,
        live: () -> Boolean = { true }
    ) {
        val pauseAtStart = partyPauseEpoch()
        fun stillLive(): Boolean =
            gen == sessionGeneration && live() && partyShellInFront() &&
                partyPauseEpoch() == pauseAtStart
        if (gen != sessionGeneration) return
        if (!stillLive()) return
        val account = withContext(Dispatchers.IO) { Session.accountId().orEmpty() }
        if (gen != sessionGeneration) return
        if (!stillLive()) return
        val line = PartyStatusLine.text(partyState, account, usual, settings.wording)
        StatusCache.save(getApplication(), line, usual)
        if (!stillLive()) return
        _state.value = _state.value.copy(usualMode = usual, statusLine = line)
        if (!stillLive()) return
        refreshPartyInternal()
    }

    /** The widget button and the home screen shortcut land here. */
    fun switchUsualMode() {
        switchMode(usual.teamKey)
    }

    /** Bumped for each typed query and live search, so an old answer never clears a new busy flag. */
    private var searchAttempt = 0L

    /**
     * He typed in the search box. Nothing is sent and no list is typed in here:
     * the rows arrive only when he asks Fortnite for them.
     */
    fun searchModes(query: String) {
        searchAttempt += 1
        _state.value = _state.value.copy(
            searchResults = emptyList(),
            searchBusy = false,
            searchQuery = query,
            searchFinishedFor = null
        )
    }

    /** Ask Epic for live matches by name, with their player counts. Typing stays offline. */
    fun searchLive() {
        val query = _state.value.searchQuery.trim()
        if (query.isBlank()) return
        val gen = sessionGeneration
        val pauseAtStart = partyPauseEpoch()
        if (!partyShellInFront()) return
        val attemptId = ++searchAttempt
        _state.value = _state.value.copy(searchBusy = true, searchFinishedFor = null)
        viewModelScope.launch {
            val attempt = withContext(Dispatchers.IO) {
                val account = Session.accountId()
                val token = Session.epicToken().orEmpty()
                if (account == null || token.isBlank()) {
                    null
                } else {
                    runCatching {
                        try {
                            ModeSearch(DiscoveryTransport(), token, account).search(query)
                        } catch (error: com.fortnitecloud.discovery.DiscoveryHttpException) {
                            if (error.response.status != 401) throw error
                            val fresh = Session.freshEpicToken()
                            if (fresh.isNullOrBlank() || fresh == token) throw error
                            ModeSearch(DiscoveryTransport(), fresh, account).search(query)
                        }
                    }.getOrNull()
                }
            }
            // A sign-out, a pause or a changed query makes this answer stale.
            val stale = gen != sessionGeneration || !partyShellInFront() ||
                partyPauseEpoch() != pauseAtStart ||
                _state.value.searchQuery.trim() != query ||
                attemptId != searchAttempt
            if (stale) {
                // Do not leave Search stuck busy, but never clear a newer search's busy flag.
                if (gen == sessionGeneration && attemptId == searchAttempt) {
                    _state.value = _state.value.copy(searchBusy = false)
                }
                return@launch
            }
            val live = attempt
            if (live == null) {
                _state.value = _state.value.copy(searchBusy = false, searchFinishedFor = null)
                speak(SEARCH_NOT_AVAILABLE)
            } else {
                _state.value = _state.value.copy(
                    searchResults = live,
                    searchBusy = false,
                    searchFinishedFor = query,
                    notice = if (_state.value.notice == SEARCH_NOT_AVAILABLE) "" else _state.value.notice
                )
            }
        }
    }

    // The Mode screen's live list -----------------------------------------------

    /**
     * Read the live mode names once after sign-in, with no line said.
     *
     * The party line and the party mode change need a name for the party's
     * playlist code. Before, the names were only read when the Mode tab opened,
     * so a fresh start said the party mode was not known. This one background
     * read fills the names; a failure says nothing and the Mode tab still loads
     * its own list.
     */
    fun prefetchModeNames() {
        if (BattleRoyale.rows.isNotEmpty()) return
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                runCatching { ModeFeed(tokenProvider = { Session.epicToken() }).load() }
            }
        }
    }

    /**
     * The Mode screen opened. One read of the links API, unless it was already
     * read; a list that came back empty is tried again on the next open.
     */
    fun loadModes() {
        val current = _state.value
        if (current.modeListLoading) return
        if (current.modeListLoaded && BattleRoyale.rows.isNotEmpty()) return
        refreshModes()
    }

    private var modeListDropped = false

    internal override fun modeListResumed() {
        if (!modeListDropped) return
        modeListDropped = false
        if (!_state.value.modeListLoaded) refreshModes()
    }

    /** He pressed Refresh. Always asks Epic, once. */
    fun refreshModes() {
        if (_state.value.modeListLoading) return
        val gen = sessionGeneration
        val pauseAtStart = partyPauseEpoch()
        if (!partyShellInFront()) return
        _state.value = _state.value.copy(modeListLoading = true)
        viewModelScope.launch {
            val feed = ModeFeed(tokenProvider = { Session.epicToken() })
            val attempt = withContext(Dispatchers.IO) {
                runCatching { feed.load() }
            }
            fun live(): Boolean =
                gen == sessionGeneration && partyShellInFront() &&
                    partyPauseEpoch() == pauseAtStart
            if (!live()) {
                // Drop a late answer, and never leave Refresh stuck busy after a pause.
                if (gen == sessionGeneration) {
                    _state.value = _state.value.copy(modeListLoading = false)
                    modeListDropped = true
                    if (partyShellInFront()) modeListResumed()
                }
                return@launch
            }
            val pairs = attempt.getOrNull().orEmpty()
            modeListDropped = false
            if (pairs.isEmpty()) {
                // A failed refresh keeps the good list from before, and the
                // sentence says which of the two it is.
                val hadList = BattleRoyale.rows.isNotEmpty()
                val note = if (hadList) {
                    ModeFeed.REFRESH_FAILED_SENTENCE
                } else {
                    val reason = when (val error = attempt.exceptionOrNull()) {
                        is com.fortnitecloud.discovery.DiscoveryHttpException -> error.message
                        is com.fortnitecloud.discovery.DiscoveryFailure -> error.message
                        is com.fortnitecloudsync.data.token.TokenRepair.StillRefused -> error.message
                        else -> null
                    }
                    reason ?: ModeFeed.FAILED_SENTENCE
                }
                log(note, gen)
                _state.value = _state.value.copy(
                    modeListLoading = false,
                    modeListLoaded = hadList,
                    modeListNote = note
                )
            } else {
                _state.value = _state.value.copy(
                    modeListLoading = false,
                    modeListLoaded = true,
                    modeListNote = ""
                )
                log("Fortnite's live mode list is loaded.", gen)
            }
        }
    }

    /**
     * One tap on a Battle Royale team size.
     *
     * The pair names its own playlist code and its own team size, so no team-size
     * question is asked and Fill and privacy are left as they are. The mode's one
     * Ranked switch chooses between the normal code and the ranked code for the
     * same game, map, play type and team size. With Ranked on and no ranked code
     * for that team size, the normal code is sent and the sentence says why.
     */
    fun startBattleRoyale(pair: BattleRoyalePair) {
        if (!changeGate.begin()) {
            speak(ChangeGate.LOADING)
            return
        }
        val gen = sessionGeneration
        val pauseAtStart = partyPauseEpoch()
        if (!partyShellInFront()) {
            changeGate.end()
            return
        }
        fun live(): Boolean =
            gen == sessionGeneration && partyShellInFront() && partyPauseEpoch() == pauseAtStart
        launchWithLoading {
            try {
                val account = withContext(Dispatchers.IO) { Session.accountId() }
                if (gen != sessionGeneration) return@launchWithLoading
                if (!live()) return@launchWithLoading
                val pick = BattleRoyale.pick(pair)
                val chosen = if (pick.sentence != null) {
                    if (!live()) return@launchWithLoading
                    speak(pick.sentence)
                    // Let the sentence be read before the launch starts.
                    delay(1_200)
                    if (gen != sessionGeneration) return@launchWithLoading
                    if (!live()) return@launchWithLoading
                    // Resolve again after the wait, in case Reload's slot changed.
                    BattleRoyale.pick(pair).pair
                } else {
                    pick.pair
                }
                if (gen != sessionGeneration) return@launchWithLoading
                if (!live()) return@launchWithLoading
                val report = withContext(Dispatchers.IO) {
                    ModeSwitch(
                        tokenProvider = { Session.launchToken() },
                        failure = { Session.launchFailureSentence() }
                    ).launchCode(chosen.code, chosen.team.key, chosen.modeName)
                }
                if (gen != sessionGeneration) return@launchWithLoading
                if (!live()) return@launchWithLoading
                logDetail("Battle Royale ${chosen.mode.name} ${chosen.team.key}: ${report.detail}")
                speak(report.spoken)
                if (!report.ok) return@launchWithLoading
                // The proof is the party record, not the reply: the code has to be
                // the one the party carries now.
                val held = withContext(Dispatchers.IO) {
                    readPartyCodeNow(account, chosen.code) { !live() }
                }
                if (gen != sessionGeneration) return@launchWithLoading
                if (!live()) return@launchWithLoading
                when {
                    held == null -> speak(BattleRoyale.NOT_READ)
                    held.equals(chosen.code, ignoreCase = true) -> {
                        if (!live()) return@launchWithLoading
                        speak(BattleRoyale.confirmed(chosen))
                        val acceptedPartyId = partyState.party?.id.orEmpty()
                        if (acceptedPartyId.isNotBlank()) {
                            PartyTeamMemory.remember(acceptedPartyId, chosen.code, chosen.team.key)
                        }
                        usual = UsualMode(
                            code = chosen.code,
                            name = chosen.modeName,
                            teamKey = chosen.team.key,
                            fill = usual.fill
                        )
                        _state.value = _state.value.copy(usualMode = usual)
                        if (settings.vibrateOnSwitch) vibrate()
                    }
                    else -> speak(BattleRoyale.notHeld(chosen))
                }
                if (!live()) return@launchWithLoading
                afterModeSwitch(gen, live = { live() })
            } finally {
                changeGate.end()
            }
        }
    }

    /**
     * The playlist code the party record carries now, read up to four times.
     *
     * The game writes its own record a moment after the launch link reaches it, so
     * a first read that still holds the old code, or no code, is not a failure:
     * the reads continue until the sent code is held. Null means no read answered
     * a party at all, which is said as not read.
     */
    private fun readPartyCodeNow(
        account: String?,
        expected: String,
        aborted: () -> Boolean = { false }
    ): String? {
        val gen = sessionGeneration
        if (aborted()) return null
        val token = Session.launchToken() ?: return null
        val reader = LegacyPartyRead(
            transport = UrlConnectionTransport(),
            accessToken = { token },
            selfAccountId = account.orEmpty(),
            log = { line -> log(line, gen) },
            renewToken = { Session.freshEpicToken() }
        )
        var last: String? = null
        repeat(4) { attempt ->
            if (aborted()) return null
            val state = runCatching { reader.state() }.getOrNull()
            if (state != null) {
                if (aborted()) return null
                partyState = state
                val code = state.party?.let {
                    PartyStatusLine.playlistCode(it, account.orEmpty())
                }
                last = code
                if (code != null && code.equals(expected, ignoreCase = true)) return code
            }
            if (attempt < 3) {
                Thread.sleep(900)
                if (aborted()) return null
            }
        }
        return if (aborted()) null else last
    }

    /** Says which kind of target it is, then starts that target's own steps. */
    private fun openTarget(row: SearchRow) {
        val target = ChangeTarget.row(row)
        _state.value = _state.value.copy(shell = _state.value.shell.choose(target))
        speak(target.kindSpoken)
        // A record with no team size offers none, so the team size he already
        // plays is used. One playlist code serves every team size, and a change
        // with no team size could never be sent.
        if (target.teams.isEmpty()) {
            val team = startTeam(row, usual.teamKey)
            _state.value = _state.value.copy(shell = _state.value.shell.startChange(team))
        }
    }

    // Home ----------------------------------------------------------------------

    /**
     * Read what Home shows: his level and XP from the athena profile, then the
     * live party.
     *
     * The level is a plain number with no cap. A failed read says so and keeps no
     * number, so Home never shows an old level as if it were read now.
     */
    fun refreshHome() {
        if (_state.value.homeBusy) return
        val gen = sessionGeneration
        _state.value = _state.value.copy(homeBusy = true)
        viewModelScope.launch {
            val account = withContext(Dispatchers.IO) { Session.accountId() }
            if (gen != sessionGeneration) return@launch
            if (account == null) {
                _state.value = _state.value.copy(
                    homeBusy = false,
                    homeNote = "Not signed in. Sign in to Epic to read your level."
                )
                return@launch
            }
            val bearer = withContext(Dispatchers.IO) { Session.epicToken() }
            if (gen != sessionGeneration) return@launch
            if (bearer.isNullOrBlank()) {
                _state.value = _state.value.copy(
                    homeBusy = false,
                    homeNote = Session.lastFailureSentence()
                        ?: "Your Epic sign-in is not working, so your level was not read."
                )
                return@launch
            }
            val fresh = withContext(Dispatchers.IO) {
                AthenaQuery.read(UrlConnectionTransport(), bearer, account)
            }
            if (gen != sessionGeneration) return@launch
            _state.value = if (fresh == null) {
                _state.value.copy(
                    homeBusy = false,
                    homeLevelRead = true,
                    homeNote = "Your level did not load. Stay on Home to try again."
                )
            } else {
                _state.value.copy(
                    homeBusy = false,
                    homeLevelRead = true,
                    homeLevel = fresh.bookLevel ?: fresh.level,
                    homeXp = fresh.xp,
                    homeNote = ""
                )
            }
        }
    }

    // The cloud file list ---------------------------------------------------------

    /**
     * Read the cloud file list. The settings editor needs it to find the settings
     * file that Epic holds, so the list stays a small read with no screen of its
     * own. Nothing is downloaded, uploaded or deleted from here.
     */
    internal suspend fun refreshFilesInternal() = withContext(Dispatchers.IO) {
        val gen = sessionGeneration
        val account = Session.accountId()
        if (gen != sessionGeneration) return@withContext
        // The saved sign-in lives in encrypted storage: never read it on the UI thread.
        if (!authRepository.isAuthenticated) {
            log("Not signed in to Epic. Sign in to Epic, then refresh the file list.", gen)
            return@withContext
        }
        log("Reading your Epic cloud storage file list now.", gen)
        cloudRepository.listFiles(true)
            .onSuccess { (files, filteredCount) ->
                if (gen != sessionGeneration || account != Session.accountId()) return@withContext
                val msg = if (filteredCount > 0) {
                    "Found ${files.size} files in cloud storage (filtered $filteredCount restricted files)"
                } else {
                    "Found ${files.size} files in cloud storage"
                }
                log(msg, gen)
                _state.value = _state.value.copy(
                    cloudFiles = files,
                    cloudStatus = "Cloud sync: ${files.size} files, checked at " +
                        EpicTime.formatHourMinuteSecond(EpicTime.nowMillis())
                )
            }
            .onFailure { e ->
                if (gen != sessionGeneration || account != Session.accountId()) return@withContext
                log("Failed to list files: ${e.message}", gen)
            }
    }

    /**
     * Keep the party facts Home reads. The mode line is built from these alone,
     * so a saved value can never stand in for the live party.
     */
    /** The party was read: Home's mode line is filled from this read alone. */
    override fun onPartyRead(party: PartyState, accountId: String) {
        notePartyFacts(party, accountId)
    }

    internal fun notePartyFacts(party: PartyState?, accountId: String = Session.accountId().orEmpty()) {
        val liveParty = party?.party?.takeIf { it.id.isNotBlank() }
        if (liveParty == null) {
            _state.value = _state.value.copy(
                partyPlaylist = null,
                partyTeam = null,
                partyModeKnown = false,
                partyFill = null
            )
            return
        }
        val liveFill = PartyFactsReader.fillOf(party, accountId)
        val facts = PartyFactsReader.of(party, accountId)
        if (facts == null) {
            _state.value = _state.value.copy(
                partyPlaylist = null,
                partyTeam = null,
                partyModeKnown = false,
                partyFill = liveFill ?: _state.value.partyFill
            )
            return
        }
        _state.value = _state.value.copy(
            partyPlaylist = facts.playlist,
            partyTeam = facts.team,
            partyModeKnown = true,
            partyFill = facts.fill ?: liveFill ?: _state.value.partyFill
        )
    }
}
