package com.fortnitecloudsync.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Audit 19: the shop owned read must not treat a partial locker as complete. */
class Audit19CoreShopTest {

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
    fun the_shop_owned_read_uses_read_and_treats_a_partial_locker_as_failed() {
        val shop = source("ui/ShopViewModel.kt")
        val readOwned = shop.substringAfter("private fun readOwned(account: String)")
            .substringBefore("private fun ownedReadFailed")

        assertTrue("the owned read still calls all() and discards stoppedEarly",
            readOwned.contains(").read()"))
        assertFalse("the owned read still calls all()", readOwned.contains(").all()"))
        assertTrue("the owned read does not check stoppedEarly",
            readOwned.contains("if (catalogRead.stoppedEarly)"))
        assertTrue("the partial read does not speak the partial notice",
            readOwned.contains("ownedReadFailed(catalogRead.notice)"))
        assertTrue("the partial read still marks ownership complete",
            readOwned.indexOf("if (catalogRead.stoppedEarly)") < readOwned.indexOf("ownedRead = true"))
        assertTrue("the partial read does not stop before marking ownership",
            readOwned.substringAfter("if (catalogRead.stoppedEarly)").substringBefore("ownedRead = true")
                .contains("return@launchTracked"))
    }
}
