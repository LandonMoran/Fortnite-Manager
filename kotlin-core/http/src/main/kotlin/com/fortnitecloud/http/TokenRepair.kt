package com.fortnitecloud.http

/**
 * The one place that renews a token after a 401 and retries the same call once.
 *
 * A 401 means Epic did not accept the token. The saved sign-in is renewed once,
 * the call is sent once more, and a second 401 is said as one sentence. There is
 * no loop and no second renewal.
 */
object TokenRepair {

    /** Said when the fresh token was refused too. */
    const val REFUSED_AGAIN =
        "Epic refused this again after a fresh sign-in. Wait a moment, then try once more."

    /** The second refusal, with the one sentence for it. */
    class StillRefused : Exception(REFUSED_AGAIN)

    /**
     * [statusOf] reads Epic's answer from one failure, or null when the failure
     * was not an HTTP answer at all. [renew] renews the saved sign-in and answers
     * true when it worked.
     */
    fun <T> once(statusOf: (Throwable) -> Int?, renew: () -> Boolean, call: () -> T): T {
        try {
            return call()
        } catch (first: Throwable) {
            if (statusOf(first) != 401) throw first
            if (!renew()) throw first
            try {
                return call()
            } catch (second: Throwable) {
                if (statusOf(second) == 401) throw StillRefused()
                throw second
            }
        }
    }

    /**
     * The response-shaped repair the party API uses.
     *
     * [call] is given the token to send. The same call is sent once more with the
     * renewed token only when the first answer was 401 and the renewed token is
     * different. [onRenewed] receives the first refused answer so the caller can
     * write its own one-line log with the step and Epic's code. With
     * [throwOnSecondRefusal] false the second 401 is returned to the caller, which
     * says the refusal in its own words.
     */
    fun <T> onceResponse(
        statusOf: (T) -> Int,
        oldToken: String,
        renew: () -> String?,
        call: (String) -> T,
        onRenewed: (T) -> Unit = {},
        throwOnSecondRefusal: Boolean = false,
    ): T {
        val first = call(oldToken)
        if (statusOf(first) != 401) return first
        val fresh = runCatching { renew() }.getOrNull()?.takeIf { it.isNotBlank() }
        if (fresh == null || fresh == oldToken) return first
        onRenewed(first)
        val second = call(fresh)
        if (statusOf(second) == 401 && throwOnSecondRefusal) throw StillRefused()
        return second
    }
}
