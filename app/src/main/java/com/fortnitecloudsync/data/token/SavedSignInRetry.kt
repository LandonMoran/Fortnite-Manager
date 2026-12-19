package com.fortnitecloudsync.data.token

import kotlinx.coroutines.delay

/**
 * Runs the saved sign-in check again when Epic does not answer.
 *
 * A saved sign-in that cannot be checked is never lost. One timeout is not an
 * answer, so the check is tried a few more times with a short pause before the
 * screen says that Epic could not be reached. An answer from Epic is always
 * final: WORKING opens the app, and REJECTED is cleared by the keeper itself.
 */
internal class SavedSignInRetry(
    private val attempts: Int = ATTEMPTS,
    private val pauseMs: Long = PAUSE_MS,
    private val pause: suspend (Long) -> Unit = { delay(it) }
) {

    /**
     * Run [proveOnce], retrying only when [saved] is true and the answer is
     * UNREACHABLE or null (the outer time limit fired). A real answer is
     * returned at once. The last answer is returned after all attempts fail.
     */
    suspend fun prove(
        saved: Boolean,
        proveOnce: suspend () -> SignInProof?,
        onRetry: (Int, SignInProof?) -> Unit = { _, _ -> }
    ): SignInProof? {
        if (!saved) return proveOnce()
        var last: SignInProof? = null
        for (attempt in 1..attempts) {
            val proof = proveOnce()
            last = proof
            if (proof != null && proof != SignInProof.UNREACHABLE) return proof
            if (attempt < attempts) {
                onRetry(attempt, proof)
                pause(pauseMs)
            }
        }
        return last
    }

    companion object {
        /** One check plus two automatic retries. */
        const val ATTEMPTS = 3

        /** Short wait between attempts, so a dead network does not spin. */
        const val PAUSE_MS = 1_500L
    }
}
