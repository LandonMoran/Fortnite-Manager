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
import com.fortnitecloudsync.data.CloudStorageRepository
import com.fortnitecloudsync.data.ChangeGate
import com.fortnitecloudsync.data.ChangeVoice
import com.fortnitecloudsync.data.DownloadSaver
import com.fortnitecloudsync.data.Fill
import com.fortnitecloudsync.data.FriendFilter
import com.fortnitecloudsync.data.InvitePermission
import com.fortnitecloudsync.data.Joinability
import com.fortnitecloudsync.data.ModeSwitch
import com.fortnitecloudsync.data.PartyChanges
import com.fortnitecloudsync.data.PartyFill
import com.fortnitecloudsync.data.PartyPrivacy
import com.fortnitecloudsync.data.PartySpeechTruth
import com.fortnitecloudsync.data.PartyStatusLine
import com.fortnitecloudsync.data.PresenceController
import com.fortnitecloudsync.data.ResultDetail
import com.fortnitecloudsync.data.DataStoreAppSettingsStore
import com.fortnitecloudsync.data.Session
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
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/** The Party tab: one read that fills the list. */
abstract class MainViewModelParty(application: Application) : MainViewModelFields(application) {

    /**
     * One finished party read, handed to whatever sits above this class.
     *
     * The shell is a subclass, so it cannot be called from here by name. Home's
     * mode line is filled in by the override, from this same read.
     */
    internal open fun onPartyRead(party: PartyState, accountId: String = Session.accountId().orEmpty()) {}


    companion object {
        /** The watch reads the party this often while the Party tab is open. */
        const val PARTY_WATCH_MS = 15_000L
    }

    // The Party tab ---------------------------------------------------------------

    // The party watch: the last read, and what was said about each member.
    internal val partyChanges = PartyChanges()

    private var partyWatchJob: Job? = null

    /** True only while the app is in front. A watch never restarts behind another app. */
    private var shellInFront = false

    /** True only while the app is in front, for subclasses that own party actions. */
    internal fun partyShellInFront(): Boolean = shellInFront

    /** The pause counter, for a change that must stop if the app is paused. */
    internal fun partyPauseEpoch(): Long = pauseEpoch

    /** Bumped on every pause, so a read that overlapped a pause drops its result. */
    @Volatile
    private var pauseEpoch = 0L

    /** One party read at a time, so a double tap cannot let an older failure wipe a newer answer. */
    private var partyReadInFlight = false
    private var partyReadGeneration = -1L
    private var partyReadToken = 0L

    /** A refresh that arrived during another read runs once after it. */
    private var pendingRefresh = false
    private var pendingRefreshAnnounce = false

    fun refreshParty(announce: Boolean = true) {
        val gen = sessionGeneration
        if (partyReadInFlight && partyReadGeneration == gen) {
            pendingRefresh = true
            pendingRefreshAnnounce = pendingRefreshAnnounce || announce
            return
        }
        launchWithLoading { refreshPartyInternal(announceResult = announce) }
    }

    /** Run one queued refresh after the current read finishes, unless the session changed. */
    private fun drainPendingPartyRefresh(gen: Long) {
        if (gen != sessionGeneration) {
            pendingRefresh = false
            pendingRefreshAnnounce = false
            return
        }
        if (!shellInFront) {
            pendingRefresh = false
            pendingRefreshAnnounce = false
            return
        }
        if (!pendingRefresh) return
        val announce = pendingRefreshAnnounce
        pendingRefresh = false
        pendingRefreshAnnounce = false
        launchWithLoading { refreshPartyInternal(announceResult = announce) }
    }

    internal suspend fun partyApi(guard: SessionGuard? = null): EosPartyApi? {
        // The token read and mint use the Keystore and the network, so they never
        // run on the UI thread.
        val (account, token, failure) = withContext(Dispatchers.IO) {
            val id = Session.accountId()
            val partyToken = if (id != null) Session.partyToken() else null
            Triple(id, partyToken, Session.partyFailureSentence() ?: Session.lastFailureSentence())
        }
        if (guard != null && !guard.current()) return null
        if (account == null) return null
        if (token == null) {
            if (guard != null && !guard.current()) return null
            if (!shellInFront) return null
            speak(
                failure
                    ?: "Not signed in to Epic. Sign in to Epic, then open the Party tab."
            )
            return null
        }
        return partyClient(UrlConnectionTransport(), token, account)
    }

