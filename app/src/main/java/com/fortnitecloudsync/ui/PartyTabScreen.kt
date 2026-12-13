package com.fortnitecloudsync.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fortnitecloudsync.data.ChangeVoice
import com.fortnitecloudsync.data.ConnectionLine
import com.fortnitecloudsync.data.Fill

/**
 * The Party tab. The header says where the party stands and offers the one
 * refresh. The sections below it live in their own files, and the two questions
 * (kick a player, leave the party) stay here.
 */
@Composable
internal fun PartyTab(state: AppState, actions: ShellActions) {
    var kickTarget by remember { mutableStateOf<PartyMemberLine?>(null) }
    var leaveAsked by remember { mutableStateOf(false) }
    val top = rememberTabTop()
    // The line comes from the connection service. It is only "connected" after a
    // real answer from Epic, so it is never a claim the app cannot back.
    val connection by ConnectionLine.line.collectAsStateWithLifecycle()

    // The tab says where it is before any button: the count, then his own role.
    val memberCount = state.partyMembers.size
    val partyLine = when {
        state.partyBusy -> "Reading the party now."
        !state.partyLoaded -> "The party is not read yet. Choose Refresh the party."
        memberCount == 0 -> "No players in the party."
        else -> "Party of $memberCount." +
            if (state.isLeader) " You are the leader." else " You are not the leader."
    }

    kickTarget?.let { member ->
        ConfirmDialog(
            question = "Kick ${member.name} from the party?",
            confirm = "Kick ${member.name} from the party",
            dismiss = "Keep ${member.name} in the party",
            onConfirm = {
                kickTarget = null
                actions.kickMember(member.accountId, member.name)
            },
            onDismiss = { kickTarget = null }
        )
    }
    if (leaveAsked) {
        ConfirmDialog(
            question = "Leave your party?",
            confirm = "Leave the party",
            dismiss = "Stay in the party",
            onConfirm = {
                leaveAsked = false
                actions.leaveParty()
            },
            onDismiss = { leaveAsked = false }
        )
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        "Party. Your Fortnite party, from your Epic account.",
                        style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier
                            .tabTop(top)
                            .semantics { heading() }
                    )
                    Text(
                        partyLine,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.semantics { contentDescription = partyLine }
                    )
                    Text(
                        connection,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.semantics { contentDescription = connection }
                    )
                }
                OutlinedButton(
                    onClick = actions.refreshParty,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .semantics { contentDescription = "Refresh the party and read it again" }
                ) {
                    Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.size(6.dp))
                    Text("Refresh the party")
                }
            }
        }

        item { Notice(state.notice) }

        // How many players are left in his own match. The number comes from the one
        // prop Epic sends (`Event_PlayersAlive`) and from nowhere else: no party size
        // and no total player count stand in for it.
        item { PlayersLeftSection() }

        item {
            Text(
                "Who can join your party",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.semantics { heading() }
            )
            Text(
                state.joinability?.spoken ?: "Who can join: not known yet.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.semantics {
                    contentDescription = state.joinability?.spoken
                        ?: "Who can join: not known yet."
                }
            )
        }
        item {
            val open = state.joinability?.wire == "OPEN"
            val inviteOnly = state.joinability?.wire == "INVITE_ONLY"
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ChoiceButton(
                    text = "Open",
                    selected = open,
                    spoken = "Let anyone join your party" +
                        if (open) ", selected" else "",
                    onClick = { actions.joinability(true) }
                )
                ChoiceButton(
                    text = "Invite only",
                    selected = inviteOnly,
                    spoken = "Let only people you invite join your party" +
                        if (inviteOnly) ", selected" else "",
                    onClick = { actions.joinability(false) }
                )
            }
        }

        // Fill is a party setting, like privacy. One node per choice.
        item {
            Text(
                "Fill your squad",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold
            )
            val fillLine = when (state.partyFill) {
                Fill.ON -> "Fill is on."
                Fill.OFF -> "No fill."
                null -> "Fill: not known yet."
            }
            Text(
                fillLine,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.semantics { contentDescription = fillLine }
            )
        }
        item {
            val fillOn = state.partyFill == Fill.ON
            val noFill = state.partyFill == Fill.OFF
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ChoiceButton(
                    text = "Fill on",
                    selected = fillOn,
                    spoken = "Fill on. Other players can join your squad" +
                        if (fillOn) ", selected" else "",
                    onClick = { actions.fill(Fill.ON) }
                )
                ChoiceButton(
                    text = "No fill",
                    selected = noFill,
                    spoken = "No fill. Only your party plays" +
                        if (noFill) ", selected" else "",
                    onClick = { actions.fill(Fill.OFF) }
                )
            }
        }

        // An island has no fill and only two privacy states. Both buttons write
        // the proved party joinability and read it back.
        item {
            Text(
                "Creative island privacy",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold
            )
            val islandLine = when (state.joinability?.wire) {
                "INVITE_ONLY" -> ChangeVoice.islandPrivate()
                "OPEN" -> ChangeVoice.islandPublic()
                else -> "Island privacy: not known yet."
            }
            Text(
                islandLine,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.semantics { contentDescription = islandLine }
            )
        }
        item {
            val private = state.joinability?.wire == "INVITE_ONLY"
            val public = state.joinability?.wire == "OPEN"
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ChoiceButton(
                    text = "Island private",
                    selected = private,
                    spoken = "Island private. Only your party can join" +
                        if (private) ", selected" else "",
                    onClick = { actions.islandPrivate(true) }
                )
                ChoiceButton(
                    text = "Island public",
                    selected = public,
                    spoken = "Island public. Anyone can join your party" +
                        if (public) ", selected" else "",
                    onClick = { actions.islandPrivate(false) }
                )
            }
        }

        if (state.partyId.isNotBlank()) {
            item {
                OutlinedButton(
                    onClick = { leaveAsked = true },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp)
                        .semantics { contentDescription = "Leave the party. Asks first." }
                ) { Text("Leave the party") }
            }
        }

        partyMembersSection(state, actions, onKick = { kickTarget = it })
        partyInvitesSection(state, actions)
        partyJoinRequestsSection(state, actions)
        partyFriendSection(state, actions)
        partyChatSection(state, actions)
    }
}
