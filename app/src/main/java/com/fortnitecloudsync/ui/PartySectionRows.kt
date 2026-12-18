package com.fortnitecloudsync.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.fortnitecloudsync.data.PartySpeechTruth

// The three list sections of the Party tab. Each one is a LazyListScope
// extension, so the rows stay lazy and PartyTab keeps the dialogs.

/**
 * `Players in your party, 3 players`, with the count in words a person reads.
 *
 * A count is said only from a read that finished. Before that the heading says
 * it was not read: `none` is a fact about the party, and the app had none.
 */
internal fun playersHeading(
    count: Int?,
    loaded: Boolean = true,
    hasParty: Boolean = count != null && count > 0
): String = PartySpeechTruth.membersHeading(count, loaded, hasParty)

/**
 * One member, said as one sentence: the name, the role and the platform.
 *
 * A role the record did not give is left out, so a party whose leader is not known
 * never calls a member "member" as if the leader were known.
 */
internal fun memberSentence(member: PartyMemberLine): String =
    listOf(member.name, member.role, member.platform)
        .map { it.trim().trimEnd('.') }
        .filter { it.isNotBlank() }
        .joinToString(". ") + "."

internal fun LazyListScope.partyMembersSection(
    state: AppState,
    actions: ShellActions,
    onKick: (PartyMemberLine) -> Unit
) {
    item {
        HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
        val line = playersHeading(
            state.partyPlayerCount,
            state.partyLoaded,
            state.partyId.isNotBlank()
        )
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
    if (state.partyMembers.isEmpty()) {
        // Four different facts, four sentences: a failed read, no read yet, no
        // party at all, and a party with nobody in it.
        val empty = PartySpeechTruth.emptyMembersLine(
            loaded = state.partyLoaded,
            hasParty = state.partyId.isNotBlank(),
            failure = state.partyFailure,
            sizeKnown = state.partyPlayerCount != null
        )
        item {
            Text(
                empty,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .padding(vertical = 8.dp)
                    .semantics { contentDescription = empty }
            )
        }
    } else {
        itemsIndexed(state.partyMembers, key = { index, member ->
            "member-$index-" + member.accountId
        }) { _, member ->
            val spoken = memberSentence(member)
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    // One node for the name and its role. The buttons below keep
                    // their own sentences, so nothing here is merged away.
                    Text(
                        spoken,
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.semantics { contentDescription = spoken }
                    )
                    val canPromote = state.isLeader && member.accountId != state.selfAccountId
                    val canKick = state.isLeader && member.accountId != state.selfAccountId
                    if (canPromote || canKick) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (canPromote) {
                                OutlinedButton(
                                    onClick = {
                                        actions.promoteMember(member.accountId, member.name)
                                    },
                                    enabled = !state.isLoading,
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .semantics {
                                            contentDescription =
                                                "Make ${member.name} the party leader"
                                        }
                                ) { Text("Make ${member.name} the leader") }
                            }
                            if (canKick) {
                                OutlinedButton(
                                    onClick = { onKick(member) },
                                    enabled = !state.isLoading,
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .semantics {
                                            contentDescription =
                                                "Kick ${member.name} from the party. Asks first."
                                        }
                                ) { Text("Kick ${member.name}") }
                            }
                        }
                    }
                }
            }
        }
    }
}

internal fun LazyListScope.partyInvitesSection(state: AppState, actions: ShellActions) {
    if (state.invites.isNotEmpty()) {
        item {
            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
            val count = state.invites.size
            val line = "Invitations to you, " +
                if (count == 1) "1 invitation" else "$count invitations"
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
        itemsIndexed(state.invites, key = { index, invite ->
            "invite-$index-" + invite.partyId + invite.inviterId
        }) { _, invite ->
            val name = invite.inviterName.ifBlank { "a player" }
            AnswerRow(
                spoken = "Invitation from $name",
                text = "Invitation from $name",
                acceptLabel = "Join $name's party",
                declineLabel = "Decline the invitation from $name",
                onAccept = { actions.acceptInvite(invite) },
                onDecline = { actions.declineInvite(invite) },
                enabled = !state.isLoading
            )
        }
    }
}

internal fun LazyListScope.partyJoinRequestsSection(state: AppState, actions: ShellActions) {
    if (state.joinRequests.isNotEmpty()) {
        item {
            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
            val count = state.joinRequests.size
            val line = "Requests to join you, " +
                if (count == 1) "1 request" else "$count requests"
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
        itemsIndexed(state.joinRequests, key = { index, request ->
            "request-$index-" + request.requesterId
        }) { _, request ->
            val name = request.requesterName.ifBlank { "a player" }
            AnswerRow(
                spoken = "$name asks to join your party",
                text = "$name asks to join your party",
                acceptLabel = "Let $name join your party",
                declineLabel = "Turn down $name's request to join",
                onAccept = { actions.acceptRequest(request) },
                onDecline = { actions.declineRequest(request) },
                enabled = !state.isLoading
            )
        }
    }
}
