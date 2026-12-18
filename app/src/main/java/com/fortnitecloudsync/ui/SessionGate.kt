package com.fortnitecloudsync.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import com.fortnitecloudsync.data.SignInWords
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
            // Epic could not be asked. Nothing was cleared, so the words say the
            // sign-in is kept and the check can be tried again.
            SignInProof.UNREACHABLE -> SignInWords.NOT_CHECKED
            // The store never opened. Saying "checking" for ever hides the real fault.
            SignInProof.NO_SIGN_IN -> if (!Session.isReady()) SignInWords.NOT_READY else null
            else -> null
        }

    /** True only when Epic accepted the saved token. */
    val working: Boolean
        get() = proof == SignInProof.WORKING
}

/** The held answer, and the one way to ask again after Epic could not be asked. */
class SessionCheckState(val check: SessionCheck, val retry: () -> Unit) {
    val proof: SignInProof? get() = check.proof
    val sentence: String? get() = check.sentence
    val working: Boolean get() = check.working
}

/**
 * The check state while no sign-in is active.
 *
 * Only a real NO_SIGN_IN (or a REJECTED sign-in that was cleared) is settled
 * signed out. Null means the launch proof is still running, and UNREACHABLE
 * means the sign-in is kept but unproved, so neither may stop the party link.
 */
internal fun signedOutSessionCheck(initialProof: SignInProof?): SessionCheck = when (initialProof) {
    SignInProof.NO_SIGN_IN, SignInProof.REJECTED -> SessionCheck(SignInProof.NO_SIGN_IN)
    SignInProof.UNREACHABLE -> SessionCheck(SignInProof.UNREACHABLE)
    else -> SessionCheck()
}

/** Run the check once each time a sign-in is restored, and hold its answer. */
@Composable
fun rememberSessionCheck(active: Boolean, initialProof: SignInProof? = null): SessionCheckState {
    var check by remember { mutableStateOf(SessionCheck(initialProof)) }
    var attempt by remember { mutableStateOf(0) }
    LaunchedEffect(active, attempt, initialProof) {
        if (!active) {
            check = signedOutSessionCheck(initialProof)
            return@LaunchedEffect
        }
        // The startup check already proved the sign-in: use that proof, do not
        // call Epic a second time.
        if (attempt == 0 && initialProof != null) {
            check = SessionCheck(initialProof)
            return@LaunchedEffect
        }
        check = SessionCheck()
        val proof = withContext(Dispatchers.IO) { Session.proveSignIn() }
        check = SessionCheck(proof)
    }
    return SessionCheckState(check) { attempt += 1 }
}

/**
 * The screen between the launch and a signed-in tab: one sentence, and nothing
 * about the account or the party, because nothing is proved yet.
 */
@Composable
fun SessionCheckScreen(
    sentence: String?,
    onRetry: (() -> Unit)? = null,
    retryLabel: String = "Try the check again",
    retryDescription: String = "Try the Epic sign-in check again"
) {
    val line = sentence ?: "Checking your saved Epic sign-in."
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        if (sentence == null) {
            CircularProgressIndicator(
                modifier = Modifier.semantics {
                    contentDescription = "Checking your saved Epic sign-in."
                }
            )
        }
        Text(
            text = line,
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.semantics {
                heading()
                liveRegion = LiveRegionMode.Assertive
                contentDescription = line
            }
        )
        // Epic could not be asked. The saved sign-in is kept, so asking again is
        // the whole fix, and a sign-in is not needed.
        if (sentence != null && onRetry != null) {
            TextButton(
                onClick = onRetry,
                modifier = Modifier
                    .heightIn(min = 56.dp)
                    .semantics { contentDescription = retryDescription }
            ) {
                Text(retryLabel)
            }
        }
    }
}
