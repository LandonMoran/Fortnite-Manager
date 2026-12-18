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
import com.fortnitecloudsync.data.ModeSwitch
import com.fortnitecloudsync.data.PartyChanges
import com.fortnitecloudsync.data.PartyPrivacy
import com.fortnitecloudsync.data.PartyStatusLine
import com.fortnitecloudsync.data.ResultDetail
import com.fortnitecloudsync.data.DataStoreAppSettingsStore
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
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/** Party chat and one-to-one chat, inside the Party tab. */
abstract class MainViewModelChat(application: Application) : MainViewModelPartyActions(application) {

    // Chat, inside the Party tab ------------------------------------------------------

    internal class ChatTools(val chat: EpicChat, val api: ChatApi, val keys: ChatKey)

    /** The one send in flight, and a token so a late send never touches a newer chat. */
    private var chatSendJob: Job? = null
    private var chatSendToken = 0L

    /** The one chat load in flight, and a token so a late load never touches a newer chat. */
    private var chatLoadJob: Job? = null
    private var chatLoadToken = 0L

    /** A load or send was confirmed while the app was paused; resume reads it again. */
    private var chatLoadDropped = false

    internal fun chatTools(account: String): ChatTools {
        val api = chatApi ?: ChatApi(
            UrlConnectionTransport(),
            { Session.partyToken() },
            renewToken = { Session.renewPartyToken() }
        ).also { chatApi = it }
        val keys = chatKeys ?: ChatKey(
            transport = UrlConnectionTransport(),
            epicAccessToken = { Session.epicToken() },
            accountId = account,
            store = chatStore,
            renewToken = { Session.freshEpicToken() }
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

    internal override fun partyChatChanged(conversationId: String) {
        val target = _state.value.chatTarget ?: return
        if (target.friendId != null) return
        if ((target.conversationId ?: "") != conversationId) closeChat()
    }

    fun openWhisper(friend: Friend) {
        openChat(whisperTarget(friend), partyChat = false)
    }

    fun closeChat() {
        chatLoadToken += 1
        chatLoadJob?.cancel()
        chatLoadJob = null
        chatSendToken += 1
        chatSendJob?.cancel()
        chatSendJob = null
        chatLoadDropped = false
        _state.value = _state.value.copy(
            chatTarget = null,
            chatTitle = "",
            chatMessages = emptyList(),
            chatText = "",
            chatBusy = false,
            chatUnread = null,
            chatLoading = false,
            chatLoaded = false,
            chatFailed = false,
            chatFailure = null
        )
    }

    fun chatDraft(text: String) {
        _state.value = _state.value.copy(chatText = text)
    }

    internal fun openChat(target: ChatTarget, partyChat: Boolean, clearDraft: Boolean = true) {
        val gen = sessionGeneration
        val pauseAtStart = partyPauseEpoch()
        if (!partyShellInFront()) return
        fun live(): Boolean =
            gen == sessionGeneration && partyShellInFront() && partyPauseEpoch() == pauseAtStart
        // Opening or switching a chat cancels any load or send still in flight, so
        // a late completion cannot touch this chat's state or speech.
        val loadToken = ++chatLoadToken
        chatLoadJob?.cancel()
        chatLoadJob = null
        chatSendToken += 1
        chatSendJob?.cancel()
        chatSendJob = null
        chatLoadDropped = false
        _state.value = _state.value.copy(
            chatTarget = target,
            chatTitle = target.title,
            chatMessages = emptyList(),
            chatText = if (clearDraft) "" else _state.value.chatText,
            chatBusy = false,
            chatUnread = null,
            chatLoading = true,
            chatLoaded = false,
            chatFailed = false,
            chatFailure = null
        )
        chatLoadJob = viewModelScope.launch {
            try {
                val loaded = withContext(Dispatchers.IO) {
                    runCatching {
                        val self = Session.accountId()
                            ?: throw ChatException(null, "You are not signed in, so I cannot read your messages.")
                        val tools = chatTools(self)
                        // A friend he has never messaged has no conversation yet, and
                        // that is not a failure: the chat opens empty and the first
                        // message goes on the whisper route. The `null` answer is kept
                        // by the chat, so Send does not look the same friend up again.
                        val id = target.conversationId
                            ?: target.friendId?.let {
                                // Re-check on every open: a friend may have started the DM
                                // since the last empty answer.
                                tools.chat.clearDirectConversationMiss(it)
                                tools.chat.conversationIdOrNull(it)
                            }
                        if (id == null) {
                            // No conversation yet: a first whisper starts it when he sends.
                            // No record was read, so the unread count stays unknown.
                            return@runCatching Triple("", emptyList<ChatMessage>(), null) to self
                        }
                        val type = if (partyChat) "party" else "dm"
                        val messages = tools.chat.messages(id, type)
                        // The conversation count is extra. If it fails, the messages still
                        // load and the unread count stays unknown, never 0.
                        val unread = runCatching {
                            tools.chat.conversations()
                                .firstOrNull { it.id == id }?.unread
                        }.getOrNull()
                        Triple(id, messages, unread) to self
                    }
                }
                if (!live()) return@launch
                if (loadToken != chatLoadToken) return@launch
                if (_state.value.chatTarget != target) return@launch
                chatLoadDropped = false
                loaded.onSuccess { (payload, self) ->
                    val (id, messages, unread) = payload
                    _state.value = _state.value.copy(
                        chatTarget = target.copy(conversationId = id.ifBlank { target.conversationId }),
                        chatMessages = chatLines(messages, self),
                        chatUnread = unread,
                        chatBusy = false,
                        chatLoading = false,
                        chatLoaded = true,
                        chatFailed = false,
                        chatFailure = null
                    )
                }.onFailure { error ->
                    val sentence = chatSentence(error)
                    _state.value = _state.value.copy(
                        chatBusy = false,
                        chatLoading = false,
                        chatLoaded = false,
                        chatFailed = true,
                        chatFailure = sentence,
                        chatMessages = emptyList(),
                        chatUnread = null
                    )
                    speak(sentence)
                }
            } finally {
                if (loadToken == chatLoadToken) {
                    chatLoadJob = null
                    // A load dropped by pause must not leave the chat stuck loading.
                    // Mark it for a fresh load when the app comes back to the front.
                    if (gen == sessionGeneration && _state.value.chatLoading && !live()) {
                        _state.value = _state.value.copy(chatLoading = false)
                        chatLoadDropped = true
                        // Resume may have passed while this load was in flight, so
                        // chatResumed() saw nothing to restart. If the shell is in
                        // front now, restart the load here instead of leaving the
                        // chat unloaded forever.
                        if (partyShellInFront()) chatResumed()
                    }
                }
            }
        }
    }

    /** The app is in front again: restart a chat load that pause dropped. */
    internal override fun chatResumed() {
        if (!chatLoadDropped) return
        chatLoadDropped = false
        val target = _state.value.chatTarget ?: return
        openChat(target, partyChat = target.friendId == null, clearDraft = false)
    }

    internal fun chatLines(messages: List<ChatMessage>, self: String): List<ChatLine> {
        val names = buildMap {
            _state.value.friends.forEach { friend ->
                friend.displayName.trim().takeIf { it.isNotEmpty() }?.let { put(friend.accountId, it) }
            }
            _state.value.partyMembers.forEach { member ->
                member.name.trim().takeIf { it.isNotEmpty() }?.let { put(member.accountId, it) }
            }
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
        if (!partyShellInFront()) return
        val state = _state.value
        if (state.chatBusy) return
        val target = state.chatTarget
        val draft = state.chatText
        val text = draft.trim()
        // The party account id is already in state, so no Keystore read is needed here.
        val selfHint = state.selfAccountId
        val partyRecipients = state.partyMembers.map { it.accountId }
            .filterNot { selfHint.isNotBlank() && it == selfHint }
        // A message with nowhere to go is never sent, so "Message sent." is never
        // said for it. The screen says what stopped it instead.
        val refusal = chatSendRefusal(
            target = target,
            text = text,
            partyConversationId = state.chatConversationId,
            partyRecipients = partyRecipients
        )
        if (refusal != null || target == null) {
            speak(refusal ?: "No chat is open, so the message was not sent.")
            return
        }
        if (state.chatFailed) {
            speak(state.chatFailure ?: "Close the chat, then open it again to read the messages.")
            return
        }
        if (state.chatLoading || !state.chatLoaded) {
            speak("Wait for the chat messages to load.")
            return
        }
        val gen = sessionGeneration
        val pauseAtStart = partyPauseEpoch()
        fun live(): Boolean =
            gen == sessionGeneration && partyShellInFront() && partyPauseEpoch() == pauseAtStart
        val sendToken = ++chatSendToken
        chatSendJob?.cancel()
        _state.value = _state.value.copy(chatBusy = true)
        chatSendJob = viewModelScope.launch {
            try {
                val sent = withContext(Dispatchers.IO) {
                    runCatching {
                        val self = Session.accountId()
                            ?: throw ChatException(null, "You are not signed in, so the message was not sent.")
                        val tools = chatTools(self)
                        val friendId = target.friendId
                        if (friendId == null) {
                            val id = _state.value.chatConversationId
                            if (id.isBlank()) throw ChatException(null, "There is no party chat yet.")
                            val recipients = _state.value.partyMembers.map { it.accountId }
                                .filterNot { self.isNotBlank() && it == self }
                            // A message with no recipient is not sent, and "Message
                            // sent." is never said for it.
                            chatRecipientRefusal(recipients)?.let { throw ChatException(null, it) }
                            tools.chat.send(id, recipients, text, party = true)
                            // A send that came back is the only thing that makes the
                            // next line say the message left.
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
                                // The whisper started the conversation. Forget the
                                // empty lookup before openChat reads it again.
                                tools.chat.clearDirectConversationMiss(friendId)
                            }
                        }
                    }
                }
                if (gen != sessionGeneration) return@launch
                if (sendToken != chatSendToken) return@launch
                if (_state.value.chatTarget != target) return@launch
                if (sent.isSuccess) {
                    // Apply a confirmed send even while paused: clear the matching
                    // draft so the same text cannot be sent twice. Only speech and
                    // the follow-up read wait for the app to be in front.
                    val stillDraft = _state.value.chatText == draft
                    _state.value = _state.value.copy(
                        chatBusy = false,
                        chatText = if (stillDraft) "" else _state.value.chatText
                    )
                    if (live()) {
                        speak("Message sent.")
                        val current = _state.value.chatTarget
                        if (current == target) {
                            openChat(current, partyChat = current.friendId == null, clearDraft = false)
                        }
                    } else {
                        chatLoadDropped = true
                    }
                } else {
                    _state.value = _state.value.copy(chatBusy = false)
                    if (live()) speak(chatSentence(sent.exceptionOrNull()))
                }
            } finally {
                if (sendToken == chatSendToken) {
                    chatSendJob = null
                    // A send dropped by pause must not leave Send stuck busy.
                    if (gen == sessionGeneration && _state.value.chatBusy && !live()) {
                        _state.value = _state.value.copy(chatBusy = false)
                    }
                    // A confirmed send recorded while paused needs its reload even
                    // when resume already passed during the send.
                    if (gen == sessionGeneration && chatLoadDropped && partyShellInFront()) {
                        chatResumed()
                    }
                }
            }
        }
    }

    internal fun chatSentence(error: Throwable?): String {
        val said = (error as? ChatException)?.speakable
        return if (!said.isNullOrBlank()) said else
            "Chat could not be reached. Check your connection, then try again."
    }
}

/** The chat target for a direct message, named with the friend row's fallback. */
internal fun whisperTarget(friend: Friend): ChatTarget =
    ChatTarget(friendName(friend), null, friend.accountId)

/**
 * Why a message cannot be sent: no open chat, no text, no party chat, or nobody
 * in the party. Null means the message has somewhere to go, so it is sent.
 *
 * These are the words he hears instead of "Message sent." when nothing can
 * leave.
 */
internal fun chatSendRefusal(
    target: ChatTarget?,
    text: String,
    partyConversationId: String,
    partyRecipients: List<String>
): String? = when {
    target == null -> "No chat is open, so the message was not sent."
    text.isBlank() -> "There is no message yet, so nothing was sent."
    // A whisper names its friend, so it always has a target.
    target.friendId != null -> null
    partyConversationId.isBlank() -> "There is no party chat yet, so the message was not sent."
    else -> chatRecipientRefusal(partyRecipients)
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
