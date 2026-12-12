package com.fortnitecloudsync.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.fortnitecloudsync.data.Session
import com.fortnitecloudsync.data.token.SessionKeeper
import com.fortnitecloudsync.data.token.SignInProof
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The launch check: no signed-in screen opens until Epic accepts the saved
 * sign-in.
 *
 * A stored token can be dead while every stored field still looks right, so the
 * app makes one cheap call that needs a real token. The check runs only after the
 * app has already tried to restore the sign-in, so no two renewals can use the
 * same single-use refresh token.
 */
data class SessionCheck(val proof: SignInProof? = null) {

    /** The one sentence a failed check needs. Null when nothing failed. */
    val sentence: String?
        get() = when (proof) {
            // The key failure has its own words, so the app can say what ended.
            SignInProof.REJECTED -> Session.endedSentence() ?: SessionKeeper.SIGN_IN_AGAIN
            SignInProof.UNREACHABLE -> SessionKeeper.SIGN_IN_UNPROVED
            else -> null
        }

    /** True only when Epic accepted the saved token. */
    val working: Boolean
        get() = proof == SignInProof.WORKING
}

/** Run the check once each time a sign-in is restored, and hold its answer. */
@Composable
fun rememberSessionCheck(active: Boolean): SessionCheck {
    var check by remember { mutableStateOf(SessionCheck()) }
    LaunchedEffect(active) {
        check = SessionCheck()
        if (!active) return@LaunchedEffect
        val proof = withContext(Dispatchers.IO) { Session.proveSignIn() }
        check = SessionCheck(proof)
    }
    return check
}

/**
 * The screen between the launch and a signed-in tab: one sentence, and nothing
 * about the account or the party, because nothing is proved yet.
 */
@Composable
fun SessionCheckScreen(sentence: String?) {
    val line = sentence ?: "Checking your saved Epic sign-in."
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        CircularProgressIndicator()
        Text(
            text = line,
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.semantics {
                heading()
                liveRegion = LiveRegionMode.Assertive
                contentDescription = line
            }
        )
    }
}
