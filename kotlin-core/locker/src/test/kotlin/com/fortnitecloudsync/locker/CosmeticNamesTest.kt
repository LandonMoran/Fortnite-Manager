package com.fortnitecloudsync.locker

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A cosmetic is named, not spelled out from its file name. The old line said
 * `character lethalpoison` and `190 golfclub`, which are not names.
 */
class CosmeticNamesTest {

    @Test
    fun a_known_cosmetic_says_its_real_name() {
        assertEquals("Lethal Poison", LockerName.tidy("AthenaCharacter:character_lethalpoison"))
        assertEquals("Golf Club", LockerName.tidy("AthenaPickaxe:pickaxe_id_190_golfclub"))
        assertEquals("Floss", LockerName.tidy("AthenaDance:eid_floss"))
    }

    @Test
    fun no_name_ever_carries_a_file_prefix_or_a_number() {
        val lines = listOf(
            LockerName.tidy("AthenaCharacter:character_lethalpoison"),
            LockerName.tidy("AthenaPickaxe:pickaxe_id_190_golfclub"),
            LockerName.tidy("AthenaBackpack:backpack_banana"),
            LockerName.tidy("AthenaCharacter:unheard_of_skin")
        )
        for (line in lines) {
            assertFalse("a file name was read out: $line", line.contains(':'))
            assertFalse("an underscore was read out: $line", line.contains('_'))
            assertFalse("a leading number was read out: $line", line.firstOrNull()?.isDigit() == true)
        }
    }

    @Test
    fun an_unknown_single_blob_says_the_app_has_no_name_for_it() {
        // `lethalpoison` is one word of a file name, not a name. Reading it out is
        // the fault; saying the app has no name is true.
        assertEquals(CosmeticNames.NO_NAME, CosmeticNames.spoken("AthenaCharacter:lethalpoisonx"))
        assertEquals(CosmeticNames.NO_NAME, CosmeticNames.spoken(""))
    }

    @Test
    fun an_empty_slot_still_says_nothing_rather_than_a_name() {
        assertEquals("nothing", LockerName.tidy(""))
        assertTrue(CosmeticNames.NO_NAME.contains("no name"))
    }
}
