package com.fortnitecloudsync.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.fortnitecloudsync.data.ProgressActions
import com.fortnitecloudsync.data.ProgressUiState
import kotlinx.coroutines.delay

/**
 * The Progress tab: the level, the XP, the XP left in this level, the account
 * level, the season and the wins.
 *
 * Quests have their own tab now, so this screen says nothing about them. The XP is
 * the number Epic keeps inside the current level. The one next-level line comes
 * from `LevelXp`, which states a number only when the read proves it.
 */
@Composable
fun ProgressTab(state: ProgressUiState, actions: ProgressActions) {
    val view = LocalView.current
    val top = rememberTabTop()

    LaunchedEffect(Unit) { actions.load() }
    // The age of the numbers is kept true while the tab is open, so a read from
    // ten minutes ago never says "less than a minute ago".
    LaunchedEffect(state.loaded) {
        if (!state.loaded) return@LaunchedEffect
        actions.refreshAge()
        while (true) {
            delay(30_000)
            actions.refreshAge()
        }
    }
    var lastNoticeId by remember { mutableStateOf(state.noticeId) }
    LaunchedEffect(state.noticeId) {
        if (state.noticeId > lastNoticeId) {
            lastNoticeId = state.noticeId
            if (state.notice.isNotBlank()) view.announceForAccessibility(state.notice)
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (state.busy) {
                        "Your progress. Reading."
                    } else {
                        "Your progress. Level and wins from your Epic account."
                    },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .weight(1f)
                        .tabTop(top)
                        .semantics { heading() }
                )
                OutlinedButton(
                    onClick = actions.refresh,
                    enabled = !state.busy,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .semantics {
                            contentDescription = if (state.busy) {
                                "Refresh your progress. Wait for the read to finish."
                            } else {
                                "Refresh your progress"
                            }
                        }
                ) {
                    Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.size(6.dp))
                    Text("Refresh progress", modifier = Modifier.clearAndSetSemantics {})
                }
            }
        }

        item { Notice(state.notice) }

        item { StatLine(state.levelText) }
        item { StatLine(state.xpText) }
        item { StatLine(state.nextLevelText) }
        item { StatLine(state.accountLevelText) }
        item { StatLine(state.seasonText) }
        item { StatLine(state.winsText) }
        // Old numbers carry their age, so he knows how old they are.
        item { StatLine(state.ageText) }
    }
}

@Composable
private fun StatLine(text: String) {
    if (text.isBlank()) return
    // One node, one line. The text is not repeated as a description, and the
    // line is not a live region, so a refresh does not read it out again.
    Text(
        text = text,
        style = MaterialTheme.typography.bodyLarge
    )
}
