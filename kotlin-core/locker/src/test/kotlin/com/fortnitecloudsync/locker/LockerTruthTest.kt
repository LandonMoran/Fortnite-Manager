package com.fortnitecloudsync.locker

import com.fortnitecloudsync.eosparties.PartyRequest
import com.fortnitecloudsync.eosparties.PartyResponse
import com.fortnitecloudsync.eosparties.PartyTransport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

private const val ACCOUNT = "0123456789abcdef0123456789abcdef"
private const val TOKEN = "connect-token"

/** The group as the live service sends it, with shuffle off and one item worn. */
private const val GROUP = """
{"loadouts":{
 "CosmeticLoadout:LoadoutSchema_Character":{"loadoutSlots":[
  {"slotTemplate":"LoadoutSlot_Character","equippedItemId":"AthenaCharacter:character_lethalpoison",
   "itemCustomizations":[]},
  {"slotTemplate":"LoadoutSlot_Backpack","equippedItemId":"","itemCustomizations":[]},
  {"slotTemplate":"LoadoutSlot_Pickaxe","equippedItemId":"","itemCustomizations":[]},
  {"slotTemplate":"LoadoutSlot_Glider","equippedItemId":"","itemCustomizations":[]},
  {"slotTemplate":"LoadoutSlot_Contrails","equippedItemId":"","itemCustomizations":[]},
  {"slotTemplate":"LoadoutSlot_Shoes","equippedItemId":"","itemCustomizations":[]},
  {"slotTemplate":"LoadoutSlot_Aura","equippedItemId":"","itemCustomizations":[]}],"shuffleType":"DISABLED"},
 "CosmeticLoadout:LoadoutSchema_Emotes":{"loadoutSlots":[
  {"slotTemplate":"LoadoutSlot_Emote_0","equippedItemId":"AthenaDance:eid_floss",
   "itemCustomizations":[{"channelTag":"Emote","variantTag":"floss"}]},
  {"slotTemplate":"LoadoutSlot_Emote_1","equippedItemId":"","itemCustomizations":[]},
  {"slotTemplate":"LoadoutSlot_Emote_2","equippedItemId":"","itemCustomizations":[]},
  {"slotTemplate":"LoadoutSlot_Emote_3","equippedItemId":"","itemCustomizations":[]},
  {"slotTemplate":"LoadoutSlot_Emote_4","equippedItemId":"","itemCustomizations":[]},
  {"slotTemplate":"LoadoutSlot_Emote_5","equippedItemId":"","itemCustomizations":[]},
  {"slotTemplate":"LoadoutSlot_Emote_6","equippedItemId":"","itemCustomizations":[]},
  {"slotTemplate":"LoadoutSlot_Emote_7","equippedItemId":"","itemCustomizations":[]}],"shuffleType":"RANDOM"}}}
"""

private class TruthScripted(vararg answers: PartyResponse) : PartyTransport {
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
        return PartyResponse(200, "{}")
    }

    fun writes(): List<PartyRequest> = requests.filter { it.method == "PUT" }
}

private fun service(transport: PartyTransport) = LockerService(
    LockerApi(
        transport = transport,
        accessToken = { TOKEN },
        accountId = ACCOUNT,
        newCorrelationId = { "correlation-id-for-test" }
    )
)

/**
 * Speech and truth: a write must not undo a style or a shuffle, a preset must say
 * its real name, and the profile must keep every item id.
 */
class LockerTruthTest {

    @Test
    fun a_second_tap_on_the_item_he_wears_keeps_the_styles_he_chose() {
        val transport = TruthScripted(PartyResponse(200, GROUP), PartyResponse(200, "{}"))
        service(transport).equip(
            LockerSlots.byKey("emotes")!!,
            0,
            "AthenaDance:eid_floss",
            accountHasItems = true
        )
        val body = transport.writes().single().body.orEmpty()
        // The style he picked on the emote is still in the write.
        assertTrue("the style was cleared", body.contains("\"variantTag\":\"floss\""))
    }

