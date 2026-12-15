package com.fortnitecloudsync.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.LocalView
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

    LaunchedEffect(Unit) { actions.load() }
    LaunchedEffect(state.questNotice) {
        if (state.questNotice.isNotBlank()) view.announceForAccessibility(state.questNotice)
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
        questsSection(state, actions)
    }
}