    /**
     * One party client. A 401 or 403 makes it throw the saved party tokens away,
     * mint one fresh token and retry the call once; the line goes to the log.
     */
    internal fun partyClient(
        transport: UrlConnectionTransport,
        token: String,
        account: String
    ): EosPartyApi {
        val gen = sessionGeneration
        return EosPartyApi(
            transport = transport,
            accessToken = { token },
            selfAccountId = account,
            renewToken = { Session.renewPartyToken() },
            log = { line -> log(line, gen) }
        )
    }

    internal suspend fun refreshPartyInternal(announceResult: Boolean = false) {
        val gen = sessionGeneration
        if (partyReadInFlight && partyReadGeneration == gen) {
            pendingRefresh = true
            pendingRefreshAnnounce = pendingRefreshAnnounce || announceResult
            return
        }
        // A read that starts while the app is paused is refused: it must not
        // take a new pause epoch and then pass liveRead().
        if (!shellInFront) return
        val readToken = ++partyReadToken
        val pauseAtStart = pauseEpoch
        fun liveRead(): Boolean = gen == sessionGeneration && pauseEpoch == pauseAtStart
        if (partyReadGeneration != gen) {
            pendingRefresh = false
            pendingRefreshAnnounce = false
        }
        partyReadInFlight = true
        partyReadGeneration = gen
        _state.value = _state.value.copy(partyBusy = true)
        try {
            val account = withContext(Dispatchers.IO) { Session.accountId() } ?: return
            if (!liveRead()) return
            try {
            // The game-facing party service carries the real live party. It
            // takes the Epic eg1 token, never the EAS token.
            val token = withContext(Dispatchers.IO) { Session.launchToken() }
            if (!liveRead()) return
            if (token == null) {
                val failure = withContext(Dispatchers.IO) {
                    Session.launchFailureSentence() ?: Session.lastFailureSentence()
                }
                if (!liveRead()) return
                val reason = failure
                    ?: "Not signed in to Epic. Sign in to Epic, then open the Party tab."
                clearPartyAfterFailedRead()
                _state.value = _state.value.copy(partyFailure = reason)
                speak(reason)
                return
            }
            val state = withContext(Dispatchers.IO) {
                LegacyPartyRead(
                    transport = UrlConnectionTransport(),
                    accessToken = { token },
                    selfAccountId = account,
                    log = { line -> log(line, gen) },
                    renewToken = { Session.freshEpicToken() }
                ).state()
            }
            if (!liveRead()) return
            partyState = state
            val privacy = withContext(Dispatchers.IO) {
                runCatching {
                    PartyPrivacy({ Session.epicToken() }, { account }).read().getOrNull()
                }.getOrNull()
            }
            if (!liveRead()) return
            invitePermission = privacy?.invitePermission
            // One builder for the read and the watch, so the two can never show
            // two different parties.
            val facts = PartyScreenFacts.of(state, account, usual, settings.wording)
            StatusCache.save(getApplication(), facts.statusLine, usual)
            // Compare with the last read before the screen changes, so the one
            // sentence per change is ready for the screen that says it once.
            val changes = partyChanges.observe(PartyChanges.snapshot(state, account))
            _state.value = _state.value.copy(
                partyBusy = false,
                partyLoaded = true,
                statusLine = facts.statusLine,
                partyMembers = facts.members,
                partyPlayerCount = facts.partyCount,
                invites = state.invites,
                joinRequests = state.joinRequests,
                joinability = privacy?.joinability,
                invitePermission = privacy?.invitePermission,
                partyFill = privacy?.fill,
                accountLabel = accountLabel(account),
                partyFailure = null,
                selfAccountId = account,
                partyId = facts.partyId,
                isLeader = facts.isLeader,
                // A record that names no leader must not be read as "you are not
                // the leader": that is a fact the record never gave.
                leaderKnown = facts.leaderKnown,
                chatConversationId = facts.chatConversationId
            )
            partyChatChanged(facts.chatConversationId)
            // Home's mode line comes from this read: the playlist, the team size
            // and the fill the party itself holds. Never from a saved value. The
            // shell above this class owns that line, so the hook carries it up.
            onPartyRead(state, account)
            if (announceResult) {
                // A manual Refresh promises to say the mode and Fill. Keep any
                // member changes in the same sentence so neither speech is lost.
                val lines = ArrayList<String>()
                if (settings.announceJoinLeave) lines.addAll(changes)
                lines.add(facts.statusLine)
                speak(lines.joinToString(" "))
            } else if (settings.announceJoinLeave) {
                sayPartyChanges(changes)
            }
            // The Party tab is open, so the watch keeps reading it after this one.
            if (_state.value.shell.tab == ShellTab.PARTY) startPartyWatch()
        } catch (e: PartyException) {
            if (!liveRead()) return
            // A failed read is not the old party. Epic's own sentence is spoken,
            // so 429 and 500 stay different from "not answering".
            clearPartyAfterFailedRead()
            _state.value = _state.value.copy(partyFailure = e.speakable)
            speak(e.speakable)
            } catch (e: Exception) {
                if (!liveRead()) return
                val reason = "Your party could not be read. Check your connection, then refresh the party."
                clearPartyAfterFailedRead()
                _state.value = _state.value.copy(partyFailure = reason)
                speak(reason)
            }
        } finally {
            if (partyReadToken == readToken) {
                partyReadInFlight = false
                partyReadGeneration = -1L
                if (gen == sessionGeneration && _state.value.partyBusy) {
                    _state.value = _state.value.copy(partyBusy = false)
                }
                drainPendingPartyRefresh(gen)
            }
        }
    }

