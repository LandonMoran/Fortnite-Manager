package com.fortnitecloudsync.data.token

/**
 * The app's door to the shared token repair in `kotlin-core/http`.
 *
 * The repair itself lives in one place, `com.fortnitecloud.http.TokenRepair`,
 * so the party API and the app renew a refused token the same way. This wrapper
 * keeps the app's existing names (`REFUSED_AGAIN`, `StillRefused`) for callers
 * and tests.
 */
object TokenRepair {

    /** Said when the fresh token was refused too. He can act on this. */
    const val REFUSED_AGAIN = com.fortnitecloud.http.TokenRepair.REFUSED_AGAIN

    /** The second refusal, with the one sentence for it. */
    class StillRefused : Exception(REFUSED_AGAIN)

    /**
     * [statusOf] reads Epic's answer from one failure, or null when the failure
     * was not an HTTP answer at all. [renew] renews the saved sign-in and answers
     * true when it worked.
     */
    fun <T> once(statusOf: (Throwable) -> Int?, renew: () -> Boolean, call: () -> T): T =
        try {
            com.fortnitecloud.http.TokenRepair.once(statusOf, renew, call)
        } catch (_: com.fortnitecloud.http.TokenRepair.StillRefused) {
            throw StillRefused()
        }
}
