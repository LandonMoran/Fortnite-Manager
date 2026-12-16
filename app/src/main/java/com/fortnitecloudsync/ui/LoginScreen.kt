package com.fortnitecloudsync.ui

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.fortnitecloudsync.R

/**
 * The sign-in screen: what it is, one state line, and the one button.
 *
 * The sign-in steps are not drawn here. They stay in the Log screen in Settings,
 * behind its own row, with its Copy control. This screen says one thing at a
 * time, because it is heard, never seen.
 *
 * On a first run it says only that nobody is signed in yet. It never says a
 * sign-in ended, because nothing ended. The one sentence in [signInError] is
 * shown only when a saved sign-in really failed, or when the start check gave no
 * answer, and it says what to do next.
 *
 * The button is never disabled by the start check: a blind user must never be
 * locked out of the only way in.
 */
@Composable
fun LoginScreen(
    onSignIn: () -> Unit,
    isLoading: Boolean,
    /** The one sentence a failed saved sign-in needs. Null when there is none. */
    signInError: String? = null,
    /** Shown only when a saved sign-in exists and Epic did not answer the check. */
    onRetrySavedSignIn: (() -> Unit)? = null,
    /** True while the saved sign-in check runs again after a tap. */
    savedSignInChecking: Boolean = false
) {
    val intro = stringResource(R.string.login_intro)
    val signInName = stringResource(R.string.login_button)
    val signingInName = stringResource(R.string.login_state_signing_in)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = stringResource(R.string.app_name),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.semantics { heading() }
            )
            Text(
                text = intro,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.semantics { contentDescription = intro }
            )
        }

        // The one sentence a failed saved sign-in needs. TalkBack says it as soon
        // as it appears, and the button below names the way out.
        if (signInError != null) {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics {
                        liveRegion = LiveRegionMode.Assertive
                        contentDescription = signInError
                    },
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.errorContainer
                )
            ) {
                // The card already says this sentence as one node. The drawn
                // copy is cleared, so TalkBack says it once, not twice.
                Text(
                    text = signInError,
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier
                        .padding(16.dp)
                        .clearAndSetSemantics { }
                )
            }
        }

        if (savedSignInChecking) {
            Text(
                text = "Checking your saved sign-in.",
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics {
                        liveRegion = LiveRegionMode.Polite
                        contentDescription = "Checking your saved sign-in."
                    }
            )
        }

        if (onRetrySavedSignIn != null || savedSignInChecking) {
            TextButton(
                onClick = { if (!savedSignInChecking) onRetrySavedSignIn?.invoke() },
                enabled = !savedSignInChecking,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp)
                    .semantics {
                        contentDescription = if (savedSignInChecking) {
                            "Checking your saved sign-in."
                        } else {
                            "Try the saved Epic sign-in check again."
                        }
                    }
            ) {
                Text(
                    if (savedSignInChecking) {
                        "Checking your saved sign-in"
                    } else {
                        "Try the saved sign-in check again"
                    },
                    modifier = Modifier.clearAndSetSemantics { }
                )
            }
        }

        Card(
            modifier = Modifier.fillMaxWidth(),
            elevation = CardDefaults.cardElevation(defaultElevation = 4.dp)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = stringResource(R.string.login_card_heading),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.semantics { heading() }
                )
                HorizontalDivider()
                Text(
                    text = stringResource(R.string.login_state_signed_out),
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = stringResource(R.string.login_how),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Button(
                    onClick = onSignIn,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp)
                        .semantics {
                            contentDescription = if (isLoading) signingInName else signInName
                        },
                    enabled = !isLoading
                ) {
                    if (isLoading) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            stringResource(R.string.login_button_busy),
                            modifier = Modifier.clearAndSetSemantics {}
                        )
                    } else {
                        Text(
                            stringResource(R.string.login_button),
                            modifier = Modifier.clearAndSetSemantics {}
                        )
                    }
                }
            }
        }
    }
}