    /**
     * The party read failed, so nothing on screen may stand as the current party.
     * The screen says it is not read, and the next good read fills it again.
     */
    private fun clearPartyAfterFailedRead() {
        partyState = PartyState.NONE
        _state.value = _state.value.copy(
            partyPlaylist = null,
            partyTeam = null,
            partyModeKnown = false,
            partyBusy = false,
            partyLoaded = false,
            partyMembers = emptyList(),
            partyPlayerCount = null,
            invites = emptyList(),
            joinRequests = emptyList(),
            joinability = null,
            invitePermission = null,
            partyFill = null,
            isLeader = false,
            // No body of party facts is left to read, so no leader was named.
            leaderKnown = false,
            partyId = "",
            // Old conversation and invite state must not stand after a failed read.
            chatConversationId = "",
            partyFailure = null,
            // The old line describes the old party. It is not the current party
            // any more, so the top of every screen stops saying it.
            statusLine = ""
        )
        partyChatChanged("")
    }

    // The party watch -------------------------------------------------------------

    /**
     * Watch the party while the Party tab is open: the same party read the tab
     * already sends, once every fifteen seconds.
     *
     * The app holds no socket that carries party member events, so a repeat of
     * the party read is the cheapest route that works. Each tick sends one
     * request, byte for byte the read the tab makes, and a failed read says
     * nothing.
     */
    fun startPartyWatch() {
        if (!shellInFront) return
        if (partyWatchJob?.isActive == true) return
        partyWatchJob = viewModelScope.launch {
            while (isActive) {
                delay(PARTY_WATCH_MS)
                val lane = _state.value
                if (lane.shell.tab != ShellTab.PARTY || !shellInFront) break
                if (lane.isLoading || lane.partyBusy) continue
                watchPartyOnce()
            }
        }
    }

    /** Stop the watch: the Party tab is closed, or the app is behind another app. */
    fun stopPartyWatch() {
        partyWatchJob?.cancel()
        partyWatchJob = null
    }

    /** Hook for the chat layer to restart a load that pause dropped. */
    internal open fun chatResumed() {}

    /** Hook for the chat layer when the party's conversation id changes. */
    internal open fun partyChatChanged(conversationId: String) {}

