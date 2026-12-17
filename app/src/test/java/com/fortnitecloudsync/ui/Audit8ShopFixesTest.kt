package com.fortnitecloudsync.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Regression checks for the audit-8 Item shop findings. */
class Audit8ShopFixesTest {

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
    fun a_purchase_or_refund_confirmation_is_not_replaced_by_the_balance_line() {
        val shop = source("ui/ShopViewModel.kt")
        val showHistory = shop.substringAfter("private fun showHistory()").substringBefore("// One entry")
        assertTrue(
            "the balance still speaks over a confirmation",
            showHistory.contains("changed && !skipBalance")
        )
        assertTrue(
            "a buy confirmation does not protect the notice slot before speaking",
            shop.contains("skipBalanceSpeech = true\n                    speak(result.sentence)")
        )
        assertTrue(
            "a refund suppresses the balance before showHistory and speaking",
            shop.contains(
                "skipBalanceSpeech = true\n                    showHistory()\n                    speak(purchase.refundedSentence)"
            )
        )
    }

    @Test
    fun an_older_history_reply_cannot_overwrite_a_newer_one() {
        val shop = source("ui/ShopViewModel.kt")
        val readHistory = shop.substringAfter("private fun readHistory(account: String)").substringBefore("private fun historyFailed")
        assertTrue("history reads have no request token", shop.contains("private var historyRequest = 0L"))
        assertTrue("the new read does not replace the old one", readHistory.contains("val request = ++historyRequest"))
        assertTrue(
            "an older history reply is not dropped",
            readHistory.contains("if (gen != generation || request != historyRequest) return@launchTracked")
        )
        assertTrue(
            "a buy can run during a history read",
            shop.contains("fun buy() {\n        if (_state.value.buying || _state.value.refundingBusy || _state.value.purchasesBusy) return")
        )
        assertTrue(
            "confirmBuy can run during a history read",
            shop.contains("fun confirmBuy() {\n        if (_state.value.buying || _state.value.refundingBusy || _state.value.purchasesBusy) return")
        )
        assertTrue(
            "askRefund can run during a history read",
            shop.contains("fun askRefund(purchaseId: String) {\n        if (_state.value.buying || _state.value.refundingBusy || _state.value.purchasesBusy) return")
        )
        assertTrue(
            "confirmRefund can run during a history read",
            shop.contains("fun confirmRefund() {\n        if (_state.value.refundingBusy || _state.value.buying || _state.value.purchasesBusy) return")
        )
    }

    @Test
    fun an_unreadable_owned_page_is_a_failed_read_not_an_empty_owner() {
        val shop = source("ui/ShopViewModel.kt")
        val readOwned = shop.substringAfter("private fun readOwned(account: String)").substringBefore("private fun ownedReadFailed")
        assertTrue("a LockerException is not caught", readOwned.contains("catch (e: LockerException)"))
        assertTrue("the failed read is not spoken", readOwned.contains("ownedReadFailed(e.speakable)"))
        assertTrue(
            "a generic failure is also spoken",
            readOwned.contains("catch (e: Exception)") && readOwned.contains("ownedReadFailed(null)")
        )
    }

    @Test
    fun buy_and_refund_wait_while_history_is_reading() {
        val screen = source("ui/ShopScreen.kt")
        assertTrue(
            "the buy button ignores a history read",
            screen.contains("!state.buying && !state.refundingBusy && !state.purchasesBusy")
        )
        assertTrue(
            "the refund dialog ignores a history read",
            screen.contains("enabled = !state.buying && !state.refundingBusy && !state.purchasesBusy")
        )
        assertFalse(
            "the old refund dialog enable line is still present",
            screen.contains("enabled = !state.buying && !state.refundingBusy\n")
        )
    }
}
