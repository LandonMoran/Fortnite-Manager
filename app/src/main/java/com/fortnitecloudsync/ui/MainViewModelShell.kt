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
import com.fortnitecloudsync.data.ChangeGate
import com.fortnitecloudsync.data.ChangeRequest
import com.fortnitecloudsync.data.ChangeVoice
import com.fortnitecloudsync.data.CloudStorageRepository
import com.fortnitecloudsync.data.DiscoverFeed
import com.fortnitecloudsync.data.DiscoverList
import com.fortnitecloudsync.data.DiscoverRow
import com.fortnitecloudsync.data.DiscoverTap
import com.fortnitecloudsync.data.DownloadSaver
import com.fortnitecloudsync.data.Fill
import com.fortnitecloudsync.data.InvitePermission
import com.fortnitecloudsync.data.Joinability
import com.fortnitecloudsync.data.ModeCatalog
import com.fortnitecloudsync.data.GameMode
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
        if (tab == ShellTab.PARTY) refreshParty()
    }

    fun chooseMode(modeKey: String) {
        if (ModeCatalog.byKey(modeKey) == null) return
        _state.value = _state.value.copy(shell = _state.value.shell.choose(modeKey))
    }

    fun cancelModeChoice() {
        _state.value = _state.value.copy(shell = _state.value.shell.stopChoosing())
    }

    /**
     * A team size was said. The app asks fill next, then privacy, one tap each,
     * and sends nothing until the last answer.
     */
    fun chooseTeam(teamKey: String) {
        val mode = _state.value.shell.choosingMode ?: return
        if (TeamSize.byKey(teamKey) == null) return
        _state.value = _state.value.copy(shell = _state.value.shell.startChange(mode.key, teamKey))
    }

    /** Fill was answered: ask privacy next. */
    fun chooseFill(fill: Fill) {
        if (_state.value.shell.pendingChange == null) return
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

    fun switchMode(modeKey: String, teamKey: String?) {
        val mode = ModeCatalog.byKey(modeKey)
        if (mode == null) {
            speak("Unknown mode. Nothing was sent.")
            return
        }
        if (settings.askBeforeSwitch) {
            val team = TeamSize.byKey(teamKey ?: usual.teamKey) ?: TeamSize.SOLO
            _state.value = _state.value.copy(
                pendingSwitch = PendingSwitch(mode.key, team.key, "${mode.name}, ${team.key}")
            )
            speak("Switch to ${mode.name}, ${team.key}?")
            return
        }
        launchSwitch(mode, teamKey)
    }

    /** He said yes to the switch question. */
    fun confirmSwitch() {
        val pending = _state.value.pendingSwitch ?: return
        _state.value = _state.value.copy(pendingSwitch = null)
        val mode = ModeCatalog.byKey(pending.modeKey) ?: return
        launchSwitch(mode, pending.teamKey)
    }

    /** He said no. Nothing is sent. */
    fun cancelSwitch() {
        if (_state.value.pendingSwitch == null) return
        _state.value = _state.value.copy(pendingSwitch = null)
        speak("No switch made.")
    }

    /** A shortcut, a search result or a yes: switch with no questions. */
    internal fun launchSwitch(mode: GameMode, teamKey: String?) {
        val team = TeamSize.byKey(teamKey ?: usual.teamKey) ?: TeamSize.SOLO
        runChange(PendingChange(mode.key, team.key), privacy = null)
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
                val mode = ModeCatalog.byKey(pending.modeKey)
                val team = TeamSize.byKey(pending.teamKey)
                if (mode == null || team == null) {
                    speak("That mode or team size is not in the app's list. Nothing was sent.")
                    return@launchWithLoading
                }
                val account = Session.accountId()
                val now = PartyNowReader.of(
                    partyState, usual, account.orEmpty(), _state.value.joinability
                )
                speak(ChangeVoice.now(now))
                // Let the sentence be read before the first request starts.
                delay(1_200)

                val runner = ModeChange(
                    launch = { key, chosenTeam ->
                        ModeSwitch(
                            tokenProvider = { Session.launchToken() },
                            failure = { Session.launchFailureSentence() }
                        ).launch(key, chosenTeam)
                    },
                    setFill = { fill ->
                        PartyFill({ Session.epicToken() }, { account }).set(fill)
                    },
                    setPrivacy = { joinability ->
                        PartyPrivacy({ Session.epicToken() }, { account })
                            .set(joinability, invitePermission ?: InvitePermission.ANY_MEMBER)
                    },
                    readBack = {
                        readBackNow(mode.name, team.key, pending.fill, privacy)
                    }
                )
                val outcome = withContext(Dispatchers.IO) {
                    runner.run(
                        ChangeRequest(
                            modeKey = mode.key,
                            modeName = mode.name,
                            teamKey = team.key,
                            fill = pending.fill,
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
                usual = UsualMode(
                    modeKey = mode.key,
                    teamKey = team.key,
                    fill = pending.fill?.on ?: usual.fill
                )
                _state.value = _state.value.copy(usualMode = usual)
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

    /** One tap on a search result: switch by its link code. */
    fun switchToResult(result: ModeResult) {
        val team = when (result.teamSize) {
            1 -> "solo"
            2 -> "duo"
            3, 4 -> "squad"
            else -> null
        }
        switchIsland(result.code, team)
    }

    /**
     * One tap on an island or a live code. An island has no fill, so fill is
     * never modelled here: the launch link carries the island, and nothing else.
     */
    internal fun switchIsland(code: String, teamKey: String?) {
        if (!changeGate.begin()) {
            speak(ChangeGate.LOADING)
            return
        }
        launchWithLoading {
            try {
                val now = PartyNowReader.of(
                    partyState, usual, Session.accountId().orEmpty(), _state.value.joinability
                )
                speak(ChangeVoice.now(now))
                delay(1_200)
                val report = withContext(Dispatchers.IO) {
                    ModeSwitch(
                        tokenProvider = { Session.launchToken() },
                        failure = { Session.launchFailureSentence() }
                    ).launchIsland(code, teamKey)
                }
                speak(report.spoken)
                if (!report.ok) return@launchWithLoading
                val named = PartyStatusLine.describe(code)
                val key = named?.first?.let { name ->
                    ModeCatalog.modes.firstOrNull { it.name == name }?.key
                }
                if (key != null) {
                    val team = named?.second ?: teamKey ?: usual.teamKey
                    usual = UsualMode(modeKey = key, teamKey = team, fill = usual.fill)
                    _state.value = _state.value.copy(usualMode = usual)
                }
                afterModeSwitch()
            } finally {
                changeGate.end()
            }
        }
    }

    internal suspend fun afterModeSwitch() {
        val line = PartyStatusLine.text(partyState, Session.accountId().orEmpty(), usual, settings.wording)
        StatusCache.save(getApplication(), line, usual)
        _state.value = _state.value.copy(usualMode = usual, statusLine = line)
        refreshPartyInternal()
    }

    /** The widget button and the home screen shortcut land here. */
    fun switchUsualMode() {
        switchMode(usual.modeKey, usual.teamKey)
    }

    fun searchModes(query: String) {
        _state.value = _state.value.copy(searchQuery = query)
        if (query.isBlank()) {
            _state.value = _state.value.copy(searchResults = emptyList(), searchBusy = false)
            return
        }
        val account = Session.accountId() ?: return
        val token = Session.epicToken().orEmpty()
        val local = ModeSearch(DiscoveryTransport(), token, "", account).searchLocal(query)
        _state.value = _state.value.copy(searchResults = local, searchBusy = false)
    }

    /** Ask Epic for live matches, with their player counts. Typing stays offline. */
    fun searchLive() {
        val query = _state.value.searchQuery.trim()
        if (query.isBlank()) return
        val account = Session.accountId() ?: return
        val token = Session.epicToken().orEmpty()
        _state.value = _state.value.copy(searchBusy = true)
        viewModelScope.launch {
            val live = withContext(Dispatchers.IO) {
                runCatching {
                    ModeSearch(DiscoveryTransport(), token, "", account).search(query)
                }.getOrNull()
            }
            if (_state.value.searchQuery.trim() != query) return@launch
            if (live == null) {
                _state.value = _state.value.copy(searchBusy = false)
                speak("Live search is not available. Showing your modes.")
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
            val panels = withContext(Dispatchers.IO) {
                runCatching { feed.load() }.getOrNull()
            }.orEmpty()
            if (panels.isEmpty()) {
                // One short sentence, and the app's own modes under it.
                log(DiscoverList.FALLBACK_SENTENCE)
                _state.value = _state.value.copy(
                    discoverPanels = emptyList(),
                    discoverLoading = false,
                    discoverLoaded = true,
                    discoverNote = DiscoverList.FALLBACK_SENTENCE
                )
            } else {
                _state.value = _state.value.copy(
                    discoverPanels = panels,
                    discoverLoading = false,
                    discoverLoaded = true,
                    discoverNote = ""
                )
                log(
                    "Fortnite's live mode list is loaded. Branch " +
                        "${feed.branchUsed ?: "unknown"} (${feed.branchSource.spoken})."
                )
            }
        }
    }

    /**
     * One tap on a Discover row. A playlist keeps the proven launch link, and a
     * Creative island sends its code on the same route: one POST, proved live on
     * 2026-12-12. Nothing is spoken as sent unless Epic answered `notified`.
     */
    fun switchToDiscover(row: DiscoverRow) {
        val tap = DiscoverList.tap(row) as DiscoverTap.Launch
        if (tap.island) startIsland(tap.code, row.title) else switchIsland(tap.code, tap.teamKey)
    }

    /**
     * One Creative island code: send it, then say what Epic did. [name] is the
     * row's name, so the confirmation carries the name and never the code.
     */
    internal fun startIsland(code: String, name: String = "the island") {
        launchWithLoading {
            val report = withContext(Dispatchers.IO) {
                ModeSwitch(
                    tokenProvider = { Session.launchToken() },
                    failure = { Session.launchFailureSentence() }
                ).startCreativeIsland(code, name)
            }
            log("Island $code: ${report.detail}")
            speak(report.spoken)
            if (!report.ok) return@launchWithLoading
            afterModeSwitch()
            if (settings.vibrateOnSwitch) vibrate()
        }
    }
}