    /** Hook for the shell to restart a mode list that pause dropped. */
    internal open fun modeListResumed() {}

    /** True when a friends read was dropped by a pause and must run again on resume. */
    private var friendsLoadDropped = false

    /**
     * The app is in front again: the watch runs only while the Party tab is open,
     * and a party failure from before is forgotten so the next try can mint again.
     */
    fun shellResumed() {
        shellInFront = true
        Session.retryParty()
        chatResumed()
        modeListResumed()
        // A live search that was paused is stale: do not leave Search stuck busy.
        if (_state.value.searchBusy) {
            _state.value = _state.value.copy(searchBusy = false)
        }
        if (_state.value.shell.tab == ShellTab.PARTY) {
            startPartyWatch()
            // Resume is a fresh look at the party: always read and announce it,
            // whether or not an earlier read is already on screen.
            refreshParty(announce = true)
            if (friendsLoadDropped) {
                friendsLoadDropped = false
                loadFriends()
            }
        }
    }

    /** The app went behind another app: no party read runs while he cannot see it. */
    fun shellPaused() {
        shellInFront = false
        pauseEpoch += 1
        stopPartyWatch()
    }

    /**
     * One quiet read of the party, with no sentence of its own.
     *
     * The read fills the same facts the tab read fills, the status line included:
     * the watch used to leave the old line up, so the top of the screen went stale
     * while the party changed under it.
     */
    private suspend fun watchPartyOnce() {
        val gen = sessionGeneration
        if (!shellInFront) return
        if ((partyReadInFlight && partyReadGeneration == gen) || _state.value.partyBusy) return
        val readToken = ++partyReadToken
        val pauseAtStart = pauseEpoch
        fun liveRead(): Boolean = gen == sessionGeneration && pauseEpoch == pauseAtStart
        if (partyReadGeneration != gen) {
            pendingRefresh = false
            pendingRefreshAnnounce = false
        }
        partyReadInFlight = true
        partyReadGeneration = gen
        try {
        val account = withContext(Dispatchers.IO) { Session.accountId() } ?: return
        if (!liveRead()) return
        val token = withContext(Dispatchers.IO) { Session.launchToken() } ?: return
        if (!liveRead()) return
        val state = withContext(Dispatchers.IO) {
            runCatching {
                LegacyPartyRead(
                    transport = UrlConnectionTransport(),
                    accessToken = { token },
                    selfAccountId = account,
                    log = { line -> log(line, gen) },
                    renewToken = { Session.freshEpicToken() }
                ).state()
            }.getOrNull()
        } ?: return
        if (!liveRead()) return
        partyState = state
        val privacy = withContext(Dispatchers.IO) {
            runCatching {
                PartyPrivacy({ Session.epicToken() }, { account }).read().getOrNull()
            }.getOrNull()
        }
        if (!liveRead()) return
        invitePermission = privacy?.invitePermission
        val changes = partyChanges.observe(PartyChanges.snapshot(state, account))
        val facts = PartyScreenFacts.of(state, account, usual, settings.wording)
        StatusCache.save(getApplication(), facts.statusLine, usual)
        _state.value = _state.value.copy(
            partyLoaded = true,
            partyMembers = facts.members,
            partyPlayerCount = facts.partyCount,
            invites = state.invites,
            joinRequests = state.joinRequests,
            joinability = privacy?.joinability,
            invitePermission = privacy?.invitePermission,
            partyFill = privacy?.fill,
            selfAccountId = account,
            partyId = state.party?.id.orEmpty(),
            isLeader = facts.isLeader,
            leaderKnown = facts.leaderKnown,
            statusLine = facts.statusLine,
            partyFailure = null,
            chatConversationId = state.party?.chatConversationId.orEmpty()
        )
        partyChatChanged(state.party?.chatConversationId.orEmpty())
                onPartyRead(state, account)
        if (settings.announceJoinLeave) sayPartyChanges(changes)
        } finally {
            if (partyReadToken == readToken) {
                partyReadInFlight = false
                partyReadGeneration = -1L
                drainPendingPartyRefresh(gen)
            }
        }
    }




