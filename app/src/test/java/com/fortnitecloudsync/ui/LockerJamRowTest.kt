package com.fortnitecloudsync.ui

import com.fortnitecloudsync.locker.LockerGroup
import com.fortnitecloudsync.locker.LockerSlots
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Jam tracks and lobby music are two rows in the Locker tab, and both show what
 * is worn, like any other slot.
 */
class LockerJamRowTest {

    private val emptyGroup = LockerGroup.EMPTY

    @Test
    fun the_jam_and_lobby_music_rows_come_last() {
        val rows = lockerSlotLines(emptyGroup)
        assertEquals(LockerSlots.all.size + LockerSlots.readOnly.size, rows.size)
        assertEquals(listOf("jam", "music"), rows.takeLast(2).map { it.key })
        assertEquals(listOf("Jam Tracks", "Lobby Music"), rows.takeLast(2).map { it.label })
        assertEquals(listOf("nothing equipped", "nothing equipped"), rows.takeLast(2).map { it.equipped })
    }

    @Test
    fun every_slot_row_is_unchanged() {
        val rows = lockerSlotLines(emptyGroup)
        assertEquals(
            LockerSlots.all.map { it.key },
            rows.take(LockerSlots.all.size).map { it.key }
        )
        assertTrue(rows.all { it.equipped == "nothing equipped" })
    }
}
