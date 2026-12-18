package com.fortnitecloudsync.ui

import com.fortnitecloudsync.locker.LockerGroup
import com.fortnitecloudsync.locker.LockerSlots
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * A randomized (shuffle) slot is shown and spoken as randomized, not as
 * "nothing equipped" or an unknown item name. Normal slots keep their words.
 */
class LockerRandomSlotTest {

    private fun group(schema: String, slotJson: String, shuffle: String = "DISABLED"): LockerGroup =
        LockerGroup.parse("""{"loadouts":{"$schema":{"loadoutSlots":[$slotJson],"shuffleType":"$shuffle"}}}""")

    private fun slot(template: String, item: String, extra: String = ""): String =
        """{"slotTemplate":"$template","equippedItemId":"$item","itemCustomizations":[]$extra}"""

    @Test
    fun the_lobby_music_row_says_randomized_for_a_random_id() {
        val group = group(
            LockerSlots.PLATFORM_SCHEMA,
            slot("LoadoutSlot_LobbyMusic", "AthenaMusicPack:musicpack_random")
        )
        val row = lockerSlotLines(group).first { it.key == "music" }
        assertEquals("Randomized", row.equipped)
        assertEquals("Randomized", lockerEquippedName(group, LockerSlots.lobbyMusic, 0))
    }

    @Test
    fun the_lobby_music_row_says_randomized_when_shuffle_is_on_with_a_real_item_underneath() {
        val group = group(
            LockerSlots.PLATFORM_SCHEMA,
            slot("LoadoutSlot_LobbyMusic", "AthenaMusicPack:musicpack_001"),
            "RANDOM"
        )
        val row = lockerSlotLines(group).first { it.key == "music" }
        assertEquals("Randomized", row.equipped)
        assertEquals("Randomized", lockerEquippedName(group, LockerSlots.lobbyMusic, 0))
    }

    @Test
    fun a_random_flag_on_a_real_item_says_randomized() {
        val group = group(
            LockerSlots.PLATFORM_SCHEMA,
            slot("LoadoutSlot_LobbyMusic", "AthenaMusicPack:musicpack_001", ",\"isRandom\":true")
        )
        assertEquals("Randomized", lockerEquippedName(group, LockerSlots.lobbyMusic, 0))
    }

    @Test
    fun a_random_jam_row_is_said_as_randomized_and_counts_as_set() {
        val slots = (0..7).joinToString(",") { i ->
            if (i == 0) {
                """{"slotTemplate":"LoadoutSlot_JamSong0","equippedItemId":"SparksSong:sid_one","itemCustomizations":[],"isRandom":true}"""
            } else {
                """{"slotTemplate":"LoadoutSlot_JamSong$i","equippedItemId":"","itemCustomizations":[]}"""
            }
        }
        val group = LockerGroup.parse(
            """{"loadouts":{"${LockerSlots.JAM_SCHEMA}":{"loadoutSlots":[$slots],"shuffleType":"DISABLED"}}}"""
        )
        val labels = lockerRowLabels(LockerSlots.jamTracks, group)
        assertEquals("Jam track one, Randomized", labels[0])
        assertEquals("Jam track two, nothing equipped", labels[1])
        val row = lockerSlotLines(group).first { it.key == "jam" }
        assertEquals("1 of 8 slots set", row.equipped)
    }

    @Test
    fun the_slot_sentence_says_randomized() {
        val group = group(
            LockerSlots.PLATFORM_SCHEMA,
            slot("LoadoutSlot_LobbyMusic", "AthenaMusicPack:musicpack_random")
        )
        val row = lockerSlotLines(group).first { it.key == "music" }
        assertEquals(
            "Lobby Music: Randomized. Choose to open every Lobby Music item you own.",
            slotSentence(row)
        )
    }

    @Test
    fun a_normal_slot_keeps_its_existing_words() {
        val skin = LockerSlots.byKey("skin")!!
        val group = group(
            LockerSlots.CHARACTER_SCHEMA,
            slot("LoadoutSlot_Character", "AthenaCharacter:character_lethalpoison")
        )
        assertEquals("Charlotte-Sensei", lockerEquippedName(group, skin, 0))
        assertEquals("nothing equipped", lockerEquippedName(LockerGroup.EMPTY, skin, 0))
    }
}
