package com.fortnitecloudsync.ui

import app.cash.turbine.test
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The two test-only libraries answer the way the tests expect, so a later test
 * can rely on them instead of hand-built stand-ins.
 */
class TestToolingTest {

    /** One small seam, made here so the test needs nothing from the app. */
    private interface Counter {
        fun next(): Int
    }

    @Test
    fun turbine_reads_a_flow_in_the_order_it_was_sent() = runBlocking {
        flowOf(1, 2, 3).test {
            assertEquals(1, awaitItem())
            assertEquals(2, awaitItem())
            assertEquals(3, awaitItem())
            awaitComplete()
        }
    }

    @Test
    fun mockk_answers_the_stub_and_records_the_call() {
        val counter = mockk<Counter>()
        every { counter.next() } returns 7
        assertEquals(7, counter.next())
        verify(exactly = 1) { counter.next() }
    }
}
