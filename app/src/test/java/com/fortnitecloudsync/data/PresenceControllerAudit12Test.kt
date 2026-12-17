package com.fortnitecloudsync.data

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class PresenceControllerAudit12Test {

    private val source: String
        get() {
            val candidates = listOf(
                File("src/main/java/com/fortnitecloudsync/data/PresenceController.kt"),
                File("app/src/main/java/com/fortnitecloudsync/data/PresenceController.kt")
            )
            return candidates.first { it.isFile }.readText()
        }

    @Test
    fun reset_and_state_writes_share_one_lock() {
        assertTrue("the state lock is missing", source.contains("private val stateLock = Any()"))
        val reset = source.substringAfter("fun reset()").substringBefore("fun refresh()")
        assertTrue("reset does not take the state lock", reset.contains("synchronized(stateLock)"))
        assertTrue("reset does not bump the generation under the lock", reset.contains("generation.incrementAndGet()"))
        val read = source.substringAfter("private fun readNow()")
        assertTrue("readNow does not take the state lock", read.contains("synchronized(stateLock)"))
        assertTrue("the countdown is mutated outside the state lock", read.contains("val line = countdown.onReading(result.record, now)"))
        val beforeCountdown = read.substringBefore("val line = countdown.onReading(result.record, now)")
        assertTrue(
            "the countdown mutation is not inside the state lock",
            beforeCountdown.lastIndexOf("synchronized(stateLock)") > beforeCountdown.lastIndexOf("val result = reader.read()")
        )
    }
}
