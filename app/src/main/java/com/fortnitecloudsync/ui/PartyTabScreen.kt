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
import androidx.compose.material3.Switch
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
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fortnitecloudsync.data.AppSettings
import com.fortnitecloudsync.data.ChangeVoice
import com.fortnitecloudsync.data.ConnectionLine
import com.fortnitecloudsync.data.Fill
import com.fortnitecloudsync.data.InvitePermission
import com.fortnitecloudsync.data.Joinability
import com.fortnitecloudsync.data.PartySpeechTruth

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
    val memberCount = state.partyPlayerCount
    // A failed read is drawn as well as spoken: the tab shows the reason in full,
    // so a blind user and a sighted helper read the same sentence.
    val partyFailure = PartySpeechTruth.readFailureLine(state.partyFailure)
    val partyLine = when {
        partyFailure != null -> partyFailure
        state.partyBusy -> "Reading the party now."
        !state.partyLoaded -> "The party is not read yet. Choose Refresh the party."
        // No party at all is not "no players in the party": the tab says which.
        else -> PartySpeechTruth.partyLine(
            memberCount,
            state.leaderKnown,
            state.isLeader,
            hasParty = state.partyId.isNotBlank()
        )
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
                    enabled = !state.partyBusy,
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

        // Friends and the invitations to him come first: that is what he opens
        // this tab for. The search field sits under the friend rows, so the list
        // is heard before the box that filters it.
        partyFriendSection(state, actions)
        partyInvitesSection(state, actions)

        // How many players are left in his own match. The number comes from the one
        // prop Epic sends (`Event_PlayersAlive`) and from nowhere else: no party size
        // and no total player count stand in for it.
        item { PlayersLeftSection() }

        // The party link switch. Off stops the foreground service, so the notice
        // leaves the shade and nothing keeps reading while the app is away.
        item {
            val on = state.appSettings.partyLinkOn
            // A value he never saved is the app's default, and it says so.
            val stored = state.appSettings.isStored(AppSettings.PARTY_LINK)
            val stateWord = AppSettings.switchWord(on, stored).lowercase()
            Text(
                "Party link",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.semantics { heading() }
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    if (on) {
                        "Party link. The connection notice stays in the notification shade."
                    } else {
                        "Party link. The connection notice is gone."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
                Switch(
                    checked = on,
                    onCheckedChange = { next -> actions.partyLink(next) },
                    modifier = Modifier.semantics {
                        contentDescription = if (on) {
                            "Party link. Turn it off to stop the connection notice."
                        } else {
                            "Party link. Turn it on to keep the connection notice."
                        }
                        stateDescription = stateWord
                    }
                )
            }
        }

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
            // The buttons wait for a real read: a press before the party is read
            // could overwrite a permission the app never saw.
            val read = state.joinability != null
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Joinability.values().forEach { target ->
                    val selected = state.joinability == target
                    ChoiceButton(
                        text = joinabilityLabel(target),
                        selected = selected,
                        spoken = joinabilityName(target, read = read, selected = selected),
                        onClick = { actions.joinability(target) },
                        enabled = read
                    )
                }
            }
        }

        item {
            Text(
                "Who can invite people",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.semantics { heading() }
            )
            Text(
                state.invitePermission?.spoken ?: "Who can invite: not known yet.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.semantics {
                    contentDescription = state.invitePermission?.spoken
                        ?: "Who can invite: not known yet."
                }
            )
        }

        item {
            val read = state.joinability != null && state.invitePermission != null
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                InvitePermission.values().forEach { target ->
                    val selected = state.invitePermission == target
                    ChoiceButton(
                        text = inviteLabel(target),
                        selected = selected,
                        spoken = inviteName(target, read = read, selected = selected),
                        onClick = { actions.invitePermission(target) },
                        enabled = read
                    )
                }
            }
        }

        // Fill is the one switch on Home, and it is the only fill control in the app.

        if (state.partyId.isNotBlank()) {
            item {
                OutlinedButton(
                    onClick = { leaveAsked = true },
                    enabled = !state.isLoading,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp)
                        .semantics { contentDescription = "Leave the party. Asks first." }
                ) { Text("Leave the party") }
            }
        }

        // The rest of the party, after the people and the invitations.
        partyMembersSection(state, actions, onKick = { kickTarget = it })
        partyJoinRequestsSection(state, actions)
        partyChatSection(state, actions)
    }
}

/**
 * The name of one who-can-join choice. The buttons wait for a real read, because
 * a press before the party is read could overwrite a permission the app never
 * saw, so a refused button says that reason in its own name.
 */
internal fun joinabilityLabel(target: Joinability): String = when (target) {
    Joinability.OPEN -> "Open"
    Joinability.INVITE_ONLY -> "Invite only"
    Joinability.CLOSED -> "Closed"
}

internal fun joinabilityName(target: Joinability, read: Boolean, selected: Boolean): String {
    val what = when (target) {
        Joinability.OPEN -> "Let anyone join your party"
        Joinability.INVITE_ONLY -> "Let only people you invite join your party"
        Joinability.CLOSED -> "Let nobody join your party"
    }
    if (!read) return "$what. Not read from the party yet, so it cannot change."
    return "$what, " + if (selected) "selected" else "not selected"
}

internal fun inviteLabel(target: InvitePermission): String = when (target) {
    InvitePermission.ANYONE -> "Anyone"
    InvitePermission.ANY_MEMBER -> "Any party member"
    InvitePermission.LEADER -> "Only the leader"
}

/** The name of one who-can-invite choice, said as one sentence. */
internal fun inviteName(target: InvitePermission, read: Boolean, selected: Boolean): String {
    val what = when (target) {
        InvitePermission.ANYONE -> "Let anyone in the party invite people"
        InvitePermission.ANY_MEMBER -> "Let any party member invite people"
        InvitePermission.LEADER -> "Let only the leader invite people"
    }
    if (!read) return "$what. Not read from the party yet, so it cannot change."
    return "$what, " + if (selected) "selected" else "not selected"
}
