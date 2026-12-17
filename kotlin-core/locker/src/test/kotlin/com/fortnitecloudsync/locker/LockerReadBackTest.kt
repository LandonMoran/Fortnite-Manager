package com.fortnitecloudsync.locker

import com.fortnitecloudsync.eosparties.PartyRequest
import com.fortnitecloudsync.eosparties.PartyResponse
import com.fortnitecloudsync.eosparties.PartyTransport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

private const val ME = "0123456789abcdef0123456789abcdef"
private const val TOKEN = "connect-token"

/** The seven body slots, with one skin slot worn. */
private const val BEFORE = """{"loadouts":{"CosmeticLoadout:LoadoutSchema_Character":{"loadoutSlots":[
 {"slotTemplate":"LoadoutSlot_Character","equippedItemId":"AthenaCharacter:character_lethalpoison","itemCustomizations":[]},
 {"slotTemplate":"LoadoutSlot_Backpack","equippedItemId":"","itemCustomizations":[]},
 {"slotTemplate":"LoadoutSlot_Pickaxe","equippedItemId":"","itemCustomizations":[]},
 {"slotTemplate":"LoadoutSlot_Glider","equippedItemId":"","itemCustomizations":[]},
 {"slotTemplate":"LoadoutSlot_Contrails","equippedItemId":"","itemCustomizations":[]},
 {"slotTemplate":"LoadoutSlot_Shoes","equippedItemId":"","itemCustomizations":[]},
 {"slotTemplate":"LoadoutSlot_Aura","equippedItemId":"","itemCustomizations":[]}],
 "shuffleType":"DISABLED"}}}"""

/** The same read, after Epic took the write: the new item is worn. */
private const val AFTER = """{"loadouts":{"CosmeticLoadout:LoadoutSchema_Character":{"loadoutSlots":[
 {"slotTemplate":"LoadoutSlot_Character","equippedItemId":"AthenaCharacter:character_skye","itemCustomizations":[]},
 {"slotTemplate":"LoadoutSlot_Backpack","equippedItemId":"","itemCustomizations":[]},
 {"slotTemplate":"LoadoutSlot_Pickaxe","equippedItemId":"","itemCustomizations":[]},
 {"slotTemplate":"LoadoutSlot_Glider","equippedItemId":"","itemCustomizations":[]},
 {"slotTemplate":"LoadoutSlot_Contrails","equippedItemId":"","itemCustomizations":[]},
 {"slotTemplate":"LoadoutSlot_Shoes","equippedItemId":"","itemCustomizations":[]},
 {"slotTemplate":"LoadoutSlot_Aura","equippedItemId":"","itemCustomizations":[]}],
 "shuffleType":"DISABLED"}}}"""

/**
 * A transport that answers from a list, so a test can give the read after a write
 * a body of its own.
 */
private class ReadBackScripted(vararg answers: PartyResponse) : PartyTransport {
    private val queue = answers.toMutableList()
    val requests = mutableListOf<PartyRequest>()

    override fun send(request: PartyRequest): PartyResponse {
        requests.add(request)
        return if (queue.isEmpty()) PartyResponse(200, "{}") else queue.removeAt(0)
    }
}

private fun api(transport: PartyTransport) = LockerApi(
    transport = transport,
    accessToken = { TOKEN },
    accountId = ME,
    newCorrelationId = { "correlation-id-for-test" }
)

/**
 * Truth of a save. A 200 from the write is not proof that Epic kept the item, so
 * the group is read back and compared. These tests hold the read-back to that rule.
 */
class LockerReadBackTest {

    @Test
    fun a_kept_item_comes_back_from_the_read_and_the_group_says_so() {
        val transport = ReadBackScripted(PartyResponse(200, BEFORE), PartyResponse(200, "{}"), PartyResponse(200, AFTER))
        val group = LockerService(api(transport)).equip(
            LockerSlots.byKey("skin")!!, 0, "AthenaCharacter:character_skye", accountHasItems = true
        )
        // The last call is a read, and the group it returned is what is worn now.
        assertEquals("GET", transport.requests.last().method)
        assertEquals(
            "AthenaCharacter:character_skye",
            group.slotsFor(LockerSlots.byKey("skin")!!).first().equippedItemId
        )
    }

