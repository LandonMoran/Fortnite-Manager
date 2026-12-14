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

/** Party chat and one-to-one chat, inside the Party tab. */
abstract class MainViewModelChat(application: Application) : MainViewModelPartyActions(application) {

    // Chat, inside the Party tab ------------------------------------------------------

    internal class ChatTools(val chat: EpicChat, val api: ChatApi, val keys: ChatKey)

    internal fun chatTools(): ChatTools? {
        val account = Session.accountId() ?: return null
        val api = chatApi ?: ChatApi(UrlConnectionTransport(), { Session.partyToken() })
            .also { chatApi = it }
        val keys = chatKeys ?: ChatKey(
            transport = UrlConnectionTransport(),
            epicAccessToken = { Session.epicToken() },
            accountId = account,
            store = chatStore
        ).also { chatKeys = it }
        val chat = chat ?: EpicChat(api, keys, account).also { this.chat = it }
        return ChatTools(chat, api, keys)
    }

    fun openPartyChat() {
        val id = _state.value.chatConversationId
        if (id.isBlank()) {
            speak("There is no party chat yet. Join a party in Fortnite first.")
            return
        }
        openChat(ChatTarget("Party chat", id, null), partyChat = true)
    }

    fun openWhisper(friend: Friend) {
        openChat(ChatTarget(friend.displayName, null, friend.accountId), partyChat = false)
    }

    fun closeChat() {
        _state.value = _state.value.copy(
            chatTarget = null,
            chatTitle = "",
            chatMessages = emptyList(),
            chatText = "",
            chatBusy = false
        )
    }

    fun chatDraft(text: String) {
        _state.value = _state.value.copy(chatText = text)
    }

    internal fun openChat(target: ChatTarget, partyChat: Boolean) {
        val tools = chatTools() ?: return
        val self = Session.accountId().orEmpty()
        _state.value = _state.value.copy(
            chatTarget = target,
            chatTitle = target.title,
            chatMessages = emptyList(),
            chatText = "",
            chatBusy = true
        )
        viewModelScope.launch {
            val loaded = withContext(Dispatchers.IO) {
                runCatching {
                    // A friend he has never messaged has no conversation yet, and
                    // that is not a failure: the chat opens empty and the first
                    // message goes on the whisper route. The `null` answer is kept
                    // by the chat, so Send does not look the same friend up again.
                    val id = target.conversationId
                        ?: target.friendId?.let { tools.chat.conversationIdOrNull(it) }
                    if (id == null) {
                        // No conversation yet: a first whisper starts it when he sends.
                        return@runCatching Triple("", emptyList<ChatMessage>(), 0)
                    }
                    val type = if (partyChat) "party" else "dm"
                    val messages = tools.chat.messages(id, type)
                    val unread = tools.chat.conversations()
                        .firstOrNull { it.id == id }?.unread ?: 0
                    Triple(id, messages, unread)
                }
            }
            if (_state.value.chatTarget?.title != target.title) return@launch
            loaded.onSuccess { (id, messages, unread) ->
                _state.value = _state.value.copy(
                    chatTarget = target.copy(conversationId = id.ifBlank { target.conversationId }),
                    chatMessages = chatLines(messages, self),
                    chatUnread = unread,
                    chatBusy = false
                )
            }.onFailure { error ->
                _state.value = _state.value.copy(chatBusy = false)
                speak(chatSentence(error))
            }
        }
    }

    internal fun chatLines(messages: List<ChatMessage>, self: String): List<ChatLine> {
        val names = buildMap {
            putAll(_state.value.friends.associate { it.accountId to it.displayName })
            putAll(_state.value.partyMembers.associate { it.accountId to it.name })
        }
        return messages.mapIndexed { index, message ->
            ChatLine(
                // Two identical messages with no id must still be two rows. The
                // row's place in the list keeps the key unique.
                id = chatRowKey(message.id, message.senderId, index),
                sender = names[message.senderId] ?: "A player",
                text = message.text,
                mine = message.senderId == self
            )
        }
    }

    fun sendChat() {
        val target = _state.value.chatTarget ?: return
        val text = _state.value.chatText.trim()
        if (text.isEmpty()) return
        val tools = chatTools() ?: return
        val self = Session.accountId().orEmpty()
        _state.value = _state.value.copy(chatBusy = true)
        viewModelScope.launch {
            val sent = withContext(Dispatchers.IO) {
                runCatching {
                    val friendId = target.friendId
                    if (friendId == null) {
                        val id = target.conversationId ?: _state.value.chatConversationId
                        if (id.isBlank()) throw ChatException(null, "There is no party chat yet.")
                        val recipients = _state.value.partyMembers.map { it.accountId }
                        // A message with no recipient is not sent, and "Message
                        // sent." is never said for it.
                        chatRecipientRefusal(recipients)?.let { throw ChatException(null, it) }
                        tools.chat.send(id, recipients, text, party = true)
                    } else {
                        // A chat that already exists takes the normal route. A first
                        // message needs the game's whisper route.
                        val existing = runCatching {
                            tools.chat.conversationIdOrNull(friendId)
                        }.getOrNull()
                        if (existing != null) {
                            tools.chat.send(existing, listOf(friendId), text)
                        } else {
                            Whisper(tools.api, tools.keys, self).send(friendId, text)
                        }
                    }
                }
            }
            if (sent.isSuccess) {
                _state.value = _state.value.copy(chatBusy = false, chatText = "")
                speak("Message sent.")
                val current = _state.value.chatTarget
                if (current != null) {
                    openChat(current, partyChat = current.friendId == null)
                }
            } else {
                _state.value = _state.value.copy(chatBusy = false)
                speak(chatSentence(sent.exceptionOrNull()))
            }
        }
    }

    internal fun chatSentence(error: Throwable?): String {
        val said = (error as? ChatException)?.speakable
        return if (!said.isNullOrBlank()) said else
            "Chat could not be reached. Check your connection, then try again."
    }
}

/**
 * Why a party chat cannot be sent: no one is in the party, so there is no
 * recipient. Null means the message has someone to go to.
 */
internal fun chatRecipientRefusal(recipients: List<String>): String? =
    if (recipients.none { it.isNotBlank() }) {
        "No one is in your party, so the message was not sent."
    } else {
        null
    }
