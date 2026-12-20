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
import com.fortnitecloudsync.data.CreativeIslandPrivacy
import com.fortnitecloudsync.data.CreativeMode
import com.fortnitecloudsync.data.DownloadSaver
import com.fortnitecloudsync.data.Fill
import com.fortnitecloudsync.data.InvitePermission
import com.fortnitecloudsync.data.IslandLaunchPrivacy
import com.fortnitecloudsync.data.IslandPrivacyWriteReport
import com.fortnitecloudsync.data.Joinability
import com.fortnitecloudsync.data.ModeFeed
import com.fortnitecloudsync.data.SearchRow
import com.fortnitecloudsync.data.TargetKind
import com.fortnitecloudsync.data.ModeChange
import com.fortnitecloudsync.data.ModeNames
import com.fortnitecloudsync.data.ModeReadBack
import com.fortnitecloudsync.data.ModeReadBackVerdict
import com.fortnitecloudsync.data.ModeReadBackWait
import com.fortnitecloudsync.data.ModeSwitch
import com.fortnitecloudsync.data.SwitchReport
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
import com.fortnitecloud.discovery.CreativeIsland
import com.fortnitecloud.discovery.CreativeIslands
import com.fortnitecloud.discovery.IslandPrivacy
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

internal const val SEARCH_NOT_AVAILABLE = "Live search is not available. Showing your modes."

internal const val RELOAD_MAP_NOT_RESOLVED =
    "The live Reload map could not be loaded, so nothing was sent."

abstract class MainViewModelShell(application: Application) : MainViewModelAppSettings(application) {

    fun selectTab(tab: ShellTab) {
        _state.value = _state.value.copy(shell = _state.value.shell.open(tab))
        if (tab == ShellTab.PARTY) {
            Session.retryParty()
            loadFriends()
            refreshParty(announce = true)
            LinkService.startOffMain(getApplication())
        }
    }

