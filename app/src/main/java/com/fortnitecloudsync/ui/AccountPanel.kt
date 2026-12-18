package com.fortnitecloudsync.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/**
 * The Account screen, inside the Settings tab: who is signed in, what the cloud
 * holds, the app version, the way to forget this phone's key and the way out.
 *
 * Every line is written to be heard, and each button names what it does and what
 * happens next.
 */
@Composable
internal fun AccountTab(state: AppState, actions: ShellActions) {
    val name = state.accountLabel.ifBlank { "your Epic account" }
    val version = state.appVersion.ifBlank { "unknown" }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            "Account. Your Epic sign-in, the cloud and this app's version.",
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.semantics { heading() }
        )
        Text(
            "Signed in as $name.",
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.semantics { contentDescription = "Signed in as $name." }
        )
        Text(
            state.cloudStatus,
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.semantics { contentDescription = state.cloudStatus }
        )
        Text(
            "App version $version.",
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.semantics { contentDescription = "App version $version." }
        )
        Notice(state.notice)
        Button(
            onClick = actions.addShortcut,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .semantics {
                    contentDescription =
                        "Add a home screen shortcut. Opening it switches your party to your saved mode."
                }
        ) { Text("Add a home screen shortcut") }
        Button(
            onClick = actions.forgetDevice,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .semantics {
                    contentDescription =
                        "Forget this device. It removes the saved key and signs you out. " +
                            "You will need to sign in again."
                }
        ) { Text("Forget this device") }
        Button(
            onClick = actions.signOut,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .semantics {
                    contentDescription = "Sign out of Epic. The app returns to the sign-in screen."
                }
        ) { Text("Sign out of Epic") }
    }
}
