package com.fortnitecloudsync.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.fortnitecloudsync.data.ShellTab
import com.fortnitecloudsync.data.PlayMode
import com.fortnitecloudsync.data.ShellTabs

/**
 * The one line said when the first screen cannot be built.
 *
 * It says what still works: the tab list. It never names a tab, because a name
 * here went stale when the tabs changed. Nothing is uploaded and nothing is
 * logged.
 */
const val START_FAILED = "Something failed at start. Restart the app to try again."

/**
 * The start-up guard.
 *
 * A failed launch records its crash in one local flag and comes back once. This
 * launch reads that flag, clears it, and draws the tab list instead of the
 * screen that failed, with the one line [START_FAILED] spoken once. The next
 * normal launch tries the real screen again.
 *
 * A composable body cannot catch a child's exception in Compose, so the catch
 * lives where the crash is delivered: the process's uncaught-exception handler
 * in `MainActivity`. This composable only chooses what to draw.
 */
@Composable
fun StartGuard(safeMode: Boolean, content: @Composable () -> Unit) {
    if (safeMode) {
        StartFallback()
    } else {
        content()
    }
}

/**
 * The tab list that is drawn when the first screen fails. It says the one line
 * once, then the eight named tabs. The open tab says that it could not be drawn.
 */
@Composable
private fun StartFallback() {
    val view = LocalView.current
    var open by remember { mutableStateOf(ShellTab.HOME) }

    LaunchedEffect(Unit) {
        view.announceForAccessibility(START_FAILED)
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Text(
            START_FAILED,
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp)
                .semantics {
                    heading()
                    contentDescription = START_FAILED
                }
        )

        ScrollableTabRow(
            selectedTabIndex = open.ordinal,
            edgePadding = 8.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            ShellTabs.bar(PlayMode.OTHER).forEach { tab ->
                Tab(
                    selected = open == tab,
                    onClick = { open = tab },
                    text = {
                        Text(tab.label, modifier = Modifier.clearAndSetSemantics { })
                    },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .semantics { contentDescription = tab.spoken }
                )
            }
        }

        val line = open.spoken + ". Restart the app to open this tab."
        Box(modifier = Modifier.weight(1f).padding(16.dp)) {
            Text(
                line,
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.semantics {
                    contentDescription = line
                    liveRegion = LiveRegionMode.Polite
                }
            )
        }
    }
}
