package com.fortnitecloudsync.ui

import com.fortnitecloudsync.locker.LockerGroup
import com.fortnitecloudsync.locker.LockerSlots
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The jam track row in the Locker tab.
 *
 * Jam tracks have no slot in the loadout group the app writes, so the row must say
 * what it is instead of claiming nothing is equipped, and it must come after the
 * nine slot rows.
 */
class LockerJamRowTest {

    private val emptyGroup = LockerGroup.EMPTY

    @Test
    fun the_jam_row_comes_last_and_says_it_is_a_list_only() {
        val rows = lockerSlotLines(emptyGroup)
        assertEquals(LockerSlots.all.size + LockerSlots.readOnly.size, rows.size)
        val last = rows.last()
        assertEquals("jam", last.key)
        assertEquals("Jam Tracks", last.label)
        assertEquals(LOCKER_LIST_ONLY, last.equipped)
    }

    @Test
    fun the_nine_slot_rows_are_unchanged() {
        val rows = lockerSlotLines(emptyGroup)
        assertEquals(
            LockerSlots.all.map { it.key },
            rows.take(LockerSlots.all.size).map { it.key }
        )
        assertTrue(rows.take(LockerSlots.all.size).all { it.equipped == "nothing equipped" })
        assertTrue(rows.none { it.key == "jam" && it.equipped == "nothing equipped" })
    }
}
