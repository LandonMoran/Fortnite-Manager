package com.fortnitecloudsync.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import com.fortnitecloudsync.data.CrashTrace
import com.fortnitecloudsync.data.SessionLog

/**
 * The Log screen: every line this session, and one button that copies all of it.
 *
 * A line is plain words first, then the detail in brackets, so he can read it with
 * TalkBack or paste it into a message without anyone needing to ask what a code
 * means.
 *
 * The screen never says a call is done or live: it shows the lines the app wrote,
 * and nothing else.
 */
@Composable
internal fun LogScreen(onBack: () -> Unit) {
    // The log is read as a changing value, not as one snapshot: a line written
    // after this screen opened must be drawn and copied like every other line.
    val lines by SessionLog.lines.collectAsStateWithLifecycle()
    val context = LocalContext.current
    // The saved crash trace stays on disk until this screen opens, so a crash
    // that repeats before the screen is reachable is shown again next launch.
    LaunchedEffect(Unit) { CrashTrace.acknowledge(context) }

    val top = rememberTabTop()
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(modifier = Modifier.fillMaxWidth()) {
            TextButton(
                onClick = onBack,
                modifier = Modifier.semantics { contentDescription = "Back to settings" }
            ) { Text("Back to settings") }
        }
        Text(
            "Log. Every line from this session, in words.",
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier
                .tabTop(top)
                .semantics { heading() }
        )
        Text(
            if (lines.isEmpty()) {
                "No lines yet."
            } else {
                "Lines, ${lines.size}. Newest last."
            },
            style = MaterialTheme.typography.bodyMedium
        )
        // One copy button for the whole app: the same button the login screen shows.
        CopyLogButton(
            messages = lines,
            modifier = Modifier.fillMaxWidth(),
            visibleWhenEmpty = true
        )

        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            contentPadding = PaddingValues(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            itemsIndexed(lines) { index, line ->
                Text(
                    line,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.semantics { contentDescription = line }
                )
            }
        }
    }
}