    @Test
    fun a_write_epic_did_not_keep_is_a_failed_save_and_not_a_done_one() {
        // The write answers 200, then the read still shows the old item.
        val transport = ReadBackScripted(PartyResponse(200, BEFORE), PartyResponse(200, "{}"), PartyResponse(200, BEFORE))
        try {
            LockerService(api(transport)).equip(
                LockerSlots.byKey("skin")!!, 0, "AthenaCharacter:character_skye", accountHasItems = true
            )
            fail("a save that changed nothing was not reported")
        } catch (e: LockerException) {
            assertEquals(LockerService.SAVE_NOT_KEPT, e.speakable)
            assertTrue(e.speakable.contains("did not keep"))
            assertFalse(
                "the sentence claimed the item is on: " + e.speakable,
                e.speakable.contains("It is on your character")
            )
        }
    }

    @Test
    fun a_style_the_read_back_does_not_show_is_a_failed_save() {
        // The item is kept, but the style channel comes back with another tag.
        val styled = AFTER.replace(
            "\"itemCustomizations\":[]",
            "\"itemCustomizations\":[{\"channelTag\":\"Skin\",\"variantTag\":\"default\"}]"
        )
        val transport = ReadBackScripted(PartyResponse(200, BEFORE), PartyResponse(200, "{}"), PartyResponse(200, styled))
        try {
            LockerService(api(transport)).equipWithStyles(
                LockerSlots.byKey("skin")!!,
                0,
                "AthenaCharacter:character_skye",
                listOf(LockerVariant("Skin", "gold")),
                accountHasItems = true
            )
            fail("a style that did not stay was not reported")
        } catch (e: LockerException) {
            assertEquals(LockerService.SAVE_NOT_KEPT, e.speakable)
        }
    }

    @Test
    fun a_preset_style_the_read_back_does_not_show_is_a_failed_save() {
        val preset = LockerPreset(
            loadoutType = "CosmeticLoadout:LoadoutSchema_Character",
            presetIndex = 0,
            displayName = "Main",
            slots = listOf(
                LockerSlot(
                    slotTemplate = "LoadoutSlot_Character",
                    equippedItemId = "AthenaCharacter:character_skye",
                    customizations = listOf(LockerVariant("Skin", "gold"))
                )
            )
        )
        // The item stays, but the style comes back with another tag.
        val styled = AFTER.replace(
            "\"itemCustomizations\":[]",
            "\"itemCustomizations\":[{\"channelTag\":\"Skin\",\"variantTag\":\"default\"}]"
        )
        val transport = ReadBackScripted(PartyResponse(200, BEFORE), PartyResponse(200, "{}"), PartyResponse(200, styled))
        try {
            LockerService(api(transport)).applyPreset(preset, accountHasItems = true)
            fail("a preset style that did not stay was not reported")
        } catch (e: LockerException) {
            assertEquals(LockerService.SAVE_NOT_KEPT, e.speakable)
        }
    }

    @Test
    fun a_preset_the_read_back_does_not_show_is_a_failed_save() {
        val preset = LockerPreset(
            loadoutType = "CosmeticLoadout:LoadoutSchema_Character",
            presetIndex = 0,
            displayName = "Main",
            slots = listOf(
                LockerSlot(
                    slotTemplate = "LoadoutSlot_Character",
                    equippedItemId = "AthenaCharacter:character_skye",
                    customizations = emptyList()
                )
            )
        )
        val transport = ReadBackScripted(PartyResponse(200, BEFORE), PartyResponse(200, "{}"), PartyResponse(200, BEFORE))
        try {
            LockerService(api(transport)).applyPreset(preset, accountHasItems = true)
            fail("a preset that did not stay was not reported")
        } catch (e: LockerException) {
            assertEquals(LockerService.SAVE_NOT_KEPT, e.speakable)
        }
    }
}
