package com.fortnitecloudsync.service

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Audit 19: a restarted START_STICKY service configures the saved session itself. */
class Audit19SocialServiceTest {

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
    fun the_service_configures_the_session_in_on_create() {
        val service = source("service/PartyLinkService.kt")
        val onCreate = service
            .substringAfter("override fun onCreate()")
            .substringBefore("override fun onStartCommand")
        assertTrue(
            "onCreate does not configure the session, so a restarted service sees no sign-in",
            onCreate.contains("Session.configure(applicationContext)")
        )
    }
}
