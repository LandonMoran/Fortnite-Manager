package com.fortnitecloudsync.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Divider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.fortnitecloudsync.eosparties.Friend
import com.fortnitecloudsync.eosparties.Friends

// The friend list and the chat of the Party tab, kept as LazyListScope
// extensions so PartyTab stays short.

internal fun LazyListScope.partyFriendSection(state: AppState, actions: ShellActions) {
    item {
        Divider(modifier = Modifier.padding(vertical = 4.dp))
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
    items(state.friendResults, key = { "friend-" + it.accountId }) { friend ->
        val spoken = friendLine(friend)
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                spoken,
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier
                    .weight(1f)
                    .semantics { contentDescription = spoken }
            )
            OutlinedButton(
                onClick = { actions.inviteFriend(friend) },
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .semantics {
                        contentDescription = "Invite ${friend.displayName} to your party"
                    }
            ) { Text("Invite") }
            Spacer(Modifier.size(8.dp))
            OutlinedButton(
                onClick = { actions.openWhisper(friend) },
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .semantics {
                        contentDescription = "Open a direct message to ${friend.displayName}"
                    }
            ) { Text("Message") }
        }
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
    if (friend.presence.isBlank()) friend.displayName
    else "${friend.displayName}, ${friend.presence}"

internal fun LazyListScope.partyChatSection(state: AppState, actions: ShellActions) {
    item {
        Divider(modifier = Modifier.padding(vertical = 4.dp))
        Text(
            "Chat",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.semantics { heading() }
        )
        val line = when {
            state.chatTarget != null -> "Chat open with ${state.chatTitle}. ${state.chatMessages.size} messages."
            state.chatConversationId.isNotBlank() || state.partyId.isNotBlank() ->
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
                enabled = state.chatConversationId.isNotBlank() || state.partyId.isNotBlank(),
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
                Text(
                    "No messages yet. Type a message, then send it.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 8.dp)
                )
            }
        }
        items(state.chatMessages, key = { it.id }) { line ->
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
            Button(
                onClick = actions.sendChat,
                enabled = !state.chatBusy && state.chatText.isNotBlank(),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp)
                    .semantics { contentDescription = "Send your message to the chat" }
            ) {
                Text(if (state.chatBusy) "Sending your message" else "Send your message")
            }
        }
    }
}
