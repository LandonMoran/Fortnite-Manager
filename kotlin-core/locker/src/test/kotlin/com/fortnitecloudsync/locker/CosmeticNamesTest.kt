package com.fortnitecloudsync.locker

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A cosmetic is named from the name map committed to the repo, not spelled out
 * from its file name. The old line said `character lethalpoison`, which is not a
 * name, and `Lethal Poison` was a guess at one.
 */
class CosmeticNamesTest {

    @Test
    fun a_known_cosmetic_says_its_real_name() {
        assertEquals("Charlotte-Sensei", LockerName.tidy("AthenaCharacter:Character_LethalPoison"))
        assertEquals("Driver", LockerName.tidy("AthenaPickaxe:Pickaxe_ID_190_GolfClub"))
        assertEquals("Floss", LockerName.tidy("AthenaDance:eid_floss"))
        assertEquals("Switchstep", LockerName.tidy("AthenaDance:eid_breakboy"))
        // A spray in an emote slot uses the AthenaDance prefix in the profile.
        assertEquals("No Sweat, Snowfish", LockerName.tidy("AthenaDance:spray_winterfest2"))
        // Lobby music, auras, sprites, jam tracks and pets each use their own
        // profile prefix, which the generator maps from the catalogue type.
        assertEquals("Fractured Melody", LockerName.tidy("AthenaMusicPack:musicpack_157_radish_nightnight"))
        assertEquals("Bats!", LockerName.tidy("AthenaSparksAura:SparksAura_Bats"))
        assertEquals("Squanchy", LockerName.tidy("CosmeticCompanion:Companion_AboutJury"))
        assertEquals("Butter Barn Hoedown", LockerName.tidy("SparksSong:sid_placeholder_02"))
        assertEquals("Bonesy", LockerName.tidy("AthenaBackpack:PetCarrier_001_Dog"))
    }

    @Test
    fun no_name_ever_carries_a_file_prefix_or_a_number() {
        val lines = listOf(
            LockerName.tidy("AthenaCharacter:Character_LethalPoison"),
            LockerName.tidy("AthenaPickaxe:Pickaxe_ID_190_GolfClub"),
            LockerName.tidy("AthenaDance:eid_floss"),
            LockerName.tidy("AthenaCharacter:unheard_of_skin")
        )
        for (line in lines) {
            assertFalse("a template prefix was read out: $line", line.contains(':'))
            assertFalse("an underscore was read out: $line", line.contains('_'))
            assertFalse("the file name was read out: $line", line.contains("character_", ignoreCase = true))
            assertFalse("the file name was read out: $line", line.contains("pickaxe_id_", ignoreCase = true))
        }
    }

    @Test
    fun an_item_the_name_map_does_not_hold_says_its_name_is_not_known() {
        assertEquals(CosmeticNames.NO_NAME, CosmeticNames.spoken("AthenaCharacter:lethalpoisonx"))
        assertEquals(CosmeticNames.NO_NAME, CosmeticNames.spoken(""))
        assertEquals(
            "The name of this item is not known.",
            CosmeticNames.spoken("AthenaGlider:glider_not_a_real_item")
        )
        assertFalse("an id was read out", CosmeticNames.NO_NAME.contains("lethalpoison"))
    }

    @Test
    fun the_committed_map_holds_the_catalogue_and_a_name_the_caller_read_wins() {
        assertTrue("the name map is empty", CosmeticNames.knownNames > 10_000)
        assertEquals(
            "a name Epic sent",
            LockerName.tidy("AthenaCharacter:Character_LethalPoison", "a name Epic sent")
        )
        // Upper case and lower case ids find the same line.
        assertEquals(
            LockerName.tidy("AthenaCharacter:Character_LethalPoison"),
            LockerName.tidy("athenacharacter:character_lethalpoison")
        )
    }

    @Test
    fun the_default_contrail_says_none_not_not_known() {
        val name = LockerName.tidy("AthenaSkyDiveContrail:DefaultContrail")
        assertEquals("None", name)
        assertTrue("default contrail was not known", name != CosmeticNames.NO_NAME)
    }

    @Test
    fun an_empty_slot_still_says_nothing_rather_than_a_name() {
        assertEquals("nothing", LockerName.tidy(""))
        assertTrue(CosmeticNames.NO_NAME.contains("not known"))
    }
}