    @Test
    fun equipping_another_slot_keeps_the_styles_of_the_items_he_wears() {
        val transport = TruthScripted(PartyResponse(200, GROUP), PartyResponse(200, "{}"))
        service(transport).equip(
            LockerSlots.byKey("emotes")!!,
            1,
            "AthenaDance:eid_breakboy",
            accountHasItems = true
        )
        val body = transport.writes().single().body.orEmpty()
        // The emote in the first row is still worn, and its style is still on it.
        assertTrue(body.contains("AthenaDance:eid_floss"))
        assertTrue("the style of another slot was cleared", body.contains("\"variantTag\":\"floss\""))
    }

    @Test
    fun every_equip_keeps_the_shuffle_the_schema_had() {
        val transport = TruthScripted(PartyResponse(200, GROUP), PartyResponse(200, "{}"))
        service(transport).equip(
            LockerSlots.byKey("emotes")!!,
            1,
            "AthenaDance:eid_breakboy",
            accountHasItems = true
        )
        val body = transport.writes().single().body.orEmpty()
        assertTrue("the shuffle was turned off", body.contains("\"shuffleType\":\"RANDOM\""))
        assertFalse("the write still says DISABLED", body.contains("\"shuffleType\":\"DISABLED\""))
    }

    @Test
    fun an_unnamed_preset_says_the_number_the_game_gave_but_its_place_when_the_game_gave_none() {
        // The game's number two, at a row that happens to be third in the list.
        val numbered = LockerPreset("CosmeticLoadout:LoadoutSchema_Character", 2, "", emptyList())
        assertEquals("Preset 3", numbered.shownNameAt(0))
        // The same number said at another place stays the game's number.
        assertEquals("Preset 3", numbered.shownNameAt(5))
        // No number in the reply: the place in the list is the honest name.
        val unnumbered = LockerPreset("CosmeticLoadout:LoadoutSchema_Emotes", null, "", emptyList())
        assertEquals("Preset 2", unnumbered.shownNameAt(1))
        assertNotEquals(
            "a preset with no number said its number instead of its place",
            "Preset 3",
            unnumbered.shownNameAt(1)
        )
        // A named preset says its own name, whatever its number.
        val named = numbered.copy(displayName = "Ranked loadout")
        assertEquals("Ranked loadout", named.shownNameAt(2))
    }

    @Test
    fun the_profile_is_keyed_by_guid_so_a_duplicate_template_keeps_both_ids() {
        val transport = TruthScripted(
            PartyResponse(
                200,
                """
                {"profileChanges":[{"profile":{"items":{
                 "guid-one":{"templateId":"AthenaCharacter:character_lethalpoison","itemId":"guid-one",
                   "attributes":{"archived":1}},
                 "guid-two":{"templateId":"AthenaCharacter:character_lethalpoison","itemId":"guid-two",
                   "attributes":{"archived":true}}}}}]}
                """
            )
        )
        val profile = AthenaProfile(transport, { TOKEN }, ACCOUNT).items()
        assertEquals(2, profile.size)
        assertTrue(profile.containsKey("guid-one"))
        assertTrue(profile.containsKey("guid-two"))
        // An archived value of 1 is archived, not false.
        assertTrue(profile.getValue("guid-one").archived)
        assertTrue(profile.getValue("guid-two").archived)
        // The slot still finds its item by template id.
        assertEquals("guid-one", profile.itemFor("AthenaCharacter:character_lethalpoison")?.itemId)
    }

    @Test
    fun a_profile_item_with_no_item_id_of_its_own_keeps_its_guid_key() {
        val transport = TruthScripted(
            PartyResponse(
                200,
                """
                {"profileChanges":[{"profile":{"items":{
                 "guid-nine":{"templateId":"AthenaCharacter:character_skye","attributes":{}}}}}]}
                """
            )
        )
        val profile = AthenaProfile(transport, { TOKEN }, ACCOUNT).items()
        // The guid is the id the batch unarchive needs, so it is never left blank.
        assertEquals("guid-nine", profile.getValue("guid-nine").itemId)
    }

    @Test
    fun an_archived_flag_reads_true_for_one_and_for_the_word_true() {
        assertTrue(AthenaProfile.archived(1L))
        assertTrue(AthenaProfile.archived(1))
        assertTrue(AthenaProfile.archived("1"))
        assertTrue(AthenaProfile.archived("true"))
        assertFalse(AthenaProfile.archived(0))
        assertFalse(AthenaProfile.archived(null))
    }
}
