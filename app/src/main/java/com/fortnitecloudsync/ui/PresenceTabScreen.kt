package com.fortnitecloudsync.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fortnitecloudsync.data.PresenceController
import com.fortnitecloudsync.data.PresenceUiState

/**
 * The Presence tab: players left, big and first, then the mode, then whether the
 * record says he is in a match, then one Refresh control.
 *
 * It is read-only. It reads what Epic published for this account, and it shows no
 * number Epic did not send.
 */
@Composable
internal fun PresenceTab(state: PresenceUiState) {
    val top = rememberTabTop()
    // A failed read says so. It is never drawn as `Not in a match`, because the
    // app did not read a match at all.
    // While the first read is out, the tab says it is reading. "No number from
    // Epic" is only true after a read that answered without a number.
    val line = state.failure ?: state.sentence
        ?: when {
            state.busy -> "Reading players left."
            !state.checked -> "No reading yet."
            else -> "No number from Epic"
        }
    val place = presencePlaceLine(
        checked = state.checked,
        inMatch = state.inMatch,
        failure = state.failure
    )
    val checking = "Checking players left."

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            if (state.busy) {
                "Presence. Reading players left."
            } else {
                "Presence. Players left in your match, from your Epic account."
            },
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier
                .tabTop(top)
                .semantics { heading() }
        )

        // The count is the first thing on the tab, and it is the biggest text.
        Text(
            line,
            style = MaterialTheme.typography.displaySmall,
            fontSize = 40.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier
                .fillMaxWidth()
                .semantics {
                    heading()
                    contentDescription = when {
                        state.failure != null -> "Players left. $line"
                        state.sentence != null -> "Players left. $line"
                        state.busy -> "Players left. Reading."
                        !state.checked -> "Players left. No reading yet."
                        else -> "Players left. No number from Epic for this match."
                    }
                }
        )

        // A playlist the app does not know is said as not known. It is never
        // `Unknown mode`, which pretends the app read a mode and named it.
        val modeLine = "Mode, ${state.mode?.takeIf { it.isNotBlank() } ?: "not known"}"
        Text(
            modeLine,
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.semantics { contentDescription = modeLine }
        )

        Text(
            "Match state. $place",
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.semantics { contentDescription = "Match state. $place" }
        )

        if (state.busy) {
            Text(
                checking,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.semantics { contentDescription = checking }
            )
        } else if (!state.checked) {
            Text(
                "No reading yet. This tab reads again every 15 seconds, and every " +
                    "60 seconds when the number stays the same.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        OutlinedButton(
            onClick = { PresenceController.refresh() },
            enabled = !state.busy,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .semantics {
                    contentDescription = if (state.busy) {
                        "Refreshing players left. Wait for the read to finish."
                    } else {
                        "Refresh players left"
                    }
                }
        ) { Text(if (state.busy) "Refreshing players left" else "Refresh players left") }

        Text(
            "This tab only reads. It never changes your account.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.semantics {
                contentDescription = "This tab only reads. It never changes your account."
            }
        )
    }
}

/**
 * The match-state line, with three states.
 *
 * `Not in a match` is said only after a read said so. Before the first read the
 * line says no match was read yet, so he never hears a match state the app did
 * not read.
 */
internal fun presencePlaceLine(checked: Boolean, inMatch: Boolean, failure: String?): String =
    when {
        failure != null -> "Not known, because the presence read failed."
        !checked -> "Not read yet."
        inMatch -> "In a match"
        else -> "Not in a match"
    }
