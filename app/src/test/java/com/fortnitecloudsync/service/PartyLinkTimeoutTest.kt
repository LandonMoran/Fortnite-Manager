package com.fortnitecloudsync.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Android 15's dataSync time limit has a handler with one spoken line. */
class PartyLinkTimeoutTest {

    private fun source(path: String): String {
        val candidates = listOf(
            File("src/main/java/com/fortnitecloudsync/$path"),
            File("app/src/main/java/com/fortnitecloudsync/$path")
        )
        val file = candidates.firstOrNull { it.isFile }
        assertTrue("$path was not found", file != null)
        return file!!.readText()
    }

    @Test
    fun the_service_overrides_androids_timeout_handler() {
        val twoArg = PartyLinkService::class.java.getMethod(
            "onTimeout",
            Int::class.javaPrimitiveType,
            Int::class.javaPrimitiveType
        )
        assertNotNull(twoArg)
        val service = source("service/PartyLinkService.kt")
        val handler = service.substringAfter("override fun onTimeout(startId: Int, fgsType: Int)")
        assertTrue("the handler must use the one line", handler.contains("LinkNotice.TIMEOUT"))
        assertTrue("the handler must stop the service cleanly", handler.contains("stopAndClear()"))
    }

    @Test
    fun the_timeout_line_is_one_plain_spoken_line() {
        assertEquals(
            "Android stopped the party link after its time limit. Open the app to start it again.",
            LinkNotice.TIMEOUT
        )
        assertFalse(LinkNotice.TIMEOUT.contains("\n"))
        assertTrue(LinkNotice.TIMEOUT.endsWith("."))
    }
}
