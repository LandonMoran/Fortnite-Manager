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
import com.fortnitecloudsync.data.DiscoverFeed
import com.fortnitecloudsync.data.DiscoverList
import com.fortnitecloudsync.data.DiscoverRow
import com.fortnitecloudsync.data.DiscoverTap
import com.fortnitecloudsync.data.afterFailedRefresh
import com.fortnitecloudsync.data.DownloadSaver
import com.fortnitecloudsync.data.Fill
import com.fortnitecloudsync.data.InvitePermission
import com.fortnitecloudsync.data.Joinability
import com.fortnitecloudsync.data.DiscoverNames
import com.fortnitecloudsync.data.DiscoverVersion
import com.fortnitecloudsync.data.DiscoverVersions
import com.fortnitecloudsync.data.LauncherClient
import com.fortnitecloudsync.data.TargetKind
import com.fortnitecloudsync.data.ModeChange
import com.fortnitecloudsync.data.ModeSwitch
import com.fortnitecloudsync.data.PartyChanges
import com.fortnitecloudsync.data.PartyFill
import com.fortnitecloudsync.data.PartyNow
import com.fortnitecloudsync.data.PartyNowReader
import com.fortnitecloudsync.data.PendingChange
import com.fortnitecloudsync.data.PartyPrivacy
import com.fortnitecloudsync.data.PartyStatusLine
import com.fortnitecloudsync.data.ResultDetail
import com.fortnitecloudsync.data.SharedPreferencesAppSettingsStore
import com.fortnitecloudsync.data.Session
import com.fortnitecloudsync.service.LinkService
import com.fortnitecloudsync.data.ShellState
import com.fortnitecloudsync.data.ShellTab
import com.fortnitecloudsync.data.StatusCache
import com.fortnitecloudsync.data.TeamSize
import com.fortnitecloudsync.data.UsualMode
import com.fortnitecloudsync.data.Wording
import com.fortnitecloudsync.data.model.CloudFile
import com.fortnitecloudsync.data.token.SessionKeeper
import com.fortnitecloudsync.data.token.SignInProof
import com.fortnitecloudsync.data.model.FortniteSetting
import com.fortnitecloudsync.data.model.SettingsGroup
import com.fortnitecloudsync.data.model.SettingsTab
import com.fortnitecloud.discovery.DiscoverySignInException
import com.fortnitecloud.discovery.ModeResult
import com.fortnitecloud.discovery.ModeSearch
import com.fortnitecloud.discovery.UrlConnectionTransport as DiscoveryTransport
import com.fortnitecloudsync.eosparties.AcceptPartyInvite
import com.fortnitecloudsync.eosparties.EosPartyApi
import com.fortnitecloudsync.eosparties.FetchPartyState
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
import java.text.ParsePosition
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/** The tab bar and the Mode tab: the switch, the search, the switch question. */
abstract class MainViewModelShell(application: Application) : MainViewModelAppSettings(application) {

    // The shell ------------------------------------------------------------------

