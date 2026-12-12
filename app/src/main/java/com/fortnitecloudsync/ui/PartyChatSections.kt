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

// The friend list and the chat of the Party tab, kept as LazyListScope
// extensions so PartyTab stays short.

internal fun LazyListScope.partyFriendSection(state: AppState, actions: ShellActions) {
    item {
        Divider(modifier = Modifier.padding(vertical = 4.dp))
        Text(
            "Invite a friend to your party",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.semantics { heading() }
        )
    }
    item {
        OutlinedTextField(
            value = state.friendQuery,
            onValueChange = actions.friendQuery,
            label = { Text("Friend's name") },
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .semantics { contentDescription = "Friend's name to search for" }
        )
    }
    if (state.friendsBusy) {
        item {
            Text(
                "Searching your friends for \"${state.friendQuery}\".",
                style = MaterialTheme.typography.bodyMedium
            )
        }
    }
    if (state.friendQuery.isNotBlank() && !state.friendsBusy && state.friends.isEmpty()) {
        item {
            Text(
                "No friend is named \"${state.friendQuery}\". Search for another name.",
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
    items(state.friends, key = { "friend-" + it.accountId }) { friend ->
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(friend.displayName, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            OutlinedButton(
                onClick = { actions.inviteFriend(friend) },
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .semantics {
                        contentDescription = "Invite ${friend.displayName} to your party"
                    }
            ) { Text("Invite ${friend.displayName}") }
            Spacer(Modifier.size(8.dp))
            OutlinedButton(
                onClick = { actions.openWhisper(friend) },
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .semantics {
                        contentDescription =
                            "Open a direct message to ${friend.displayName}"
                    }
            ) { Text("Message ${friend.displayName}") }
        }
    }
}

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
                "Party chat is ready." +
                    if (state.chatUnread > 0) " ${state.chatUnread} unread." else ""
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
                        contentDescription = "Open party chat" +
                            if (state.chatUnread > 0) ". ${state.chatUnread} unread" else ""
                    }
            ) {
                Text(
                    if (state.chatUnread > 0) "Party chat, ${state.chatUnread} unread" else "Party chat"
                )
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
