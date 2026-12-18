package com.fortnitecloudsync.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.fortnitecloudsync.eosparties.Friend
import com.fortnitecloudsync.eosparties.Friends
import java.util.Locale

// The friend list and the chat of the Party tab, kept as LazyListScope
// extensions so PartyTab stays short.

internal fun LazyListScope.partyFriendSection(state: AppState, actions: ShellActions) {
    item {
        HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
        val line = friendsHeading(state.friends.size, state.friendsBusy, state.friendsLoaded)
        Text(
            line,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.semantics {
                heading()
                contentDescription = line
            }
        )
    }
    if (state.friendsBusy) {
        item {
            Text(
                "Reading your friends.",
                style = MaterialTheme.typography.bodyMedium
            )
        }
    } else if (state.friendsFailed && !state.friendsLoaded) {
        // A refusal is not an empty list. The sentence says the read failed.
        item {
            Text(
                Friends.READ_FAILED,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.semantics { contentDescription = Friends.READ_FAILED }
            )
        }
    } else if (!state.friendsLoaded) {
        item {
            Text(
                "The friends list is not read yet. Choose Refresh the friends list.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    } else if (state.friends.isEmpty()) {
        item {
            Text(
                "Your friends list is empty. Epic sent no friends.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    } else if (state.friendResults.isEmpty()) {
        item {
            Text(
                "No friend is named \"${state.friendQuery}\".",
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
    items(state.friendResults.mapIndexed { index, friend -> index to friend }, key = { "friend-" + it.first + "-" + it.second.accountId }) { (_, friend) ->
        FriendRow(friend, actions, enabled = !state.isLoading)
    }
    // The search box sits under the list, so the names are heard before the
    // filter. It shortens the list already read and never sends a call.
    item {
        OutlinedTextField(
            value = state.friendQuery,
            onValueChange = actions.friendQuery,
            label = { Text("Search your friends") },
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .semantics {
                    contentDescription = "Search the friends list. It filters as you type."
                }
        )
    }
    item {
        OutlinedButton(
            onClick = actions.loadFriends,
            enabled = !state.friendsBusy,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .semantics { contentDescription = "Refresh the friends list" }
        ) { Text("Refresh the friends list") }
    }
}

/** `Friends, 12`, said before the filter. */
internal fun friendsHeading(count: Int, busy: Boolean, loaded: Boolean): String = when {
    busy && !loaded -> "Friends. Reading your friends."
    !loaded -> "Friends. Not read yet."
    count == 0 -> "Friends, none"
    count == 1 -> "Friends, 1 friend"
    else -> "Friends, $count friends"
}

/**
 * The unread count, said as unknown when no record was read. A count that was
 * never read is never spoken as 0, which he would hear as a fact.
 */
internal fun unreadPhrase(unread: Int?): String = when {
    unread == null -> " The unread count is not known."
    unread > 0 -> " $unread unread."
    else -> ""
}

/** The same count, short, for a button's own words. */
internal fun unreadShort(unread: Int?): String = when {
    unread == null -> ", unread count not known"
    unread > 0 -> ", $unread unread"
    else -> ""
}

/** The name, then presence when the friends list said one. */
internal fun friendLine(friend: Friend): String =
    if (friend.presence.isBlank()) friendName(friend)
    else "${friendName(friend)}, ${friend.presence.trim()}"

/** Said in place of a name the friends list did not carry. Never an id or a hash. */
internal const val FRIEND_WITHOUT_NAME = "Friend with no name"

/** The friend's name, or the one sentence for a friend the list did not name. */
internal fun friendName(friend: Friend): String =
    friend.displayName.trim().ifBlank { FRIEND_WITHOUT_NAME }

/**
 * The status in plain words. Only what the friends list said, never a code: a
 * record with no status says the status is not known.
 */
internal fun friendStatus(friend: Friend): String =
    when (friend.presence.trim().lowercase(Locale.US)) {
        "online" -> "Online."
        "away" -> "Away."
        "offline" -> "Offline."
        else -> "The status is not known."
    }

/**
 * The one label a friend's row carries: the name, the status in plain words,
 * then what a tap does. No role word and no id: every word is one he reads.
 */
internal fun friendRowLabel(friend: Friend): String =
    "${friendName(friend)}. ${friendStatus(friend)} " +
        "Choose this to hear ${friendName(friend)} again, with Invite and Message."

/**
 * The one line a tap on the friend's row speaks. It repeats the name and the
 * status, then the two actions that send a call, so a tap always answers him.
 */
internal fun friendTapLine(friend: Friend): String =
    "${friendName(friend)}. ${friendStatus(friend)} " +
        "Invite asks ${friendName(friend)} to your party. " +
        "Message opens a direct message with ${friendName(friend)}."

/**
 * One friend of the Party tab as one tile.
 *
 * The whole tile is one node with one label, so TalkBack never lands on a button
 * that says only "button". A tap on the tile speaks [friendTapLine] in one line.
 * The two calls keep their own named controls, so the tap on the tile sends
 * nothing by itself.
 */
@Composable
private fun FriendRow(friend: Friend, actions: ShellActions, enabled: Boolean = true) {
    val view = LocalView.current
    val spoken = friendRowLabel(friend)
    val name = friendName(friend)
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .clickable { view.announceForAccessibility(friendTapLine(friend)) }
            .semantics { contentDescription = spoken },
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            // The label lives on the tile, so the drawn words are not said twice.
            Text(
                friendLine(friend),
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.clearAndSetSemantics {}
            )
            Spacer(Modifier.size(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = { actions.inviteFriend(friend) },
                    enabled = enabled,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .semantics { contentDescription = "Invite $name to your party" }
                ) { Text("Invite", modifier = Modifier.clearAndSetSemantics {}) }
                OutlinedButton(
                    onClick = { actions.openWhisper(friend) },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .semantics { contentDescription = "Open a direct message with $name" }
                ) { Text("Message", modifier = Modifier.clearAndSetSemantics {}) }
            }
        }
    }
}

internal fun chatMessageCount(count: Int): String =
    if (count == 1) "1 message" else "$count messages"

internal fun LazyListScope.partyChatSection(state: AppState, actions: ShellActions) {
    item {
        HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
        Text(
            "Chat",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.semantics { heading() }
        )
        val line = when {
            state.chatTarget != null && state.chatLoading ->
                "Reading the chat messages with ${state.chatTitle}."
            state.chatTarget != null && state.chatFailed ->
                "The chat with ${state.chatTitle} could not be read."
            state.chatTarget != null ->
                "Chat open with ${state.chatTitle}. ${chatMessageCount(state.chatMessages.size)}."
            state.chatConversationId.isNotBlank() ->
                "Party chat is ready." + unreadPhrase(state.chatUnread)
            else -> "No chat is open. Join a party to use party chat."
        }
        Text(
            line,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.semantics { contentDescription = line }
        )
    }

    if (state.chatTarget == null) {
        item {
            OutlinedButton(
                onClick = actions.openPartyChat,
                enabled = state.chatConversationId.isNotBlank(),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp)
                    .semantics {
                        contentDescription = "Open party chat" + unreadShort(state.chatUnread)
                    }
            ) {
                Text("Party chat" + unreadShort(state.chatUnread))
            }
        }
        item {
            Text(
                "For a direct message, search for a friend, then choose Message.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    } else {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    state.chatTitle,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                TextButton(
                    onClick = actions.closeChat,
                    modifier = Modifier.semantics { contentDescription = "Close the chat" }
                ) { Text("Close the chat") }
            }
        }
        if (state.chatMessages.isEmpty()) {
            item {
                val emptyLine = when {
                    state.chatLoading || !state.chatLoaded && !state.chatFailed ->
                        "Reading the messages."
                    state.chatFailed -> state.chatFailure
                        ?: "The chat could not be read. Close the chat, then open it again."
                    else -> "No messages yet. Type a message, then send it."
                }
                Text(
                    emptyLine,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 8.dp)
                )
            }
        }
        itemsIndexed(state.chatMessages, key = { index, line ->
            chatRowKey(line.id, line.sender, index)
        }) { _, line ->
            val spoken = if (line.mine) {
                "You said: ${line.text}"
            } else {
                "${line.sender} said: ${line.text}"
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp)
                    .semantics(mergeDescendants = true) { contentDescription = spoken }
            ) {
                Text(
                    if (line.mine) "You" else line.sender,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.clearAndSetSemantics {}
                )
                Text(
                    line.text,
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.clearAndSetSemantics {}
                )
            }
        }
        item {
            OutlinedTextField(
                value = state.chatText,
                onValueChange = actions.chatDraft,
                label = { Text("Your message") },
                singleLine = false,
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics { contentDescription = "Your message text" }
            )
        }
        item {
            val busy = state.chatBusy
            val canSend = !busy && state.chatLoaded && !state.chatLoading &&
                !state.chatFailed && state.chatText.isNotBlank()
            val label = when {
                busy -> "Sending your message"
                state.chatLoading -> "Loading messages"
                state.chatFailed -> "Chat unavailable"
                else -> "Send your message"
            }
            val description = when {
                busy -> "Sending your message."
                state.chatLoading -> "Wait for the chat messages to load."
                state.chatFailed -> "Close and reopen the chat to send a message."
                else -> "Send your message to the chat."
            }
            Button(
                onClick = actions.sendChat,
                enabled = canSend,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp)
                    .semantics { contentDescription = description }
            ) {
                Text(label)
            }
        }
    }
}
