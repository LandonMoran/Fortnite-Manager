package com.fortnitecloudsync.ui

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** A rotation during Epic's in-app sign-in must keep the WebView page and its login URL. */
class WebLoginRotationTest {

    private fun repoFile(path: String): String {
        val candidates = listOf(File(path), File("../$path"))
        val file = candidates.firstOrNull { it.isFile }
        assertTrue("$path was not found", file != null)
        return file!!.readText()
    }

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
    fun rotation_is_handled_by_the_activity_without_recreation() {
        val manifest = repoFile("app/src/main/AndroidManifest.xml")
        val config = Regex("""android:configChanges="([^"]+)"""").find(manifest)
            ?.groupValues?.get(1).orEmpty()
        assertTrue("orientation must not recreate the activity: $config", config.contains("orientation"))
        assertTrue("screenSize must not recreate the activity: $config", config.contains("screenSize"))
    }

    @Test
    fun every_listed_configuration_change_keeps_the_sign_in_page_alive() {
        val manifest = repoFile("app/src/main/AndroidManifest.xml")
        val config = Regex("""android:configChanges="([^"]+)"""").find(manifest)
            ?.groupValues?.get(1).orEmpty()
            .split('|')
            .toSet()
        val required = listOf(
            "mcc", "mnc", "locale", "layoutDirection", "fontScale", "keyboard",
            "keyboardHidden", "navigation", "orientation", "screenLayout",
            "screenSize", "smallestScreenSize", "uiMode", "density",
            "touchscreen", "colorMode", "grammaticalGender"
        )
        for (change in required) {
            assertTrue("$change must not recreate the WebView sign-in: $config", change in config)
        }
    }

    @Test
    fun the_login_url_and_code_state_survive_recreation() {
        val screen = source("ui/WebLoginScreen.kt")
        assertTrue("the login URL must be saved", screen.contains("var loginUrl by rememberSaveable"))
        assertTrue("captured must not survive process death", screen.contains("var captured by remember { mutableStateOf(false) }"))
        assertTrue("finishing must not survive process death", screen.contains("var finishing by remember { mutableStateOf(false) }"))
        assertTrue("the started URL must be reloaded, not restarted", screen.contains("if (loginUrl.isNotBlank())"))
    }
}
