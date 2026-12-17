package com.fortnitecloudsync.ui

import com.fortnitecloudsync.locker.CatalogRead
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Regression checks for Audit 10 Locker and Web login findings. */
class Audit10LockerWebTest {

    private fun source(path: String): String {
        val candidates = listOf(
            File("src/main/java/com/fortnitecloudsync/$path"),
            File("app/src/main/java/com/fortnitecloudsync/$path"),
            File(path),
            File("../$path")
        )
        val file = candidates.firstOrNull { it.isFile }
        assertTrue("$path was not found", file != null)
        return file!!.readText()
    }

    @Test
    fun a_partial_page_with_an_http_error_says_the_real_failure_not_no_answer() {
        val read = CatalogRead(
            items = emptyList(),
            stoppedEarly = false,
            failedStatus = 500,
            pageUnreadable = false,
            failureSentence = "The locker service had a problem with reading what you own. Try again in a moment."
        )

        val notice = read.notice
        assertTrue("the service sentence was lost: $notice", notice.contains("locker service had a problem"))
        assertTrue("the list was not called short: $notice", notice.endsWith("Your locker list may be short."))
        assertFalse("a real HTTP error was called no answer: $notice", notice.contains("Epic did not answer"))
    }

    @Test
    fun a_partial_page_with_no_answer_keeps_the_no_answer_sentence() {
        val read = CatalogRead(emptyList(), false, failedStatus = 0)

        assertEquals(CatalogRead.PAGE_FAILED, read.notice)
    }

    @Test
    fun a_partial_page_with_a_status_and_no_sentence_uses_the_status() {
        val read = CatalogRead(emptyList(), false, failedStatus = 503)

        val notice = read.notice
        assertTrue("the HTTP status was lost: $notice", notice.contains("503"))
        assertFalse("a real HTTP error was called no answer: $notice", notice.contains("Epic did not answer"))
    }

    @Test
    fun the_item_read_drops_its_result_when_a_write_starts() {
        val vm = source("ui/LockerViewModel.kt")
        assertTrue("item reads can start during a write", vm.contains("if (_state.value.itemsBusy || _state.value.writeBusy) return"))
        assertTrue("the item read has no write epoch", vm.contains("val writeAtStart = writeEpoch"))
        assertTrue("a late item read is not dropped", vm.contains("fun stale(): Boolean = gen != generation || writeAtStart != writeEpoch"))
        assertTrue("a stale cache write is not dropped", vm.contains("if (gen != generation || epoch != writeEpoch) return@launch"))
    }

    @Test
    fun the_catalog_read_keeps_the_service_failure_sentence() {
        val api = source("kotlin-core/locker/src/main/kotlin/com/fortnitecloudsync/locker/LockerApi.kt")
        assertTrue("the failed page lost the service sentence", api.contains("failedSentence = e.speakable.takeIf { it.isNotBlank() }"))
        assertTrue("the failed sentence is not carried in CatalogRead", api.contains("val failureSentence: String? = null"))
    }
}