    fun selectTab(tab: ShellTab) {
        _state.value = _state.value.copy(shell = _state.value.shell.open(tab))
        if (tab == ShellTab.PARTY) {
            // The Party tab opened: a party failure from before is forgotten.
            Session.retryParty()
            loadFriends()
            refreshParty()
            // The link is kept by the foreground service, so it stays up when the
            // app is not in front. A phone without a saved sign-in starts nothing.
            LinkService.start(getApplication())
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

    /** Fill was answered: ask privacy next. */
    fun chooseFill(fill: Fill) {
        if (_state.value.shell.pendingChange == null) return
        _state.value = _state.value.copy(shell = _state.value.shell.withFill(fill))
    }

    /**
     * Privacy was answered: send the change now, in his order. On an island the
     * answer is the island's own state: private, or public.
     */
    fun choosePrivacy(open: Boolean) {
        val pending = _state.value.shell.pendingChange ?: return
        _state.value = _state.value.copy(shell = _state.value.shell.stopChange())
        if (pending.target.isIsland) {
            runIslandChange(pending.target, private = !open)
        } else {
            runChange(pending, if (open) Joinability.OPEN else Joinability.INVITE_ONLY)
        }
    }

    /**
     * Privacy was left alone: send the change without touching privacy. An island
     * always has a privacy state, so it has no such answer and nothing is sent.
     */
    fun keepPrivacy() {
        val pending = _state.value.shell.pendingChange ?: return
        if (pending.target.isIsland) return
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
                pendingSwitch = PendingSwitch(code, name, team.key, "$name, ${team.key}")
            )
            speak("Switch to $name, ${team.key}?")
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
        val target = ChangeTarget(name = name, kind = TargetKind.PLAYLIST, code = code)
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
        launchWithLoading {
            try {
                val target = pending.target
                val team = pending.teamKey?.let { TeamSize.byKey(it) }
                if (team == null) {
                    speak("That team size is not in the app's list. Nothing was sent.")
                    return@launchWithLoading
                }
                val account = Session.accountId()
                var now = PartyNowReader.of(
                    partyState, usual, account.orEmpty(), _state.value.joinability
                )
                // A solo target has no fill, so the state line does not speak one.
                if (!pending.hasFillStep) now = now.copy(fill = null)
                // A team change always carries Fill. His answer wins, then the live
                // party, then the value he chose to save. Without one, nothing is
                // sent: a party PATCH with no fill would reset the setting.
                val chosenFill = if (pending.hasFillStep) {
                    FillForChange.of(pending.fill, _state.value.partyFill, usual.fill)
                } else {
                    null
                }
                if (pending.hasFillStep) {
                    if (chosenFill == null) {
                        speak(FillForChange.MISSING)
                        return@launchWithLoading
                    }
                    now = now.copy(fill = chosenFill)
                }
                // A privacy write carries the invite permission. It is never
                // guessed: when the app has not read it, one read is made first,
                // and an unknown value sends nothing.
                val invite = if (privacy != null) {
                    invitePermission ?: readInvitePermission(account.orEmpty())
                } else {
                    null
                }
                if (privacy != null && invite == null) {
                    speak(PartyPrivacy.INVITE_NOT_READ)
                    return@launchWithLoading
                }
                speak(ChangeVoice.now(now))
                // Let the sentence be read before the first request starts.
                delay(1_200)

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
                        readBackNow(target.name, team.key, pending.fill, privacy)
                    }
                )
                val outcome = withContext(Dispatchers.IO) {
                    runner.run(
                        ChangeRequest(
                            modeKey = target.code.orEmpty(),
                            modeName = target.name,
                            teamKey = team.key,
                            fill = chosenFill,
                            privacy = privacy
                        ),
                        now
                    )
                }
                // The "Now" sentence was spoken before the change; the rest is new.
                speak(outcome.sentences.drop(1).joinToString(" "))
                if (!outcome.ok) {
                    log(outcome.detail)
                    return@launchWithLoading
                }
                val code = target.code
                if (!code.isNullOrBlank()) {
                    usual = UsualMode(
                        code = code,
                        name = target.name,
                        teamKey = team.key,
                        fill = if (pending.hasFillStep) pending.fill?.on ?: usual.fill else usual.fill
                    )
                    _state.value = _state.value.copy(usualMode = usual)
                }
                if (settings.vibrateOnSwitch) vibrate()
                afterModeSwitch()
            } finally {
                changeGate.end()
            }
        }
    }

    /**
     * A Creative island, in its own steps: the island is started, then its privacy
     * is written, and the words are the island's two states. No fill is asked or
     * sent: an island has no fill.
     */
    internal fun runIslandChange(target: ChangeTarget, private: Boolean) {
        if (!changeGate.begin()) {
            speak(ChangeGate.LOADING)
            return
        }
        launchWithLoading {
            try {
                val account = Session.accountId() ?: return@launchWithLoading
                // The invite permission is read before anything is sent, so a
                // missing value stops the change instead of overwriting it.
                val invite = invitePermission ?: readInvitePermission(account)
                if (invite == null) {
                    speak(PartyPrivacy.INVITE_NOT_READ)
                    return@launchWithLoading
                }
                val report = withContext(Dispatchers.IO) {
                    ModeSwitch(
                        tokenProvider = { Session.launchToken() },
                        failure = { Session.launchFailureSentence() }
                    ).startCreativeIsland(target.code.orEmpty(), target.name)
                }
                logDetail("Island ${target.code}: ${report.detail}")
                speak(report.spoken)
                if (!report.ok) return@launchWithLoading
                val join = if (private) Joinability.INVITE_ONLY else Joinability.OPEN
                val privacy = withContext(Dispatchers.IO) {
                    PartyPrivacy({ Session.epicToken() }, { account })
                        .set(join, invite)
                }
                speak(
                    if (privacy.ok) {
                        if (private) ChangeVoice.islandPrivate() else ChangeVoice.islandPublic()
                    } else {
                        privacy.spoken
                    }
                )
                if (settings.vibrateOnSwitch) vibrate()
                afterModeSwitch()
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
        teamKey: String,
        fill: Fill?,
        privacy: Joinability?
    ): PartyNow? {
        val account = Session.accountId() ?: return null
        val api = partyApi() ?: return null
        var last: PartyNow? = null
        repeat(4) { attempt ->
            val state = runCatching { FetchPartyState(api).state() }.getOrNull() ?: return@repeat
            partyState = state
            val privacyState = runCatching {
                PartyPrivacy({ Session.epicToken() }, { account }).read().getOrNull()
            }.getOrNull()
            val now = PartyNowReader.of(state, usual, account, privacyState?.joinability)
            last = now
            val matches = now.modeName.equals(modeName, ignoreCase = true) &&
                now.teamWord.equals(teamKey, ignoreCase = true) &&
                (fill == null || now.fill == fill) &&
                (privacy == null || now.joinability == privacy)
            if (matches) return now
            if (attempt < 3) Thread.sleep(900)
        }
        return last
    }

    /** A short buzz, so he feels that the switch worked. */
    internal fun vibrate() {
        runCatching {
            val vibrator = getApplication<Application>()
                .getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator ?: return
            vibrator.vibrate(VibrationEffect.createOneShot(40L, VibrationEffect.DEFAULT_AMPLITUDE))
        }
    }

    /** One tap on a search result: the same steps as a Discover row. */
    fun switchToResult(result: ModeResult) {
        openTarget(discoverSearchRow(result))
    }

    internal suspend fun afterModeSwitch() {
        val line = PartyStatusLine.text(partyState, Session.accountId().orEmpty(), usual, settings.wording)
        StatusCache.save(getApplication(), line, usual)
        _state.value = _state.value.copy(usualMode = usual, statusLine = line)
        refreshPartyInternal()
    }

    /** The widget button and the home screen shortcut land here. */
    fun switchUsualMode() {
        switchMode(usual.teamKey)
    }

    /**
     * He typed in the search box. Nothing is sent and no list is typed in here:
     * the rows arrive only when he asks Fortnite for them.
     */
    fun searchModes(query: String) {
        _state.value = _state.value.copy(searchResults = emptyList(), searchBusy = false, searchQuery = query)
    }

    /** Ask Epic for live matches, with their player counts. Typing stays offline. */
    fun searchLive() {
        val query = _state.value.searchQuery.trim()
        if (query.isBlank()) return
        val account = Session.accountId()
        val token = Session.epicToken().orEmpty()
        // A typed code needs a signed-in account and a discovery token. Nothing is
        // sent with no auth, and the code case says the one sentence for it.
        if (account == null || token.isBlank()) {
            if (ModeSearch.looksLikeCode(query)) speak(DiscoverySignInException.LOOKUP)
            return
        }
        _state.value = _state.value.copy(searchBusy = true)
        viewModelScope.launch {
            val attempt = withContext(Dispatchers.IO) {
                runCatching {
                    val transport = DiscoveryTransport()
                    // A typed code needs the discovery token for its player count.
                    // The app asks for one first, so a lookup never goes out with
                    // no auth; when Epic gives none, nothing is sent and one
                    // sentence says why.
                    val discoveryToken = if (ModeSearch.looksLikeCode(query)) {
                        // The stored version first, then the launcher. There is no
                        // seed version inside the app.
                        val version = DiscoverVersion.read()
                            ?: LauncherClient(transport).liveVersion()
                        val branch = version?.let { DiscoverVersions.tokenBranchOf(it) }
                        if (branch == null) {
                            ""
                        } else {
                            ModeSearch(transport, token, "", account)
                                .fetchDiscoveryAccessToken(branch)
                        }
                    } else {
                        ""
                    }
                    ModeSearch(transport, token, discoveryToken, account).search(query)
                }
            }
            if (_state.value.searchQuery.trim() != query) return@launch
            val live = attempt.getOrNull()
            if (live == null) {
                _state.value = _state.value.copy(searchBusy = false)
                // A missing discovery token has its own sentence; every other
                // failure keeps the line the tab had before.
                speak(
                    (attempt.exceptionOrNull() as? DiscoverySignInException)?.sentence
                        ?: "Live search is not available. Showing your modes."
                )
            } else {
                _state.value = _state.value.copy(searchResults = live, searchBusy = false)
            }
        }
    }

    // The Mode screen's live list -----------------------------------------------

    /**
     * The Mode screen opened. One read of Fortnite's Discover page, unless it was
     * already read; a list that came back empty is tried again on the next open.
     */
    fun loadDiscover() {
        val current = _state.value
        if (current.discoverLoading) return
        if (current.discoverLoaded && current.discoverPanels.isNotEmpty()) return
        refreshDiscover()
    }

    /** He pressed Refresh. Always asks Epic, once. */
    fun refreshDiscover() {
        if (_state.value.discoverLoading) return
        _state.value = _state.value.copy(discoverLoading = true)
        viewModelScope.launch {
            val feed = DiscoverFeed(
                tokenProvider = { Session.epicToken() },
                accountId = { Session.accountId() }
            )
            val attempt = withContext(Dispatchers.IO) {
                runCatching { feed.load() }
            }
            val panels = attempt.getOrNull().orEmpty()
            if (panels.isEmpty()) {
                // A failed refresh keeps the good list from before, and the
                // sentence says which of the two it is. With no list at all the
                // screen shows no row and offers Try again.
                val kept = afterFailedRefresh(_state.value.discoverPanels)
                // What stopped the read, in one sentence he can act on: a refused
                // sign-in, a refused game version, a missing list, or no answer.
                val reason = when (val error = attempt.exceptionOrNull()) {
                    is com.fortnitecloud.discovery.DiscoveryHttpException -> error.message
                    is com.fortnitecloud.discovery.DiscoveryFailure -> error.message
                    is com.fortnitecloudsync.data.token.TokenRepair.StillRefused -> error.message
                    else -> null
                }
                log(kept.note)
                _state.value = _state.value.copy(
                    discoverPanels = kept.panels,
                    discoverLoading = false,
                    discoverLoaded = true,
                    discoverNote = if (kept.panels.isEmpty()) reason ?: kept.note else kept.note
                )
            } else {
                // Keep each code with the name Epic gave it, so the party line can
                // name its own code without a list typed in here.
                DiscoverNames.remember(panels)
                _state.value = _state.value.copy(
                    discoverPanels = panels,
                    discoverLoading = false,
                    discoverLoaded = true,
                    discoverNote = ""
                )
                log(
                    "Fortnite's live mode list is loaded. Version " +
                        "${feed.versionUsed ?: "unknown"} (${feed.branchSource.spoken})."
                )
            }
        }
    }

    /**
     * One tap on a Discover row. The kind is said before the controls, and the kind
     * decides the steps: a playlist asks its team size, fill and privacy; a Creative
     * island asks privacy only, and never fill.
     */
    fun switchToDiscover(row: DiscoverRow) {
        openTarget(row)
    }

    /**
     * One tap on a Battle Royale team size.
     *
     * The pair names its own playlist code and its own team size, so no team-size
     * question is asked and Fill and privacy are left as they are. The code goes on
     * the launch link, and then the party record is read back for that same code:
     * the change is only said to have taken when the party itself carries it.
     */
    fun startBattleRoyale(pair: BattleRoyalePair) {
        if (!changeGate.begin()) {
            speak(ChangeGate.LOADING)
            return
        }
        launchWithLoading {
            try {
                val account = Session.accountId()
                val api = partyApi() ?: return@launchWithLoading
                val report = withContext(Dispatchers.IO) {
                    ModeSwitch(
                        tokenProvider = { Session.launchToken() },
                        failure = { Session.launchFailureSentence() }
                    ).launchCode(pair.code, pair.team.key, pair.modeName)
                }
                logDetail("Battle Royale ${pair.mode.name} ${pair.team.key}: ${report.detail}")
                speak(report.spoken)
                if (!report.ok) return@launchWithLoading
                // The proof is the party record, not the reply: the code has to be
                // the one the party carries now.
                val held = withContext(Dispatchers.IO) { readPartyCodeNow(api, account) }
                when {
                    held == null -> speak(BattleRoyale.NOT_READ)
                    held.equals(pair.code, ignoreCase = true) -> {
                        speak(BattleRoyale.confirmed(pair))
                        usual = UsualMode(
                            code = pair.code,
                            name = pair.modeName,
                            teamKey = pair.team.key,
                            fill = usual.fill
                        )
                        _state.value = _state.value.copy(usualMode = usual)
                        if (settings.vibrateOnSwitch) vibrate()
                    }
                    else -> speak(BattleRoyale.notHeld(pair))
                }
                afterModeSwitch()
            } finally {
                changeGate.end()
            }
        }
    }

    /**
     * The playlist code the party record carries now, read up to four times.
     *
     * The game writes its own record a moment after the launch link reaches it, so
     * a first read that names no code is not a failure. Null means no read answered
     * a party at all, which is said as not read.
     */
    private fun readPartyCodeNow(api: EosPartyApi, account: String?): String? {
        var last: String? = null
        repeat(4) { attempt ->
            val state = runCatching { FetchPartyState(api).state() }.getOrNull() ?: return last
            partyState = state
            val code = state.party?.let {
                PartyStatusLine.playlistCode(it, account.orEmpty())
            }
            last = code
            if (code != null) return code
            if (attempt < 3) Thread.sleep(900)
        }
        return last
    }

    /** Says which kind of target it is, then starts that target's own steps. */
    private fun openTarget(row: DiscoverRow) {
        if (row.isIsland) {
            val target = ChangeTarget.island(row.code, row.title)
            _state.value = _state.value.copy(shell = _state.value.shell.startIslandChange(target))
            speak(target.kindSpoken)
            return
        }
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
        _state.value = _state.value.copy(homeBusy = true)
        viewModelScope.launch {
            val account = Session.accountId()
            if (account == null) {
                _state.value = _state.value.copy(
                    homeBusy = false,
                    homeNote = "Not signed in. Sign in to Epic to read your level."
                )
                return@launch
            }
            val bearer = withContext(Dispatchers.IO) { Session.epicToken() }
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
    internal suspend fun refreshFilesInternal() {
        if (!authRepository.isAuthenticated) {
            log("Not signed in to Epic. Sign in to Epic, then refresh the file list.")
            return
        }
        log("Reading your Epic cloud storage file list now.")
        cloudRepository.listFiles(true)
            .onSuccess { (files, filteredCount) ->
                val msg = if (filteredCount > 0) {
                    "Found ${files.size} files in cloud storage (filtered $filteredCount restricted files)"
                } else {
                    "Found ${files.size} files in cloud storage"
                }
                log(msg)
                _state.value = _state.value.copy(
                    cloudFiles = files,
                    cloudStatus = "Cloud sync: ${files.size} files, checked at " +
                        timestampFormat.format(Date())
                )
            }
            .onFailure { e ->
                log("Failed to list files: ${e.message}")
            }
    }

    /**
     * Keep the party facts Home reads. The mode line is built from these alone,
     * so a saved value can never stand in for the live party.
     */
    /** The party was read: Home's mode line is filled from this read alone. */
    override fun onPartyRead(party: PartyState) {
        notePartyFacts(party)
    }

    internal fun notePartyFacts(party: PartyState?) {
        val facts = PartyFactsReader.of(party, Session.accountId().orEmpty())
        if (facts == null) {
            _state.value = _state.value.copy(
                partyPlaylist = null,
                partyTeam = null,
                partyModeKnown = false
            )
            return
        }
        _state.value = _state.value.copy(
            partyPlaylist = facts.playlist,
            partyTeam = facts.team,
            partyModeKnown = true,
            partyFill = facts.fill ?: _state.value.partyFill
        )
    }
}

/**
 * Said by the mode shortcut when no mode has been picked on this install. No code
 * is kept, so nothing can be sent and the app does not choose one itself.
 */
internal const val NO_MODE_KEPT =
    "No mode is saved yet. Pick one from Fortnite's mode list once, then the shortcut works."

/**
 * The Fill value a team change is sent with.
 *
 * His answer comes first, then the live party, then the value he chose to save.
 * A change with no Fill at all is not sent: the party PATCH would reset the
 * setting with a guessed value.
 */
internal object FillForChange {

    const val MISSING =
        "Fill is not known for this party, so nothing was sent. Turn Fill on or off on the Party tab first."

    fun of(chosen: Fill?, live: Fill?, saved: Boolean?): Fill? =
        chosen ?: live ?: saved?.let { if (it) Fill.ON else Fill.OFF }
}

/**
 * One search result, as the Discover row a tap starts.
 *
 * A result whose title is blank is not named from its code: a mnemonic is a code,
 * not a name, so the row says it has no name.
 */
internal fun discoverSearchRow(result: ModeResult): DiscoverRow = DiscoverRow(
    code = result.code,
    title = result.title.trim().ifBlank { DiscoverList.UNNAMED_ROW },
    playersNow = result.playersNow,
    teamSize = result.teamSize
)

/** The live party facts Home reads: the playlist, the team size and Fill. */
data class LivePartyFacts(val playlist: String, val team: String, val fill: Fill?)

/** Reads the three facts from the party record, and nothing from a saved value. */
object PartyFactsReader {

    fun of(state: PartyState?, accountId: String): LivePartyFacts? {
        val party = state?.party ?: return null
        val code = PartyStatusLine.playlistCode(party, accountId) ?: return null
        val named = PartyStatusLine.describe(code) ?: return null
        val team = named.second?.let { PartyWords.teamWord(it) }
            ?: PartyWords.teamWord(fromSize(party.memberIds.size))
        return LivePartyFacts(
            playlist = named.first,
            team = team,
            fill = PartyStatusLine.fillSetting(party, accountId)?.let { if (it) Fill.ON else Fill.OFF }
        )
    }

    /** A party of one is Solo. Battle Royale sends one code for every team size. */
    private fun fromSize(size: Int): String = when {
        size <= 1 -> "solo"
        size == 2 -> "duo"
        size == 3 -> "trio"
        else -> "squad"
    }
}
