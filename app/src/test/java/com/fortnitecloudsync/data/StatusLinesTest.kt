package com.fortnitecloudsync.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Two writers must not lose a status line. Before the fix each writer read the
 * list, added its line and wrote the list back, so the slower writer put its copy
 * over the faster one and a line was lost.
 */
class StatusLinesTest {

    @Test
    fun eight_writers_keep_every_line() {
        val holders = arrayOfNulls<MutableList<String>>(1)
        holders[0] = ArrayList()
        val pool = Executors.newFixedThreadPool(8)
        val start = CountDownLatch(1)
        val done = CountDownLatch(8)
        for (writer in 0 until 8) {
            pool.execute {
                start.await()
                for (n in 0 until 50) {
                    StatusLines.appendTo(
                        read = { synchronized(holders) { holders[0]!!.toList() } },
                        write = { lines -> synchronized(holders) { holders[0] = lines.toMutableList() } },
                        entry = "writer $writer line $n",
                        // Big enough for every line, so the count proves nothing was lost.
                        cap = 400
                    )
                }
                done.countDown()
            }
        }
        start.countDown()
        assertTrue("the writers did not finish", done.await(20, TimeUnit.SECONDS))
        pool.shutdownNow()

        val kept = synchronized(holders) { holders[0]!!.toList() }
        assertEquals(400, kept.size)
        assertEquals("no line may be said twice", kept.size, kept.toSet().size)
    }

    @Test
    fun the_oldest_line_goes_when_the_list_is_full() {
        var lines = listOf("first", "second")
        lines = StatusLines.append(lines, "third", cap = 2)
        assertEquals(listOf("second", "third"), lines)
        assertEquals(2, lines.size)
    }

    @Test
    fun one_line_is_added_at_the_end() {
        val lines = StatusLines.append(listOf("one"), "two")
        assertEquals(listOf("one", "two"), lines)
    }
}
