package com.fortnitecloudsync.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * The one copy button for the log.
 *
 * Every screen that offers the log uses this one button, so there is one sentence
 * to learn and one result to hear. It copies every line, one line per row, and
 * says the whole log is on the clipboard.
 *
 * A screen that has nothing to copy either hides it ([visibleWhenEmpty] is false,
 * the login screen) or shows it as a disabled button (the Log screen, which says
 * why the log is empty above it).
 */
@Composable
fun CopyLogButton(
    messages: List<String>,
    modifier: Modifier = Modifier,
    visibleWhenEmpty: Boolean = false
) {
    if (messages.isEmpty() && !visibleWhenEmpty) return
    val context = LocalContext.current
    val clipboardManager = remember {
        context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
    }
    OutlinedButton(
        onClick = {
            val fullLog = messages.joinToString("\n")
            clipboardManager?.setPrimaryClip(
                ClipData.newPlainText(CopyLogWords.CLIP_LABEL, fullLog)
            )
            Toast.makeText(context, CopyLogWords.COPIED, Toast.LENGTH_SHORT).show()
        },
        enabled = messages.isNotEmpty(),
        modifier = modifier
            .heightIn(min = 48.dp)
            .semantics {
                contentDescription = if (messages.isEmpty()) CopyLogWords.EMPTY else CopyLogWords.LABEL
                role = Role.Button
            },
        contentPadding = PaddingValues(horizontal = 12.dp)
    ) {
        Icon(
            Icons.Default.ContentCopy,
            contentDescription = null,
            modifier = Modifier.size(18.dp)
        )
        Spacer(Modifier.width(8.dp))
        // The button's own name is the whole sentence. The short words drawn on
        // it are cleared here, so TalkBack says the sentence once and never the
        // short label after it.
        Text(
            CopyLogWords.SHORT,
            fontSize = 13.sp,
            modifier = Modifier.clearAndSetSemantics { }
        )
    }
}

/** The words of the one copy button, in one place so both screens say the same. */
object CopyLogWords {

    /** What the button is called when he reaches it. */
    const val LABEL = "Copy the whole log. It copies every line so you can paste it."

    /** What the disabled button is called when the log has no lines yet. */
    const val EMPTY = "Copy the whole log. There are no lines to copy yet."

    /** What he hears after he presses it. */
    const val COPIED = "The whole log is on the clipboard."

    /** The short words drawn on the button. */
    const val SHORT = "Copy the whole log"

    /** The name of the clipboard item, for the paste menu. */
    const val CLIP_LABEL = "Fortnite Manager status log"
}
