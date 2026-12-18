package com.fortnitecloudsync.ui

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** A sign-out or cancelled sign-in must not keep the previous account's Epic browser session. */
class Audit23WebLoginTest {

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
    fun sign_in_clears_cookies_and_web_storage_on_leave_and_dispose() {
        val screen = source("ui/WebLoginScreen.kt")
        assertTrue(
            "cookies are not cleared",
            screen.contains("removeAllCookies")
        )
        assertTrue(
            "web storage is not cleared",
            screen.contains("WebStorage.getInstance().deleteAllData()")
        )
        val leave = screen.substringAfter("fun leave()").substringBefore("BackHandler")
        assertTrue(
            "leaving sign-in does not clear the browser data",
            leave.contains("clearLoginBrowserData()")
        )
        val dispose = screen.substringAfter("DisposableEffect(Unit)").substringBefore("Scaffold(")
        assertTrue(
            "disposing the login screen does not clear the browser data",
            dispose.contains("clearLoginBrowserData()")
        )
    }
}
