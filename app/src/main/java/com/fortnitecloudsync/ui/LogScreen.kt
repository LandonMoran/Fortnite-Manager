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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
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
    val clipboard = LocalClipboardManager.current
    var copied by remember { mutableIntStateOf(0) }
    val lines = remember(copied) { SessionLog.all() }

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
            modifier = Modifier.semantics { heading() }
        )
        Text(
            if (lines.isEmpty()) {
                "No lines yet."
            } else {
                "Lines, ${lines.size}. Newest last."
            },
            style = MaterialTheme.typography.bodyMedium
        )
        Button(
            onClick = {
                clipboard.setText(AnnotatedString(SessionLog.text()))
                copied += 1
            },
            enabled = lines.isNotEmpty(),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .semantics {
                    contentDescription =
                        "Copy the whole log. It copies every line so you can paste it."
                }
        ) { Text(if (copied == 0) "Copy the whole log" else "Copied. Copy the whole log again") }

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
