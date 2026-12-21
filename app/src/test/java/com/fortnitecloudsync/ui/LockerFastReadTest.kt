package com.fortnitecloudsync.ui

import com.fortnitecloudsync.data.LockerPresetLine
import com.fortnitecloudsync.data.LockerSlotLine
import com.fortnitecloudsync.locker.CosmeticItem
import com.fortnitecloudsync.locker.CatalogRead
import com.fortnitecloudsync.locker.LockerSlots
import com.fortnitecloudsync.locker.ProfileItem
import com.fortnitecloudsync.locker.ProfileVariant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * The Locker's fast read, its names and its tap.
 *
 * His locker is 3,729 items and 196 skins. These tests check the parts that used
 * to be wrong: a row with no name, a page that threw the list away, a tap that did
 * nothing, and a cache that was not there.
 */
class LockerFastReadTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val skin = LockerSlots.byKey("skin")!!

    private fun item(id: String) = CosmeticItem(id, emptyList())

    private val lethalPoison = ProfileItem(
        templateId = "AthenaCharacter:Character_LethalPoison",
        itemId = "guid-one",
        archived = false,
        variants = listOf(ProfileVariant("Material", "A", listOf("A", "B")))
    )

    @Test
    fun an_item_the_catalogue_missed_is_still_one_row_with_its_real_name() {
        // The catalogue holds one skin. The profile holds that skin and one more.
        val rows = lockerItemLines(
            skin,
            listOf(item("AthenaCharacter:Character_LethalPoison")),
            mapOf(
                "guid-one" to lethalPoison,
                "guid-two" to ProfileItem("AthenaCharacter:Character_Skye", "guid-two", false, emptyList())
            ),
            ""
        )

        assertEquals("the profile list was not joined in", 2, rows.size)
        assertTrue("a row had no name", rows.all { it.name.isNotBlank() })
        assertEquals("Charlotte-Sensei", rows.first { it.templateId.contains("LethalPoison") }.name)
        // The skin the catalogue holds carries its real name, not a file name.
        assertFalse("a file name was read out", rows.any { it.name.contains("Character_") })
    }

    @Test
    fun the_owned_ids_union_the_catalogue_profile_and_cache_without_repeats() {
        val ids = lockerOwnedIds(
            listOf(item("AthenaCharacter:Character_A")),
            mapOf("guid-b" to ProfileItem("AthenaCharacter:Character_B", "guid-b", false, emptyList())),
            listOf("AthenaCharacter:Character_A", "AthenaCharacter:Character_C")
        )

        assertEquals(
            listOf(
                "AthenaCharacter:Character_A",
                "AthenaCharacter:Character_B",
                "AthenaCharacter:Character_C"
            ),
            ids
        )
    }

    @Test
    fun every_row_from_the_cached_ids_has_a_name_and_no_row_is_blank() {
        val rows = lockerItemLinesFromIds(
            skin,
            listOf(
                "AthenaCharacter:Character_LethalPoison",
                "AthenaCharacter:Character_Skye",
                "AthenaCharacter:"
            ),
            null,
            ""
        )

        assertEquals(3, rows.size)
        assertTrue("a row had a blank name", rows.all { it.name.isNotBlank() })
        assertEquals("Charlotte-Sensei", rows.first { it.templateId.contains("LethalPoison") }.name)
        assertEquals("an unnamed item", rows.first { it.templateId == "AthenaCharacter:" }.name)
    }

    @Test
    fun a_search_matches_the_name_and_not_the_file_name() {
        val ids = listOf("AthenaCharacter:Character_LethalPoison", "AthenaCharacter:Character_Skye")

        assertEquals(1, lockerItemLinesFromIds(skin, ids, null, "charlotte").size)
        assertEquals("a file name matched a search", 0, lockerItemLinesFromIds(skin, ids, null, "lethalpoison").size)
    }

    @Test
    fun the_tap_says_the_name_and_opens_the_styles_when_it_has_some() {
        val tap = itemTap("AthenaCharacter:Character_LethalPoison", lethalPoison)

        assertTrue("the tap did not say the name", tap.sentence.startsWith("Charlotte-Sensei."))
        assertTrue("the tap did not say the style", tap.sentence.contains("It has styles."))
        assertTrue("the tap did not open the styles", tap.openStyles)
    }

    @Test
    fun the_tap_on_an_item_with_no_styles_says_so_and_opens_nothing() {
        val plain = ProfileItem("AthenaCharacter:Character_Skye", "guid-two", false, emptyList())

        val tap = itemTap("AthenaCharacter:Character_Skye", plain)

        assertTrue(tap.sentence.contains("It has no styles."))
        assertFalse(tap.openStyles)
    }

    @Test
    fun the_loaded_count_comes_from_the_real_number() {
        assertEquals("3,729 items are in your locker.", LockerWords.itemsLoaded(3729))
        assertEquals("1 item is in your locker.", LockerWords.itemsLoaded(1))
        assertEquals("No item is in your locker.", LockerWords.itemsLoaded(0))
    }

    @Test
    fun a_failed_read_says_the_status_in_words_and_a_lost_link_says_no_status() {
        assertEquals(
            "Epic answered 500 when I read your items.",
            LockerWords.readFailed(500, "your items")
        )
        assertEquals(
            "Epic did not answer when I read your items.",
            LockerWords.readFailed(0, "your items")
        )
    }

    @Test
    fun the_short_list_sentence_is_the_one_he_hears() {
        assertEquals(
            "Epic did not answer. Your locker list may be short.",
            LockerWords.PAGE_FAILED
        )
        assertEquals(CatalogRead.PAGE_FAILED, LockerWords.PAGE_FAILED)
    }

    @Test
    fun the_cache_keeps_the_slots_the_presets_and_the_ids_for_one_account() {
        val cache = LockerCache(folder.newFolder("files"))
        val value = CachedLocker(
            slots = listOf(LockerSlotLine("skin", "Skin", "Charlotte-Sensei")),
            presets = listOf(LockerPresetLine(0, "Main", "preset-0-0", "Character")),
            itemIds = listOf("AthenaCharacter:Character_LethalPoison", "AthenaCharacter:Character_Skye")
        )

        cache.write("0123456789abcdef0123456789abcdef", value)
        val read = cache.read("0123456789abcdef0123456789abcdef")

        assertEquals(value, read)
        assertNull("a second account saw the first one's cache", cache.read("0123456789abcdef"))
        assertNull("a blank account has no cache", cache.read(""))
    }

    @Test
    fun a_cache_that_was_never_written_is_not_a_cache() {
        val cache = LockerCache(File(folder.newFolder("empty"), "missing"))

        assertNull(cache.read("0123456789abcdef0123456789abcdef"))
    }
}
