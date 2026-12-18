package com.fortnitecloudsync.ui

import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.fortnitecloudsync.data.PassesActions
import com.fortnitecloudsync.data.PassesUiState

/**
 * The Quests tab: his quest list, and nothing else.
 *
 * Quests used to sit inside the Battle Pass, and they only showed while the
 * Battle Pass was the open pass. The Quests tab then showed level and wins
 * instead, so the quests could not be reached at all. Now the Quests tab holds
 * the one quest list, whatever pass is open, and the Battle Pass tab holds only
 * the passes.
 *
 * The quests are live only while this tab is on screen and this app is in front.
 * Leaving the tab or going to another app ends the watch, so nothing is read in
 * the background.
 */
@Composable
fun QuestsTab(state: PassesUiState, actions: PassesActions) {
    val view = LocalView.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val top = rememberTabTop()

    LaunchedEffect(Unit) { actions.load() }
    // Only a new quest notice is said. Reopening the tab never repeats an old
    // one, and the same failure text twice gets a new id and is said twice.
    var lastQuestNoticeId by remember { mutableStateOf(state.questNoticeId) }
    LaunchedEffect(PassesUiState().questNoticeId) {
        if (state.questNoticeId > lastQuestNoticeId) {
            lastQuestNoticeId = state.questNoticeId
            if (state.questNotice.isNotBlank()) view.announceForAccessibility(state.questNotice)
        }
    }

    DisposableEffect(lifecycleOwner) {
        actions.questSectionOpened()
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> actions.questForeground()
                Lifecycle.Event.ON_PAUSE -> actions.questBackground()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            actions.questSectionClosed()
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item(key = "quests-refresh") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (state.busy) {
                        "Your Quests. Reading."
                    } else {
                        "Your Quests. Quests from your Epic account."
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
                    enabled = !state.busy && !state.claimBusy,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .semantics {
                            contentDescription = if (state.busy || state.claimBusy) {
                                "Refresh your quests. Wait for the read to finish."
                            } else {
                                "Refresh your quests"
                            }
                        }
                ) {
                    Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.size(6.dp))
                    Text("Refresh", modifier = Modifier.clearAndSetSemantics { })
                }
            }
        }
        questsSection(state, actions)
    }
}