    fun cancelModeChoice() {
        _state.value = _state.value.copy(shell = _state.value.shell.stopChoosing())
    }

    
    fun chooseTeam(teamKey: String) {
        val target = _state.value.shell.choosingTarget ?: return
        val team = TeamSize.byKey(teamKey) ?: return
        if (team !in target.teams) return
        _state.value = _state.value.copy(shell = _state.value.shell.startChange(team.key))
    }

    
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

    
    fun keepFill() {
        val pending = _state.value.shell.pendingChange ?: return
        val fill = FillForChange.of(null, _state.value.partyFill, usual.fill)
        if (fill == null) {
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

    
    fun choosePrivacy(open: Boolean) {
        val pending = _state.value.shell.pendingChange ?: return
        _state.value = _state.value.copy(shell = _state.value.shell.stopChange())
        runChange(pending, if (open) Joinability.OPEN else Joinability.INVITE_ONLY)
    }

    
    fun keepPrivacy() {
        val pending = _state.value.shell.pendingChange ?: return
        _state.value = _state.value.copy(shell = _state.value.shell.stopChange())
        runChange(pending, null)
    }

    
    fun cancelChange() {
        if (_state.value.shell.pendingChange == null) return
        _state.value = _state.value.copy(shell = _state.value.shell.stopChange())
        speak("No change made.")
    }

    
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

    
    fun confirmSwitch() {
        val pending = _state.value.pendingSwitch ?: return
        _state.value = _state.value.copy(pendingSwitch = null)
        launchSwitch(pending.code, pending.name, pending.teamKey)
    }

    
    fun cancelSwitch() {
        if (_state.value.pendingSwitch == null) return
        _state.value = _state.value.copy(pendingSwitch = null)
        speak("No switch made.")
    }

    
    internal fun launchSwitch(code: String, name: String, teamKey: String?) {
        val team = TeamSize.byKey(teamKey ?: usual.teamKey) ?: TeamSize.SOLO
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

    
    internal fun runChange(pending: PendingChange, privacy: Joinability?) {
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
                val target = pending.target
                val team = pending.teamKey?.let { TeamSize.byKey(it) }
                if (team == null) {
                    if (!live()) return@launchWithLoading
                    speak("That team size is not in the app's list. Nothing was sent.")
                    return@launchWithLoading
                }
                val modeName = target.code?.trim()?.takeIf { it.isNotEmpty() }
                    ?.let { ModeNames.title(it) } ?: target.name
                val account = withContext(Dispatchers.IO) { Session.accountId() }
                if (gen != sessionGeneration) return@launchWithLoading
                if (!live()) return@launchWithLoading
                val now = PartyNowReader.of(
                    partyState, usual, account.orEmpty(), _state.value.joinability
                )
                val chosenFill = if (pending.hasFillStep) {
                    FillForChange.of(pending.fill, _state.value.partyFill, usual.fill)
                } else null
                if (chosenFill == null && pending.hasFillStep) {
                    if (!live()) return@launchWithLoading
                    if (!fillControlVisible(_state.value)) {
                        _state.value = _state.value.copy(shell = _state.value.shell.askFill(pending))
                        speak(FillForChange.ASK)
                    } else {
                        speak(FillForChange.MISSING)
                    }
                    return@launchWithLoading
                }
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
                delay(1_200)
                if (gen != sessionGeneration) return@launchWithLoading
                if (!live()) return@launchWithLoading

                changeBeforeCode = partyState.party?.let {
                    PartyStatusLine.playlistCode(it, account.orEmpty())
                }
                val runner = ModeChange(
                    launch = { key, chosenTeam ->
                        val switcher = ModeSwitch(
                            tokenProvider = { Session.launchToken() },
                            failure = { Session.launchFailureSentence() }
                        )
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

    
    private fun readBackNow(
        modeName: String,
        modeCode: String?,
        teamKey: String,
        fill: Fill?,
        privacy: Joinability?,
        aborted: () -> Boolean = { false }
    ): PartyNow? {
        val gen = sessionGeneration
        if (aborted()) return null
        val account = Session.accountId() ?: return null
        val token = Session.launchToken() ?: return null
        val beforeCode = changeBeforeCode
        val reader = LegacyPartyRead(
            transport = UrlConnectionTransport(),
            accessToken = { token },
            selfAccountId = account,
            log = { line -> log(line, gen) },
            renewToken = { Session.freshEpicToken() }
        )
        fun readOnce(): Pair<PartyNow, String?>? {
            if (aborted()) return null
            val state = runCatching { reader.state() }.getOrNull() ?: return null
            if (aborted()) return null
            partyState = state
            val privacyState = if (privacy != null) {
                runCatching {
                    PartyPrivacy({ Session.epicToken() }, { account }).read().getOrNull()
                }.getOrNull()
            } else null
            if (aborted()) return null
            val rawNow = PartyNowReader.of(state, usual, account, privacyState?.joinability)
            val partyCode = state.party?.let { PartyStatusLine.playlistCode(it, account) }
            val codeMatches = !modeCode.isNullOrBlank() &&
                partyCode?.equals(modeCode, ignoreCase = true) == true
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
            return now to partyCode
        }
        val expected = modeCode.orEmpty()
        val result: ModeReadBack<Pair<PartyNow, String?>> = ModeReadBackWait.await(
            expected = expected,
            beforeCode = beforeCode,
            aborted = aborted,
            isOtherMode = { code ->
                if (expected.isBlank()) true
                else BattleRoyale.isPairCode(code) || !BattleRoyale.isPairCode(expected)
            },
            codeOf = { pair -> pair.second },
            matches = { (now, partyCode) ->
                val codeMatches = !modeCode.isNullOrBlank() &&
                    partyCode?.equals(modeCode, ignoreCase = true) == true
                val backTeam = now.teamKey
                    ?: PartyStatusLine.teamFromCode(now.teamWord)
                    ?: TeamSize.values().firstOrNull {
                        it.label.equals(now.teamWord, ignoreCase = true)
                    }?.key
                    ?: now.teamWord
                (now.modeName.equals(modeName, ignoreCase = true) || codeMatches) &&
                    backTeam.equals(teamKey, ignoreCase = true) &&
                    (fill == null || now.fill == fill) &&
                    (privacy == null || now.joinability == privacy)
            },
            read = { readOnce() }
        )
        val last = result.last ?: return null
        return if (result.verdict == ModeReadBackVerdict.NOT_CONFIRMED) {
            last.first.copy(readUnconfirmed = true)
        } else {
            last.first
        }
    }

    
    internal fun vibrate() {
        runCatching {
            val vibrator = getApplication<Application>()
                .getSystemService(Vibrator::class.java) ?: return
            vibrator.vibrate(VibrationEffect.createOneShot(40L, VibrationEffect.DEFAULT_AMPLITUDE))
        }
    }

    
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

    
    fun switchUsualMode() {
        switchMode(usual.teamKey)
    }

    
    private var searchAttempt = 0L

    
    fun searchModes(query: String) {
        searchAttempt += 1
        _state.value = _state.value.copy(
            searchResults = emptyList(),
            searchBusy = false,
            searchQuery = query,
            searchFinishedFor = null
        )
    }

    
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
            val stale = gen != sessionGeneration || !partyShellInFront() ||
                partyPauseEpoch() != pauseAtStart ||
                _state.value.searchQuery.trim() != query ||
                attemptId != searchAttempt
            if (stale) {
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

    
    fun prefetchModeNames() {
        if (BattleRoyale.rows.isNotEmpty()) return
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                runCatching { ModeFeed(tokenProvider = { Session.epicToken() }).load() }
            }
        }
    }

    
    fun loadModes() {
        val current = _state.value
        if (current.modeListLoading) return
        if (current.modeListLoaded && BattleRoyale.rows.isNotEmpty()) return
        refreshModes()
    }

    private var modeListDropped = false

    
    @Volatile
    private var changeBeforeCode: String? = null

    internal override fun modeListResumed() {
        if (!modeListDropped) return
        modeListDropped = false
        if (!_state.value.modeListLoaded) refreshModes()
    }

    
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
                    delay(1_200)
                    if (gen != sessionGeneration) return@launchWithLoading
                    if (!live()) return@launchWithLoading
                    BattleRoyale.pick(pair).pair
                } else {
                    pick.pair
                }
                if (gen != sessionGeneration) return@launchWithLoading
                if (!live()) return@launchWithLoading
                val beforeCode = partyState.party?.let {
                    PartyStatusLine.playlistCode(it, account.orEmpty())
                }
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
                val held = withContext(Dispatchers.IO) {
                    readPartyCodeNow(account, chosen.code, beforeCode) { !live() }
                }
                if (gen != sessionGeneration) return@launchWithLoading
                if (!live()) return@launchWithLoading
                when (held.verdict) {
                    ModeReadBackVerdict.CONFIRMED -> {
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
                    ModeReadBackVerdict.NOT_HELD -> speak(BattleRoyale.notHeld(chosen))
                    ModeReadBackVerdict.NOT_CONFIRMED -> speak(BattleRoyale.NOT_READ)
                }
                if (!live()) return@launchWithLoading
                afterModeSwitch(gen, live = { live() })
            } finally {
                changeGate.end()
            }
        }
    }

    
    // Creative islands ---------------------------------------------------------

    private var creativeSearchAttempt = 0L
    private var creativeLookupAttempt = 0L
    private var creativePrivacyAttempt = 0L

    /** Typing in the Creative search field clears the last answer, like the mode search. */
    fun creativeQuery(text: String) {
        creativeSearchAttempt += 1
        creativeLookupAttempt += 1
        creativePrivacyAttempt += 1
        _state.value = _state.value.copy(
            creativeQuery = text,
            creativeSearchBusy = false,
            creativeLookupBusy = false,
            creativeResults = emptyList(),
            creativeSelected = null,
            creativePrivacyBusy = false,
            creativePrivacyChoice = IslandLaunchPrivacy.PUBLIC,
            creativeNote = ""
        )
    }

    /** Typing an island code cancels a code lookup that has not answered yet. */
    fun creativeCode(text: String) {
        creativeLookupAttempt += 1
        _state.value = _state.value.copy(
            creativeCodeInput = text,
            creativeLookupBusy = false,
            creativeNote = ""
        )
    }

    /** Leaving the Creative screen cancels its pending reads so none can speak on the Mode list. */
    fun closeCreative() {
        creativeSearchAttempt += 1
        creativeLookupAttempt += 1
        creativePrivacyAttempt += 1
        _state.value = _state.value.copy(
            creativeSearchBusy = false,
            creativeLookupBusy = false,
            creativePrivacyBusy = false,
            creativePrivacyChoice = IslandLaunchPrivacy.PUBLIC,
            creativeNote = ""
        )
    }

    /** Searches fortnite.gg for Creative islands by name. No Epic sign-in is needed. */
    fun searchCreative() {
        val query = _state.value.creativeQuery.trim()
        if (query.isEmpty()) {
            speak(CreativeMode.EMPTY_QUERY)
            return
        }
        if (!partyShellInFront()) return
        val gen = sessionGeneration
        val pauseAtStart = partyPauseEpoch()
        creativeLookupAttempt += 1
        creativePrivacyAttempt += 1
        val attemptId = ++creativeSearchAttempt
        _state.value = _state.value.copy(
            creativeSearchBusy = true,
            creativeLookupBusy = false,
            creativeResults = emptyList(),
            creativeSelected = null,
            creativePrivacyBusy = false,
            creativePrivacyChoice = IslandLaunchPrivacy.PUBLIC,
            creativeNote = ""
        )
        viewModelScope.launch {
            val attempt = withContext(Dispatchers.IO) {
                runCatching { CreativeIslands().search(query) }
            }
            val stale = gen != sessionGeneration || !partyShellInFront() ||
                partyPauseEpoch() != pauseAtStart ||
                _state.value.creativeQuery.trim() != query ||
                attemptId != creativeSearchAttempt
            if (stale) {
                if (gen == sessionGeneration && attemptId == creativeSearchAttempt) {
                    _state.value = _state.value.copy(creativeSearchBusy = false)
                }
                return@launch
            }
            val islands = attempt.getOrNull()
            if (islands == null) {
                val line = creativeFailure(attempt.exceptionOrNull(), CreativeIslands.SEARCH_FAILED)
                _state.value = _state.value.copy(creativeSearchBusy = false, creativeNote = line)
                speak(line)
            } else {
                val note = if (islands.isEmpty()) {
                    "No Creative islands match \"$query\". Try a shorter name."
                } else {
                    ""
                }
                _state.value = _state.value.copy(
                    creativeSearchBusy = false,
                    creativeResults = islands,
                    creativeNote = note
                )
                if (note.isNotBlank()) speak(note)
            }
        }
    }

    /** Looks up one island code, then reads its queue privacy beside the result. */
    fun lookupCreativeCode() {
        val raw = _state.value.creativeCodeInput.trim()
        val code = CreativeIsland.normalizeCode(raw)
        if (code == null) {
            val line = CreativeIslands.BAD_CODE
            _state.value = _state.value.copy(creativeNote = line)
            speak(line)
            return
        }
        if (!partyShellInFront()) return
        val gen = sessionGeneration
        val pauseAtStart = partyPauseEpoch()
        creativeSearchAttempt += 1
        creativePrivacyAttempt += 1
        val attemptId = ++creativeLookupAttempt
        _state.value = _state.value.copy(
            creativeSearchBusy = false,
            creativeLookupBusy = true,
            creativeResults = emptyList(),
            creativeSelected = null,
            creativePrivacyBusy = false,
            creativePrivacyChoice = IslandLaunchPrivacy.PUBLIC,
            creativeNote = ""
        )
        viewModelScope.launch {
            val attempt = withContext(Dispatchers.IO) {
                runCatching { CreativeIslands().byCode(code) }
            }
            val stale = gen != sessionGeneration || !partyShellInFront() ||
                partyPauseEpoch() != pauseAtStart ||
                CreativeIsland.normalizeCode(_state.value.creativeCodeInput) != code ||
                attemptId != creativeLookupAttempt
            if (stale) {
                if (gen == sessionGeneration && attemptId == creativeLookupAttempt) {
                    _state.value = _state.value.copy(creativeLookupBusy = false)
                }
                return@launch
            }
            val island = attempt.getOrNull()
            if (island == null) {
                val line = if (attempt.isFailure) {
                    creativeFailure(attempt.exceptionOrNull(), CreativeIslands.CODE_LOOKUP_FAILED)
                } else {
                    CreativeMode.NO_MATCH
                }
                _state.value = _state.value.copy(creativeLookupBusy = false, creativeNote = line)
                speak(line)
            } else {
                _state.value = _state.value.copy(
                    creativeLookupBusy = false,
                    creativeSelected = island,
                    creativeResults = emptyList(),
                    creativeNote = ""
                )
                // Show the Epic result now. The privacy page is read beside it and
                // never holds up the selected island or the Start button.
                if (island.privacy == IslandPrivacy.UNKNOWN) {
                    speak("Selected ${island.spokenTitle}. Reading the island's privacy.")
                    readIslandPrivacy(island)
                } else {
                    speak(
                        "Selected ${island.spokenTitle}. " +
                            CreativeMode.privacySpoken(island.privacy, _state.value.creativePrivacyChoice)
                    )
                }
            }
        }
    }

    /** Chooses a listed island and reads its queue privacy when it is not known yet. */
    fun chooseCreativeIsland(island: CreativeIsland) {
        if (!partyShellInFront()) return
        val needsPrivacy = island.privacy == IslandPrivacy.UNKNOWN
        creativePrivacyAttempt += 1
        _state.value = _state.value.copy(
            creativeSelected = island,
            creativePrivacyBusy = needsPrivacy,
            creativePrivacyChoice = IslandLaunchPrivacy.PUBLIC,
            creativeNote = ""
        )
        if (!needsPrivacy) {
            speak(
                "Selected ${island.spokenTitle}. " +
                    CreativeMode.privacySpoken(island.privacy, _state.value.creativePrivacyChoice)
            )
        } else {
            speak("Selected ${island.spokenTitle}. Reading the island's privacy.")
            readIslandPrivacy(island)
        }
    }

    /** Chooses Public or Private for a Party choice island. Nothing is sent yet. */
    fun chooseCreativePrivacy(privacy: IslandLaunchPrivacy) {
        val island = _state.value.creativeSelected ?: return
        if (island.privacy != IslandPrivacy.PARTY_CHOICE) return
        if (_state.value.isLoading) return
        _state.value = _state.value.copy(creativePrivacyChoice = privacy)
        speak(CreativeMode.privacyChoiceSpoken(privacy))
    }

    /**
     * Reads the selected island's queue privacy beside the selected island.
     * Only the same island is updated. The result is announced only while the
     * app is still in front, so a late reply cannot speak over another tab.
     */
    private fun readIslandPrivacy(island: CreativeIsland) {
        val gen = sessionGeneration
        val pauseAtStart = partyPauseEpoch()
        val privacyId = ++creativePrivacyAttempt
        val code = island.code
        _state.value = _state.value.copy(creativePrivacyBusy = true)
        viewModelScope.launch {
            val privacy = withContext(Dispatchers.IO) {
                runCatching { CreativeIslands().privacy(code) }
                    .getOrDefault(IslandPrivacy.UNKNOWN)
            }
            if (gen != sessionGeneration || privacyId != creativePrivacyAttempt) return@launch
            val current = _state.value.creativeSelected
            if (current?.code != code) return@launch
            val updated = current.copy(privacy = privacy)
            _state.value = _state.value.copy(
                creativeSelected = updated,
                creativeResults = _state.value.creativeResults.map {
                    if (it.code == code) it.copy(privacy = privacy) else it
                },
                creativePrivacyBusy = false
            )
            if (!partyShellInFront() || partyPauseEpoch() != pauseAtStart) return@launch
            val line = if (privacy == IslandPrivacy.UNKNOWN) {
                "Island privacy for ${updated.spokenTitle} was not read. " +
                    "The island starts with Fortnite's default."
            } else {
                "Island privacy for ${updated.spokenTitle}. " +
                    CreativeMode.privacySpoken(privacy, _state.value.creativePrivacyChoice)
            }
            speak(line)
        }
    }

    /**
     * Starts the selected island. A Party choice island first writes its
     * chosen Public or Private launch privacy to the party and reads the party
     * back; only then does the launch link get sent.
     */
    fun startCreativeIsland() {
        val island = _state.value.creativeSelected
        if (island == null) {
            speak(CreativeMode.NO_ISLAND_CHOSEN)
            return
        }
        if (_state.value.creativePrivacyBusy) {
            speak(CreativeMode.PRIVACY_WAITING)
            return
        }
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
        creativePrivacyAttempt += 1
        val choice = _state.value.creativePrivacyChoice
        fun live(): Boolean =
            gen == sessionGeneration && partyShellInFront() && partyPauseEpoch() == pauseAtStart
        launchWithLoading {
            try {
                val outcome: Pair<IslandPrivacyWriteReport?, SwitchReport?> = withContext(Dispatchers.IO) {
                    val account = Session.accountId()
                    val privacyReport = if (island.privacy == IslandPrivacy.PARTY_CHOICE) {
                        CreativeIslandPrivacy(
                            tokenProvider = { Session.epicToken() },
                            accountIdProvider = { account }
                        ).set(choice)
                    } else {
                        null
                    }
                    val blocked = privacyReport != null && !privacyReport.ok &&
                        !(privacyReport.partyMissing && choice == IslandLaunchPrivacy.PUBLIC)
                    if (blocked) {
                        privacyReport to null
                    } else {
                        val launch = ModeSwitch(
                            tokenProvider = { Session.launchToken() },
                            failure = { Session.launchFailureSentence() }
                        ).startCreativeIsland(island.code, island.spokenTitle)
                        privacyReport to launch
                    }
                }
                if (gen != sessionGeneration) return@launchWithLoading
                if (!live()) return@launchWithLoading
                val (privacyReport, launchReport) = outcome
                if (privacyReport != null) {
                    logDetail("Creative privacy ${island.code}: ${privacyReport.detail}")
                }
                if (launchReport == null) {
                    speak(privacyReport?.spoken ?: CreativeMode.PRIVACY_WAITING)
                    return@launchWithLoading
                }
                logDetail("Creative island ${island.code}: ${launchReport.detail}")
                val spoken = if (privacyReport?.ok == true) {
                    "${privacyReport.spoken} ${launchReport.spoken}"
                } else {
                    launchReport.spoken
                }
                speak(spoken)
                if (launchReport.ok && settings.vibrateOnSwitch) vibrate()
            } finally {
                changeGate.end()
            }
        }
    }

    private fun creativeFailure(error: Throwable?, fallback: String): String {
        val sentence = when (error) {
            is com.fortnitecloud.discovery.DiscoveryFailure -> error.message
            is com.fortnitecloud.discovery.DiscoveryHttpException -> error.message
            else -> null
        }
        return sentence?.takeIf { it.isNotBlank() && it.endsWith(".") } ?: fallback
    }

    private fun readPartyCodeNow(
        account: String?,
        expected: String,
        beforeCode: String?,
        aborted: () -> Boolean = { false }
    ): ModeReadBack<PartyState> {
        val gen = sessionGeneration
        if (aborted()) {
            return ModeReadBack(null, null, ModeReadBackVerdict.NOT_CONFIRMED, aborted = true)
        }
        val token = Session.launchToken()
            ?: return ModeReadBack(null, null, ModeReadBackVerdict.NOT_CONFIRMED)
        val reader = LegacyPartyRead(
            transport = UrlConnectionTransport(),
            accessToken = { token },
            selfAccountId = account.orEmpty(),
            log = { line -> log(line, gen) },
            renewToken = { Session.freshEpicToken() }
        )
        return ModeReadBackWait.await(
            expected = expected,
            beforeCode = beforeCode,
            aborted = aborted,
            isOtherMode = { code -> BattleRoyale.isPairCode(code) },
            codeOf = { state ->
                state.party?.let { PartyStatusLine.playlistCode(it, account.orEmpty()) }
            },
            read = {
                if (aborted()) null else {
                    val state = runCatching { reader.state() }.getOrNull()
                    if (state != null && !aborted()) partyState = state
                    state
                }
            }
        )
    }

    
    private fun openTarget(row: SearchRow) {
        val target = ChangeTarget.row(row)
        _state.value = _state.value.copy(shell = _state.value.shell.choose(target))
        speak(target.kindSpoken)
        if (target.teams.isEmpty()) {
            val team = startTeam(row, usual.teamKey)
            _state.value = _state.value.copy(shell = _state.value.shell.startChange(team))
        }
    }

    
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

    
    internal suspend fun refreshFilesInternal() = withContext(Dispatchers.IO) {
        val gen = sessionGeneration
        val account = Session.accountId()
        if (gen != sessionGeneration) return@withContext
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
