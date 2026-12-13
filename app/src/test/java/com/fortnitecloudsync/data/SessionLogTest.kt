package com.fortnitecloudsync.data

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The Log screen: every line this session, and one Copy that gives all of them. */
class SessionLogTest {

    @After
    fun clean() {
        SessionLog.clear()
    }

    @Test
    fun aLineIsPlainWordsFirstThenTheDetail() {
        SessionLog.add("The party did not answer", "reading your party, HTTP 401, errors.com.epicgames.common.authorization")

        val line = SessionLog.all().single()
        assertTrue("plain words come first: $line", line.contains("The party did not answer (reading your party"))
        assertTrue(line.contains("HTTP 401"))
    }

    @Test
    fun theCopyGivesEveryLineInOrder() {
        SessionLog.add("One")
        SessionLog.add("Two")
        SessionLog.add("Three")

        val copy = SessionLog.text()
        val rows = copy.lines()
        assertEquals(3, rows.size)
        assertTrue(rows[0].endsWith("One"))
        assertTrue(rows[1].endsWith("Two"))
        assertTrue(rows[2].endsWith("Three"))
    }

    @Test
    fun aBlankLineIsNotKept() {
        SessionLog.add("   ")
        SessionLog.add("", "")
        assertTrue(SessionLog.all().isEmpty())
    }

    @Test
    fun theLogStopsAtItsLimit() {
        repeat(SessionLog.MAX_LINES + 5) { index -> SessionLog.add("Line $index") }
        assertEquals(SessionLog.MAX_LINES, SessionLog.all().size)
        assertFalse("the oldest line is dropped", SessionLog.all().first().endsWith("Line 0"))
        assertTrue(SessionLog.all().last().endsWith("Line ${SessionLog.MAX_LINES + 4}"))
    }
}
