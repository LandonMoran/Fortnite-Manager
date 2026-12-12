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
import com.fortnitecloudsync.data.DownloadSaver
import com.fortnitecloudsync.data.InvitePermission
import com.fortnitecloudsync.data.Joinability
import com.fortnitecloudsync.data.ModeCatalog
import com.fortnitecloudsync.data.GameMode
import com.fortnitecloudsync.data.ModeSwitch
import com.fortnitecloudsync.data.PartyChanges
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

/** The other party actions: join, decline, leave, promote, kick, invite. */
abstract class MainViewModelPartyActions(application: Application) : MainViewModelParty(application) {

    fun promoteMember(accountId: String, name: String) {
        launchWithLoading {
            val api = partyApi() ?: return@launchWithLoading
            val partyId = _state.value.partyId
            if (partyId.isBlank()) {
                speak("You are not in a party.")
                return@launchWithLoading
            }
            try {
                withContext(Dispatchers.IO) { PromotePartyMember(api).promote(partyId, accountId) }
                speak("$name is now the leader.")
                // He already heard this change; the read that follows says nothing.
                partyChanges.reset()
                refreshPartyInternal()
            } catch (e: PartyException) {
                speak(e.speakable)
            } catch (e: Exception) {
                speak("$name did not become the leader. Check your connection, then try again.")
            }
        }
    }

    fun kickMember(accountId: String, name: String) {
        launchWithLoading {
            val api = partyApi() ?: return@launchWithLoading
            val partyId = _state.value.partyId
            if (partyId.isBlank()) {
                speak("You are not in a party.")
                return@launchWithLoading
            }
            try {
                withContext(Dispatchers.IO) { KickPartyMember(api).kick(partyId, accountId) }
                speak("$name is no longer in your party.")
                // He already heard this change; the read that follows says nothing.
                partyChanges.reset()
                refreshPartyInternal()
            } catch (e: PartyException) {
                speak(e.speakable)
            } catch (e: Exception) {
                speak("$name is still in your party. Check your connection, then try again.")
            }
        }
    }

    /** Find a friend by name, so one tap can invite them. */
    fun searchFriends(query: String) {
        _state.value = _state.value.copy(friendQuery = query)
        if (query.isBlank()) {
            _state.value = _state.value.copy(friends = emptyList(), friendsBusy = false)
            return
        }
        val account = Session.accountId() ?: return
        _state.value = _state.value.copy(friendsBusy = true)
        viewModelScope.launch {
            val found = withContext(Dispatchers.IO) {
                runCatching {
                    Friends(UrlConnectionTransport(), { Session.epicToken() }, account).search(query)
                }.getOrNull()
            }
            if (_state.value.friendQuery != query) return@launch
            if (found == null) {
                _state.value = _state.value.copy(friendsBusy = false, friends = emptyList())
                speak("Your friends list could not be read. Check your connection, then search again.")
            } else {
                _state.value = _state.value.copy(friendsBusy = false, friends = found)
            }
        }
    }

    fun inviteFriend(friend: Friend) {
        launchWithLoading {
            val api = partyApi() ?: return@launchWithLoading
            try {
                val response = withContext(Dispatchers.IO) {
                    InvitePartyMember(api).invite(friend.accountId)
                }
                // 409 proves an invite is already waiting, so say that, not "invited".
                speak(
                    if (response.status == 409) {
                        "An invite to ${friend.displayName} was already waiting."
                    } else {
                        "You invited ${friend.displayName}."
                    }
                )
                refreshPartyInternal()
            } catch (e: PartyException) {
                speak(inviteSentence(e, friend.displayName))
            } catch (e: Exception) {
                speak("The invite was not sent. Check your connection, then try again.")
            }
        }
    }

    /** The invite only works when his game is online and in a party. Say that plainly. */
    internal fun inviteSentence(error: PartyException, name: String): String = when {
        error.errorCode?.contains("user_is_offline") == true ->
            "Epic refused the invite: that player is offline."
        error.errorCode?.contains("user_has_no_party") == true ->
            "Epic refused the invite: your game is not in a party."
        error.errorCode?.contains("user_busy") == true ->
            "Epic refused the invite: that player is busy."
        error.errorCode?.contains("invite_already_exists") == true ->
            "An invite to $name was already waiting."
        else -> error.speakable
    }
}
