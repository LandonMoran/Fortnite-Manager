package com.fortnitecloudsync.data.token

/**
 * The one repair path for a refused token.
 *
 * A 401 means Epic did not accept the token, not that the app is broken. The
 * saved sign-in is renewed once, the same call is sent once more, and a second
 * 401 becomes one plain sentence. There is no loop and no second renewal: after
 * the repair, a refusal is said, never hidden behind an empty list.
 *
 * Every caller that can meet a 401 passes its own status reader and the same
 * renewal, so party, discovery, presence and cloud all repair the same way.
 */
object TokenRepair {

    /** Said when the fresh token was refused too. He can act on this. */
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
}
