package com.fortnitecloudsync.locker

import com.fortnitecloudsync.eosparties.PartyRequest
import com.fortnitecloudsync.eosparties.PartyResponse
import com.fortnitecloudsync.eosparties.PartyTransport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

private const val MY_ACCOUNT = "0123456789abcdef0123456789abcdef"
private const val MY_TOKEN = "connect-token"

/** The group as the live service sends it, with one item on the character. */
private const val LOADED_GROUP = """
{"loadouts":{
 "CosmeticLoadout:LoadoutSchema_Character":{"loadoutSlots":[
  {"slotTemplate":"LoadoutSlot_Character","equippedItemId":"AthenaCharacter:character_lethalpoison",
   "itemCustomizations":[]},
  {"slotTemplate":"LoadoutSlot_Backpack","equippedItemId":"AthenaBackpack:backpack_banana",
   "itemCustomizations":[]},
  {"slotTemplate":"LoadoutSlot_Pickaxe","equippedItemId":"","itemCustomizations":[]},
  {"slotTemplate":"LoadoutSlot_Glider","equippedItemId":"","itemCustomizations":[]},
  {"slotTemplate":"LoadoutSlot_Contrails","equippedItemId":"","itemCustomizations":[]},
  {"slotTemplate":"LoadoutSlot_Shoes","equippedItemId":"","itemCustomizations":[]},
  {"slotTemplate":"LoadoutSlot_Aura","equippedItemId":"","itemCustomizations":[]}],"shuffleType":"DISABLED"},
 "CosmeticLoadout:LoadoutSchema_Emotes":{"loadoutSlots":[
  {"slotTemplate":"LoadoutSlot_Emote_0","equippedItemId":"AthenaDance:eid_floss",
   "itemCustomizations":[]},
  {"slotTemplate":"LoadoutSlot_Emote_1","equippedItemId":"","itemCustomizations":[]},
  {"slotTemplate":"LoadoutSlot_Emote_2","equippedItemId":"","itemCustomizations":[]},
  {"slotTemplate":"LoadoutSlot_Emote_3","equippedItemId":"","itemCustomizations":[]},
  {"slotTemplate":"LoadoutSlot_Emote_4","equippedItemId":"","itemCustomizations":[]},
  {"slotTemplate":"LoadoutSlot_Emote_5","equippedItemId":"","itemCustomizations":[]},
  {"slotTemplate":"LoadoutSlot_Emote_6","equippedItemId":"","itemCustomizations":[]},
  {"slotTemplate":"LoadoutSlot_Emote_7","equippedItemId":"","itemCustomizations":[]}],"shuffleType":"DISABLED"}}}
"""

/** A real answer that holds no slots: an account with nothing equipped. */
private const val EMPTY_GROUP = """{"loadouts":{}}"""

/** A body that is not the group at all: the failed read. */
private const val NOT_A_GROUP = "{}"

private class Scripted(vararg answers: PartyResponse) : PartyTransport {
    private val queue = answers.toMutableList()
    val requests = mutableListOf<PartyRequest>()

    /** The body of the last write, given back by the read after it. */
    private var lastWrite: String? = null

    override fun send(request: PartyRequest): PartyResponse {
        requests.add(request)
        if (request.method == "PUT") lastWrite = request.body
        if (queue.isNotEmpty()) return queue.removeAt(0)
        // The service answers a read with what it holds, so the read after a write
        // sees the body that was sent. A write is confirmed against that read.
        val echoed = lastWrite
        if (request.method == "GET" && echoed != null) return PartyResponse(200, echoed)
        return PartyResponse(200, EMPTY_GROUP)
    }

    fun writes(): List<PartyRequest> = requests.filter { it.method != "GET" }
}

private fun service(transport: PartyTransport) = LockerService(
    LockerApi(
        transport = transport,
        accessToken = { MY_TOKEN },
        accountId = MY_ACCOUNT,
        newCorrelationId = { "correlation-id-for-test" }
    )
)

/**
 * Data loss: a write replaces a whole schema, so an empty loadout read must
 * never be written. Each test checks the PUT that would wipe his loadout is not
 * sent.
 */
class LoadoutSafetyTest {

    @Test
    fun an_empty_loadout_read_on_an_account_with_items_sends_no_write() {
        val transport = Scripted(PartyResponse(200, EMPTY_GROUP))
        try {
            service(transport).equip(LockerSlots.byKey("skin")!!, 0, "AthenaCharacter:character_lethalpoison", accountHasItems = true)
            fail("an empty loadout was written")
        } catch (e: LockerException) {
            assertEquals(LockerService.LOADOUT_NOT_LOADED, e.speakable)
        }
        assertTrue("a write went out over an empty loadout", transport.writes().isEmpty())
    }