    /**
     * Read the whole friends list once, on the Epic `eg1` token.
     *
     * The list is read from `/friends/api/v1/{me}/summary`, on the Epic `eg1`
     * token, and the `/friends` list route is the fallback. A failed read gets one more try
     * with a freshly minted `eg1` token; only then does the screen say it failed.
     */
    fun loadFriends() {
        if (_state.value.friendsBusy) return
        if (!partyShellInFront()) return
        val gen = sessionGeneration
        val pauseAtStart = partyPauseEpoch()
        fun live(): Boolean =
            gen == sessionGeneration && partyShellInFront() && partyPauseEpoch() == pauseAtStart
        _state.value = _state.value.copy(friendsBusy = true)
        viewModelScope.launch {
            try {
                val account = withContext(Dispatchers.IO) { Session.accountId() }
                if (gen != sessionGeneration) return@launch
                if (!live()) return@launch
                if (account == null) {
                    _state.value = _state.value.copy(friendsBusy = false)
                    return@launch
                }
                var read = withContext(Dispatchers.IO) {
                    readFriends(account) { Session.epicToken() }
                }
                if (gen != sessionGeneration) return@launch
                if (!live()) return@launch
                // Only a refused token (401) gets one more try. A 403 or any other
                // failure is the answer itself, so a fresh token cannot help.
                if (read.first == null && read.second == 401) {
                    read = withContext(Dispatchers.IO) {
                        readFriends(account) { Session.freshEpicToken() }
                    }
                }
                if (gen != sessionGeneration) return@launch
                if (!live()) return@launch
                val list = read.first
                if (list == null) {
                    // A failed read is not an empty list. `friendsLoaded` stays as it
                    // was, so the screen can never say "none" or "empty" after a
                    // refusal: he hears the failed sentence instead.
                    if (!live()) return@launch
                    _state.value = _state.value.copy(friendsBusy = false, friendsFailed = true)
                    speak(Friends.READ_FAILED)
                    return@launch
                }
                if (!live()) return@launch
                _state.value = _state.value.copy(
                    friendsBusy = false,
                    friendsFailed = false,
                    friendsLoaded = true,
                    friends = list,
                    friendResults = filterFriends(list, _state.value.friendQuery)
                )
            } finally {
                // A read dropped by pause must not leave the Refresh button busy.
                if (gen == sessionGeneration && _state.value.friendsBusy && !live()) {
                    _state.value = _state.value.copy(friendsBusy = false)
                    friendsLoadDropped = true
                    // Resume may have passed while this read was still in flight.
                    if (partyShellInFront() && _state.value.shell.tab == ShellTab.PARTY) {
                        friendsLoadDropped = false
                        loadFriends()
                    }
                }
            }
        }
    }

    private fun readFriends(account: String, token: () -> String?): Pair<List<Friend>?, Int?> {
        val gen = sessionGeneration
        var status: Int? = null
        val list = runCatching {
            val reader = Friends(
                transport = UrlConnectionTransport(),
                accessToken = token,
                accountId = account,
                log = { line -> log(line, gen) }
            )
            val friends = reader.all()
            status = reader.lastReadStatus
            friends.takeIf { !reader.lastReadFailed }
        }.getOrNull()
        return list to status
    }

    /** Filter the list already read: name order, and every friend when blank. */
    internal fun filterFriends(all: List<Friend>, query: String): List<Friend> =
        FriendFilter.of(all, query)

    /**
     * Say the changes, one short line each. Nothing is said when the app is in a
     * match while the Party tab is closed: he asked for silence there.
     */
    internal fun sayPartyChanges(lines: List<String>) {
        if (lines.isEmpty()) return
        if (!shellInFront) return
        if (_state.value.shell.tab != ShellTab.PARTY && PresenceController.state.value.inMatch) return
        speak(lines.joinToString(" "))
    }

    private var partyActionBusy = false

