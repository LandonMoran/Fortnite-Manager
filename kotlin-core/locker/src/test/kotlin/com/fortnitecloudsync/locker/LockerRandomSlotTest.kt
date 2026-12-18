package com.fortnitecloudsync.locker

import com.fortnitecloudsync.eosparties.PartyRequest
import com.fortnitecloudsync.eosparties.PartyResponse
import com.fortnitecloudsync.eosparties.PartyTransport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A randomized (shuffle) slot is read as randomized, in every shape the game
 * can send: a random selector id, a random flag or attribute, a random style,
 * or a schema shuffleType. A randomized slot can still hold a real item id.
 */
class LockerRandomSlotTest {

    private fun groupWith(schema: String, slotJson: String, shuffle: String = "DISABLED"): LockerGroup =
        LockerGroup.parse("""{"loadouts":{"$schema":{"loadoutSlots":[$slotJson],"shuffleType":"$shuffle"}}}""")

    private fun slot(template: String, item: String, extra: String = ""): String =
        """{"slotTemplate":"$template","equippedItemId":"$item","itemCustomizations":[]$extra}"""

    @Test
    fun a_random_music_pack_id_is_randomized() {
        val group = groupWith(
            LockerSlots.PLATFORM_SCHEMA,
            slot("LoadoutSlot_LobbyMusic", "AthenaMusicPack:musicpack_random")
        )
        assertTrue(group.isRandomized(LockerSlots.lobbyMusic, 0))
        assertEquals("AthenaMusicPack:musicpack_random", group.equipped(LockerSlots.lobbyMusic, 0))
        assertEquals("Randomized", LockerName.tidy("AthenaMusicPack:musicpack_random"))
    }

    @Test
    fun a_real_item_under_a_random_flag_is_randomized() {
        val group = groupWith(
            LockerSlots.PLATFORM_SCHEMA,
            slot("LoadoutSlot_LobbyMusic", "AthenaMusicPack:musicpack_001", ",\"isRandom\":true")
        )
        assertTrue(group.isRandomized(LockerSlots.lobbyMusic, 0))
        assertEquals("AthenaMusicPack:musicpack_001", group.equipped(LockerSlots.lobbyMusic, 0))
    }

    @Test
    fun a_random_attribute_is_randomized() {
        val group = groupWith(
            LockerSlots.PLATFORM_SCHEMA,
            slot("LoadoutSlot_LobbyMusic", "AthenaMusicPack:musicpack_001", ",\"attributes\":{\"random\":true}")
        )
        assertTrue(group.isRandomized(LockerSlots.lobbyMusic, 0))
    }

    @Test
    fun a_random_style_is_randomized() {
        val group = groupWith(
            LockerSlots.CHARACTER_SCHEMA,
            """{"slotTemplate":"LoadoutSlot_Character","equippedItemId":"AthenaCharacter:character_skye","itemCustomizations":[{"channelTag":"Style","variantTag":"Random"}]}"""
        )
        assertTrue(group.isRandomized(LockerSlots.byKey("skin")!!, 0))
    }

    @Test
    fun a_schema_shuffle_marks_the_slot_randomized_with_a_real_item_underneath() {
        val group = groupWith(
            LockerSlots.PLATFORM_SCHEMA,
            slot("LoadoutSlot_LobbyMusic", "AthenaMusicPack:musicpack_001"),
            "RANDOM"
        )
        assertTrue(group.isRandomized(LockerSlots.lobbyMusic, 0))
        assertEquals("AthenaMusicPack:musicpack_001", group.equipped(LockerSlots.lobbyMusic, 0))
    }

    @Test
    fun every_locker_slot_reads_randomized_when_its_schema_shuffles() {
        for (kind in LockerSlots.all) {
            val group = groupWith(kind.schema, slot(kind.slotTemplate(0), kind.itemType + "item_one"), "RANDOM")
            assertTrue("${kind.key} was not randomized", group.isRandomized(kind, 0))
        }
    }

    @Test
    fun every_locker_slot_reads_a_random_selector_id_as_randomized() {
        for (kind in LockerSlots.all) {
            val group = groupWith(kind.schema, slot(kind.slotTemplate(0), kind.itemType + "item_random"))
            assertTrue("${kind.key} was not randomized", group.isRandomized(kind, 0))
        }
    }

