package com.fortnitecloudsync.ui

import com.fortnitecloudsync.locker.LockerGroup
import com.fortnitecloudsync.locker.LockerSlots
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The jam track row in the Locker tab. A jam track is worn as lobby music, so the
 * row shows the equipped track, or says nothing is equipped, like any other slot.
 */
class LockerJamRowTest {

    private val emptyGroup = LockerGroup.EMPTY

    @Test
    fun the_jam_row_comes_last_and_shows_the_equipped_track() {
        val rows = lockerSlotLines(emptyGroup)
        assertEquals(LockerSlots.all.size + LockerSlots.readOnly.size, rows.size)
        val last = rows.last()
        assertEquals("jam", last.key)
        assertEquals("Jam Tracks", last.label)
        assertEquals("nothing equipped", last.equipped)
    }

    @Test
    fun the_slot_rows_are_unchanged() {
        val rows = lockerSlotLines(emptyGroup)
        assertEquals(
            LockerSlots.all.map { it.key },
            rows.take(LockerSlots.all.size).map { it.key }
        )
        assertTrue(rows.all { it.equipped == "nothing equipped" })
    }
}
