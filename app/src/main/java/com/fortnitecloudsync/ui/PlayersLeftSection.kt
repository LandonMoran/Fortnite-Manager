package com.fortnitecloudsync.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fortnitecloudsync.data.PartySpeechTruth
import com.fortnitecloudsync.data.PresenceController

/**
 * The "Players left" section of the Party tab.
 *
 * It shows one number, and only when Epic sent it: `N players left`, with the same
 * words as the content description so TalkBack reads the line itself. When there
 * is no number it shows one plain sentence about that, and never a stand-in count.
 *
 * The line is a polite live region, so a new number is read when it arrives, even
 * when focus sits on the button. The view used to announce the same sentence a
 * second time; it now says it once.
 */
@Composable
internal fun PlayersLeftSection() {
    val state by PresenceController.state.collectAsStateWithLifecycle()

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // "This match" is only said when the presence record says there is one.
        val heading = PartySpeechTruth.playersLeftHeading(state.inMatch)
        Text(
            heading,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.semantics {
                heading()
                contentDescription = heading
            }
        )

        val sentence = state.sentence
        if (sentence != null) {
            Text(
                sentence,
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics {
                        contentDescription = sentence
                        liveRegion = LiveRegionMode.Polite
                    }
            )
        } else {
            val note = PartySpeechTruth.playersLeftNote(
                inMatch = state.inMatch,
                numberRead = false,
                failure = state.failure,
                checked = state.checked,
                busy = state.busy
            )
            Text(
                note,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp)
                    .semantics {
                        contentDescription = note
                        if (state.failure != null) liveRegion = LiveRegionMode.Polite
                    }
            )
        }

        OutlinedButton(
            onClick = { PresenceController.refresh() },
            enabled = !state.busy,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .semantics {
                    contentDescription = if (state.busy) {
                        "Refreshing players left. Wait for the read to finish."
                    } else {
                        "Refresh players left"
                    }
                }
        ) {
            Text(if (state.busy) "Refreshing players left" else "Refresh players left")
        }
    }
}
