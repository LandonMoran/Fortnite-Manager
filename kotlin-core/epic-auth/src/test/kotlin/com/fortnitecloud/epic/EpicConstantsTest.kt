package com.fortnitecloud.epic

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class EpicConstantsTest {
    @Test
    fun `timeouts and limits are the Python ones`() {
        assertEquals(5_000, RawHttpClient.CONNECT_TIMEOUT_MS)
        assertEquals(10_000, RawHttpClient.READ_TIMEOUT_MS)
        assertEquals(30, RawHttpClient.MAX_REDIRECTS)
    }

    @Test
    fun `the recorded Python user agent is the one requests sends`() {
        assertEquals("python-requests/2.34.2", PYTHON_REQUESTS_USER_AGENT)
    }
}