    /** One party action at a time, so a double tap cannot send the same request twice. */
    internal fun runPartyAction(block: suspend (SessionGuard) -> Unit) {
        if (partyActionBusy) return
        // A party action never speaks or writes state while the app is paused.
        if (!shellInFront) return
        partyActionBusy = true
        val gen = sessionGeneration
        launchWithLoading {
            try {
                val account = withContext(Dispatchers.IO) { Session.accountId() }
                if (gen != sessionGeneration) return@launchWithLoading
                block(sessionGuard(gen, account))
            } finally {
                partyActionBusy = false
            }
        }
    }

    fun acceptInvite(invite: PartyInvite) {
        runPartyAction { guard ->
            val api = partyApi(guard) ?: return@runPartyAction
            try {
                withContext(Dispatchers.IO) {
                    AcceptPartyInvite(api).accept(invite) { !guard.generationCurrent() }
                }
                if (!guard.current() || !shellInFront) return@runPartyAction
                speak("You joined the party.")
                // A new party is said by that sentence; the read that follows says nothing.
                partyChanges.reset()
                refreshPartyInternal()
            } catch (e: PartyException) {
                if (!guard.current() || !shellInFront) return@runPartyAction
                speak(e.speakable)
            } catch (e: Exception) {
                if (!guard.current() || !shellInFront) return@runPartyAction
                speak("You did not join the party. Check your connection, then try again.")
            }
        }
    }

    fun declineInvite(invite: PartyInvite) {
        runPartyAction { guard ->
            val api = partyApi(guard) ?: return@runPartyAction
            try {
                // A 404 means the invite was already gone. That is not a decline,
                // so the app never says he made one.
                val response = withContext(Dispatchers.IO) {
                    InvitePartyMember(api).decline(invite.inviterId)
                }
                if (!guard.current() || !shellInFront) return@runPartyAction
                speak(PartySpeechTruth.declinedInvite(response.status))
                refreshPartyInternal()
            } catch (e: PartyException) {
                if (!guard.current() || !shellInFront) return@runPartyAction
                speak(e.speakable)
            } catch (e: Exception) {
                if (!guard.current() || !shellInFront) return@runPartyAction
                speak("The invite could not be declined. Check your connection, then try again.")
            }
        }
    }

    fun acceptJoinRequest(request: PartyJoinRequest) {
        runPartyAction { guard ->
            val api = partyApi(guard) ?: return@runPartyAction
            try {
                withContext(Dispatchers.IO) { InvitePartyMember(api).acceptJoinRequest(request.requesterId) }
                if (!guard.current() || !shellInFront) return@runPartyAction
                val name = request.requesterName.ifBlank { "The player" }
                speak("$name can now join the party.")
                refreshPartyInternal()
            } catch (e: PartyException) {
                if (!guard.current() || !shellInFront) return@runPartyAction
                speak(e.speakable)
            } catch (e: Exception) {
                if (!guard.current() || !shellInFront) return@runPartyAction
                speak("The join request could not be accepted. Check your connection, then try again.")
            }
        }
    }

    fun declineJoinRequest(request: PartyJoinRequest) {
        runPartyAction { guard ->
            val api = partyApi(guard) ?: return@runPartyAction
            try {
                val response = withContext(Dispatchers.IO) {
                    RequestToJoinParty(api).decline(request.requesterId)
                }
                if (!guard.current() || !shellInFront) return@runPartyAction
                // A 404 means the request was already gone. It was not declined.
                speak(
                    if (response.status == 404) {
                        "That request was already gone. Nothing was declined."
                    } else {
                        "You declined the request to join your party. That request is gone."
                    }
                )
                refreshPartyInternal()
            } catch (e: PartyException) {
                if (!guard.current() || !shellInFront) return@runPartyAction
                speak(e.speakable)
            } catch (e: Exception) {
                if (!guard.current() || !shellInFront) return@runPartyAction
                speak("The join request could not be declined. Check your connection, then try again.")
            }
        }
    }