    @Test
    fun an_empty_preset_never_goes_over_the_saved_loadout() {
        val transport = Scripted(PartyResponse(200, LOADED_GROUP))
        val preset = LockerPreset(
            loadoutType = "CosmeticLoadout:LoadoutSchema_Character",
            presetIndex = 0,
            displayName = "Preset 1",
            slots = emptyList()
        )
        try {
            service(transport).applyPreset(preset, accountHasItems = true)
            fail("an empty preset was written")
        } catch (e: LockerException) {
            assertEquals(LockerService.PRESET_EMPTY, e.speakable)
        }
        assertTrue("a write went out for an empty preset", transport.writes().isEmpty())
    }

    @Test
    fun a_preset_whose_slots_hold_no_item_is_not_a_preset() {
        val transport = Scripted(PartyResponse(200, LOADED_GROUP))
        val preset = LockerPreset(
            loadoutType = "CosmeticLoadout:LoadoutSchema_Character",
            presetIndex = 1,
            displayName = "Preset 2",
            slots = listOf(LockerSlot("LoadoutSlot_Character", "", emptyList()))
        )
        try {
            service(transport).applyPreset(preset, accountHasItems = true)
            fail("a preset with no item was written")
        } catch (e: LockerException) {
            assertEquals(LockerService.PRESET_EMPTY, e.speakable)
        }
        assertTrue(transport.writes().isEmpty())
    }

    @Test
    fun a_loaded_group_is_written_as_before() {
        val transport = Scripted(PartyResponse(200, LOADED_GROUP), PartyResponse(200, "{}"))
        service(transport).equip(
            LockerSlots.byKey("emotes")!!,
            2,
            "AthenaDance:eid_breakboy",
            accountHasItems = true
        )
        assertEquals(1, transport.writes().size)
        val body = transport.writes().first().body.orEmpty()
        // The other slots of his real loadout are kept in the write.
        assertTrue(body.contains("LoadoutSlot_Emote_0"))
        assertTrue(body.contains("AthenaDance:eid_breakboy"))
    }

    @Test
    fun an_unreadable_loadout_reply_is_refused_and_nothing_is_written_or_backed_up() {
        // The account flag is false here on purpose: the reply itself is the
        // evidence, so the refusal cannot rest on a flag a caller might forget.
        val transport = Scripted(PartyResponse(200, NOT_A_GROUP), PartyResponse(200, "{}"))
        var backups = 0
        LockerBackup.writer = { backups++ }
        try {
            service(transport).equip(
                LockerSlots.byKey("skin")!!,
                0,
                "AthenaCharacter:character_lethalpoison"
            )
            fail("an unreadable loadout was written")
        } catch (e: LockerException) {
            // The read refuses a body that is not a loadout group, and the refusal
            // is the locker's own sentence.
            assertEquals(LockerService.LOCKER_UNREADABLE, e.speakable)
        } finally {
            LockerBackup.writer = {}
        }
        assertTrue("a write went out over an unreadable reply", transport.writes().isEmpty())
        assertEquals("the empty group was saved as a backup", 0, backups)
    }

    @Test
    fun a_body_that_is_not_a_group_never_sends_a_write() {
        // Not even on an account with no items: a body that is not the group is a
        // failed read, and one slot written over it would wipe the loadout.
        val transport = Scripted(PartyResponse(200, NOT_A_GROUP))
        try {
            service(transport).equip(
                LockerSlots.byKey("skin")!!,
                0,
                "AthenaCharacter:character_lethalpoison",
                accountHasItems = false
            )
            fail("a write went out over a body that is not a group")
        } catch (e: LockerException) {
            assertEquals(LockerService.LOCKER_UNREADABLE, e.speakable)
        }
        assertTrue("a write went out over a failed read", transport.writes().isEmpty())
    }

    @Test
    fun an_empty_group_on_an_account_with_no_items_is_still_writable() {
        // A brand new account can really have nothing equipped, and then one
        // item is a real choice.
        val transport = Scripted(PartyResponse(200, EMPTY_GROUP), PartyResponse(200, EMPTY_GROUP))
        service(transport).equip(
            LockerSlots.byKey("skin")!!,
            0,
            "AthenaCharacter:character_lethalpoison",
            accountHasItems = false
        )
        assertEquals(1, transport.writes().size)
    }
}