    @Test
    fun a_blank_slot_with_a_random_flag_is_not_empty() {
        val group = groupWith(
            LockerSlots.PLATFORM_SCHEMA,
            slot("LoadoutSlot_LobbyMusic", "", ",\"isRandom\":true")
        )
        assertTrue(group.isRandomized(LockerSlots.lobbyMusic, 0))
        assertFalse(group.isEmpty)
    }

    @Test
    fun a_normal_slot_is_not_randomized() {
        val group = groupWith(
            LockerSlots.PLATFORM_SCHEMA,
            slot("LoadoutSlot_LobbyMusic", "AthenaMusicPack:musicpack_001")
        )
        assertFalse(group.isRandomized(LockerSlots.lobbyMusic, 0))
        assertEquals("AthenaMusicPack:musicpack_001", group.equipped(LockerSlots.lobbyMusic, 0))
    }

    @Test
    fun a_real_random_lobby_music_slot_keeps_its_resolved_pick_and_writes_the_random_id() {
        val realSlot = """{"equippedItemId":"AthenaMusicPack:musicpack_random","itemCustomizations":[],"resolvedEquippedItemId":"AthenaMusicPack:musicpack_157_radish_nightnight","resolvedItemCustomizations":[],"slotTemplate":"CosmeticLoadoutSlotTemplate:LoadoutSlot_LobbyMusic"}"""
        val group = groupWith(LockerSlots.PLATFORM_SCHEMA, realSlot)
        val slot = group.slotsFor(LockerSlots.lobbyMusic).single()
        assertTrue(slot.randomized)
        assertEquals("AthenaMusicPack:musicpack_random", slot.equippedItemId)
        assertEquals("AthenaMusicPack:musicpack_157_radish_nightnight", slot.resolvedEquippedItemId)
        assertTrue(group.isRandomized(LockerSlots.lobbyMusic, 0))
        assertEquals("AthenaMusicPack:musicpack_random", group.equipped(LockerSlots.lobbyMusic, 0))
        assertEquals(
            "AthenaMusicPack:musicpack_157_radish_nightnight",
            group.resolvedEquipped(LockerSlots.lobbyMusic, 0)
        )

        val body = LockerGroup.writeBody(LockerSlots.PLATFORM_SCHEMA, group.slotsFor(LockerSlots.lobbyMusic))
        assertTrue(body.contains("AthenaMusicPack:musicpack_random"))
        assertFalse(body.contains("resolvedEquippedItemId"))
        assertFalse(body.contains("musicpack_157_radish_nightnight"))

        val restored = LockerGroup.parse(group.cacheSnapshot())
        assertEquals(
            "AthenaMusicPack:musicpack_157_radish_nightnight",
            restored.resolvedEquipped(LockerSlots.lobbyMusic, 0)
        )
    }

    @Test
    fun a_cache_snapshot_keeps_the_random_slot_and_shuffle() {
        val group = groupWith(
            LockerSlots.PLATFORM_SCHEMA,
            slot("LoadoutSlot_LobbyMusic", "AthenaMusicPack:musicpack_001", ",\"isRandom\":true"),
            "RANDOM"
        )
        val restored = LockerGroup.parse(group.cacheSnapshot())
        assertTrue(restored.isRandomized(LockerSlots.lobbyMusic, 0))
        assertEquals("RANDOM", restored.shuffle(LockerSlots.PLATFORM_SCHEMA))
        assertEquals("AthenaMusicPack:musicpack_001", restored.equipped(LockerSlots.lobbyMusic, 0))
    }

    @Test
    fun a_saved_preset_keeps_its_random_slot() {
        val body = """{"loadoutPresets":[{"loadoutType":"${LockerSlots.PLATFORM_SCHEMA}","presetIndex":0,"displayName":"Shuffle","loadoutSlots":[{"slotTemplate":"LoadoutSlot_LobbyMusic","equippedItemId":"AthenaMusicPack:musicpack_001","itemCustomizations":[],"isRandom":true}]}]}"""
        val transport = object : PartyTransport {
            override fun send(request: PartyRequest): PartyResponse = PartyResponse(200, body)
        }
        val api = LockerApi(transport, { "token" }, "account")
        val preset = LockerService(api).presets().single()
        val saved = preset.slots.single()
        assertTrue(saved.randomized)
        assertFalse(saved.isEmpty)
        assertEquals("AthenaMusicPack:musicpack_001", saved.equippedItemId)
    }
}
