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
import com.fortnitecloudsync.data.InvitePermission
import com.fortnitecloudsync.data.Joinability
import com.fortnitecloudsync.data.ModeCatalog
import com.fortnitecloudsync.data.GameMode
import com.fortnitecloudsync.data.ModeSwitch
import com.fortnitecloudsync.data.PartyChanges
import com.fortnitecloudsync.data.PartyFill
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

/** The Party tab: one read that fills the list. */
abstract class MainViewModelParty(application: Application) : MainViewModelFields(application) {

    // The Party tab ---------------------------------------------------------------

    fun refreshParty() {
        launchWithLoading { refreshPartyInternal() }
    }

    internal fun partyApi(): EosPartyApi? {
        val account = Session.accountId() ?: return null
        val token = Session.partyToken()
        if (token == null) {
            speak(
                Session.lastFailureSentence()
                    ?: "Not signed in to Epic. Sign in to Epic, then open the Party tab."
            )
            return null
        }
        return EosPartyApi(UrlConnectionTransport(), { token }, account)
    }

    internal suspend fun refreshPartyInternal() {
        val account = Session.accountId() ?: return
        _state.value = _state.value.copy(partyBusy = true)
        try {
            val api = partyApi()
            if (api == null) {
                _state.value = _state.value.copy(partyBusy = false)
                return
            }
            val state = withContext(Dispatchers.IO) { FetchPartyState(api).state() }
            partyState = state
            val privacy = withContext(Dispatchers.IO) {
                runCatching {
                    PartyPrivacy({ Session.epicToken() }, { account }).read().getOrNull()
                }.getOrNull()
            }
            invitePermission = privacy?.invitePermission
            val line = PartyStatusLine.text(state, account, usual, settings.wording)
            StatusCache.save(getApplication(), line, usual)
            val leader = state.party?.leaderId.orEmpty()
            val members = state.party?.members.orEmpty().map { member ->
                PartyMemberLine(
                    accountId = member.accountId,
                    name = member.displayName.ifBlank { "Player " + member.accountId.takeLast(4) },
                    role = if (member.accountId == leader) "leader" else "member",
                    platform = PartyStatusLine.platform(member)
                )
            }
            val names = members.associate { it.accountId to it.name }
            // Say who came and who went, but only after the first read of a party
            // that was already there, so a launch does not read out the list.
            if (partyReadOnce && settings.announceJoinLeave) {
                PartyChanges.sentences(lastMembers, names).forEach { speak(it) }
            }
            lastMembers = names
            partyReadOnce = true
            _state.value = _state.value.copy(
                partyBusy = false,
                partyLoaded = true,
                statusLine = line,
                partyMembers = members,
                invites = state.invites,
                joinRequests = state.joinRequests,
                joinability = privacy?.joinability,
                partyFill = privacy?.fill,
                accountLabel = accountLabel(),
                selfAccountId = account,
                partyId = state.party?.id.orEmpty(),
                isLeader = leader.isNotBlank() && leader == account,
                chatConversationId = state.party?.chatConversationId.orEmpty()
            )
        } catch (e: PartyException) {
            _state.value = _state.value.copy(partyBusy = false)
            speak(e.speakable)
        } catch (e: Exception) {
            _state.value = _state.value.copy(partyBusy = false)
            speak("Your party could not be read. Check your connection, then refresh the party.")
        }
    }

    fun acceptInvite(invite: PartyInvite) {
        launchWithLoading {
            val api = partyApi() ?: return@launchWithLoading
            try {
                withContext(Dispatchers.IO) { AcceptPartyInvite(api).accept(invite) }
                speak("You joined the party.")
                refreshPartyInternal()
            } catch (e: PartyException) {
                speak(e.speakable)
            } catch (e: Exception) {
                speak("You did not join the party. Check your connection, then try again.")
            }
        }
    }

    fun declineInvite(invite: PartyInvite) {
        launchWithLoading {
            val api = partyApi() ?: return@launchWithLoading
            try {
                withContext(Dispatchers.IO) { InvitePartyMember(api).decline(invite.inviterId) }
                speak(
                    "You declined the party invite. That invite is gone. Ask the player " +
                        "to invite you again if you change your mind."
                )
                refreshPartyInternal()
            } catch (e: PartyException) {
                speak(e.speakable)
            } catch (e: Exception) {
                speak("The invite could not be declined. Check your connection, then try again.")
            }
        }
    }

    fun acceptJoinRequest(request: PartyJoinRequest) {
        launchWithLoading {
            val api = partyApi() ?: return@launchWithLoading
            try {
                withContext(Dispatchers.IO) { InvitePartyMember(api).acceptJoinRequest(request.requesterId) }
                val name = request.requesterName.ifBlank { "The player" }
                speak("$name can now join the party.")
                refreshPartyInternal()
            } catch (e: PartyException) {
                speak(e.speakable)
            } catch (e: Exception) {
                speak("The join request could not be accepted. Check your connection, then try again.")
            }
        }
    }

    fun declineJoinRequest(request: PartyJoinRequest) {
        launchWithLoading {
            val api = partyApi() ?: return@launchWithLoading
            try {
                withContext(Dispatchers.IO) { RequestToJoinParty(api).decline(request.requesterId) }
                speak("You declined the request to join your party. That request is gone.")
                refreshPartyInternal()
            } catch (e: PartyException) {
                speak(e.speakable)
            } catch (e: Exception) {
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
        launchWithLoading {
            try {
                val account = Session.accountId() ?: return@launchWithLoading
                val report = withContext(Dispatchers.IO) {
                    PartyFill({ Session.epicToken() }, { account }).set(fill)
                }
                speak(report.spoken)
                if (report.ok) usual = usual.copy(fill = fill.on)
                refreshPartyInternal()
            } finally {
                changeGate.end()
            }
        }
    }

    /**
     * An island has no fill and only two privacy states. Private is the proved
     * `INVITE_ONLY` party joinability; public is the proved `OPEN` one.
     */
    fun setIslandPrivacy(private: Boolean) {
        if (!changeGate.begin()) {
            speak(ChangeGate.LOADING)
            return
        }
        launchWithLoading {
            try {
                val account = Session.accountId() ?: return@launchWithLoading
                val target = if (private) Joinability.INVITE_ONLY else Joinability.OPEN
                val report = withContext(Dispatchers.IO) {
                    PartyPrivacy({ Session.epicToken() }, { account })
                        .set(target, invitePermission ?: InvitePermission.ANY_MEMBER)
                }
                speak(
                    if (report.ok) {
                        if (private) ChangeVoice.islandPrivate() else ChangeVoice.islandPublic()
                    } else {
                        report.spoken
                    }
                )
                refreshPartyInternal()
            } finally {
                changeGate.end()
            }
        }
    }

    /** Open or invite only. The write is read back before the app says it worked. */
    fun setJoinability(open: Boolean) {
        launchWithLoading {
            val account = Session.accountId() ?: return@launchWithLoading
            val target = if (open) Joinability.OPEN else Joinability.INVITE_ONLY
            val invite = invitePermission ?: InvitePermission.ANY_MEMBER
            val report = withContext(Dispatchers.IO) {
                PartyPrivacy({ Session.epicToken() }, { account }).set(target, invite)
            }
            speak(report.spoken)
            refreshPartyInternal()
        }
    }
}
