package com.fortnitecloudsync.data

import org.junit.Assert.assertEquals
import org.junit.Test

/** Where the presence token is refused, the screen says so plainly. */
class PresenceTokenRefusedWordsTest {

    @Test
    fun a_401_names_the_refused_presence_token_not_only_the_number() {
        assertEquals(
            "Epic refused the presence token with HTTP 401. Sign in again to read your match.",
            PresenceWords.failed("401")
        )
    }

    @Test
    fun a_403_names_the_refused_presence_token_not_only_the_number() {
        assertEquals(
            "Epic refused the presence token with HTTP 403. Sign in again to read your match.",
            PresenceWords.failed("403")
        )
    }
}