    /**
     * Fill on or no fill. The write goes on the party, then the party is read back
     * and only the read-back is spoken.
     */
    fun setFill(fill: Fill) {
        if (!changeGate.begin()) {
            speak(ChangeGate.LOADING)
            return
        }
        val gen = sessionGeneration
        launchWithLoading {
            try {
                val account = withContext(Dispatchers.IO) { Session.accountId() }
                    ?: return@launchWithLoading
                val guard = sessionGuard(gen, account)
                if (!guard.current() || !shellInFront) return@launchWithLoading
                val report = withContext(Dispatchers.IO) {
                    PartyFill({ Session.epicToken() }, { account }).set(fill)
                }
                if (!guard.current() || !shellInFront) return@launchWithLoading
                speak(report.spoken)
                if (report.ok) {
                    usual = usual.copy(fill = fill.on)
                    _state.value = _state.value.copy(usualMode = usual)
                }
                refreshPartyInternal()
            } finally {
                changeGate.end()
            }
        }
    }

    /**
     * Open or invite only. The write is read back before the app says it worked.
     *
     * One press at a time: a double tap hears [ChangeGate.LOADING] and sends
     * nothing. The invite permission is never guessed: when the app has not read
     * it, it reads the party once and sends only with the value Epic gave. An
     * unknown value sends nothing, so a press cannot overwrite it.
     */
    fun setJoinability(target: Joinability) {
        if (!changeGate.begin()) {
            speak(ChangeGate.LOADING)
            return
        }
        val gen = sessionGeneration
        launchWithLoading {
            try {
                val account = withContext(Dispatchers.IO) { Session.accountId() }
                    ?: return@launchWithLoading
                val guard = sessionGuard(gen, account)
                if (!guard.current() || !shellInFront) return@launchWithLoading
                // Always read the other permission fresh: a cached value may be stale.
                val invite = readInvitePermission(account)
                if (!guard.current() || !shellInFront) return@launchWithLoading
                if (invite == null) {
                    speak(PartyPrivacy.INVITE_NOT_READ)
                    return@launchWithLoading
                }
                writePrivacy(guard, account, target, invite)
            } finally {
                changeGate.end()
            }
        }
    }

    /**
     * Who can invite people. The joinability is never guessed: when the app has
     * not read it, it reads the party once and sends only with the value Epic
     * gave, so a press cannot overwrite a value the app never saw.
     */
    fun setInvitePermission(target: InvitePermission) {
        if (!changeGate.begin()) {
            speak(ChangeGate.LOADING)
            return
        }
        val gen = sessionGeneration
        launchWithLoading {
            try {
                val account = withContext(Dispatchers.IO) { Session.accountId() }
                    ?: return@launchWithLoading
                val guard = sessionGuard(gen, account)
                if (!guard.current() || !shellInFront) return@launchWithLoading
                // Always read the other permission fresh: a cached value may be stale.
                val join = readJoinability(account)
                if (!guard.current() || !shellInFront) return@launchWithLoading
                if (join == null) {
                    speak(PartyPrivacy.JOIN_NOT_READ)
                    return@launchWithLoading
                }
                writePrivacy(guard, account, join, target)
            } finally {
                changeGate.end()
            }
        }
    }

    /** One privacy write, read back before the app says it worked. */
    private suspend fun writePrivacy(
        guard: SessionGuard,
        account: String,
        join: Joinability,
        invite: InvitePermission
    ) {
        if (!guard.current() || !shellInFront) return
        val report = withContext(Dispatchers.IO) {
            PartyPrivacy({ Session.epicToken() }, { account }).set(join, invite)
        }
        if (!guard.current() || !shellInFront) return
        speak(report.spoken)
        refreshPartyInternal()
    }

    /** The joinability the party holds right now. Null means the party did not say. */
    private suspend fun readJoinability(account: String): Joinability? =
        withContext(Dispatchers.IO) {
            runCatching {
                PartyPrivacy({ Session.epicToken() }, { account }).read().getOrNull()?.joinability
            }.getOrNull()
        }

    /**
     * The invite permission the party holds right now, read once. Null means the
     * party did not say, so nothing may be written over it.
     */
    internal suspend fun readInvitePermission(account: String): InvitePermission? =
        withContext(Dispatchers.IO) {
            runCatching {
                PartyPrivacy({ Session.epicToken() }, { account }).read().getOrNull()
                    ?.invitePermission
            }.getOrNull()
        }
}
