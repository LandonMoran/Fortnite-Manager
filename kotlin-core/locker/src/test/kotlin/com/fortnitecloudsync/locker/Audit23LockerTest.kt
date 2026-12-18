package com.fortnitecloudsync.locker

import com.fortnitecloudsync.eosparties.PartyRequest
import com.fortnitecloudsync.eosparties.PartyResponse
import com.fortnitecloudsync.eosparties.PartyTransport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

// Fake ids and items only. They are not real accounts.
private const val A23_ME = "0123456789abcdef0123456789abcdef"
private const val A23_TOKEN = "connect-token"

private class A23Answer(private val body: String) : PartyTransport {
    override fun send(request: PartyRequest): PartyResponse = PartyResponse(200, body)
}

private fun a23Service(body: String): LockerService = LockerService(
    LockerApi(
        transport = A23Answer(body),
        accessToken = { A23_TOKEN },
        accountId = A23_ME,
        newCorrelationId = { "correlation-id-for-test" },
    )
)

private fun a23Profile(body: String): Map<String, ProfileItem> =
    AthenaProfile(A23Answer(body), { A23_TOKEN }, A23_ME).items()

class Audit23LockerTest {

    @Test
    fun present_non_string_slot_fields_mark_the_group_damaged() {
        val bodies = listOf(
            """{"loadouts":{"CosmeticLoadout:LoadoutSchema_Character":{"loadoutSlots":[
               {"slotTemplate":"LoadoutSlot_Character","equippedItemId":123}]}}}""",
            """{"loadouts":{"CosmeticLoadout:LoadoutSchema_Character":{"loadoutSlots":[
               {"slotTemplate":"LoadoutSlot_Character","equippedItemId":"AthenaCharacter:a",
                "itemCustomizations":[{"channelTag":"Material","variantTag":7}]}]}}}""",
            """{"loadouts":{"CosmeticLoadout:LoadoutSchema_Character":{"loadoutSlots":[
               {"slotTemplate":"LoadoutSlot_Character","equippedItemId":"AthenaCharacter:a",
                "itemCustomizations":[{"channelTag":"Material","variantTag":null}]}]}}}""",
        )
        for (body in bodies) {
            val group = LockerGroup.parseOrNull(body)
            assertTrue("a wrong-type field was not marked damaged: $body", group?.damaged == true)
            try {
                LockerGroup.parse(body)
                fail("a damaged group was accepted: $body")
            } catch (e: LockerException) {
                assertEquals(LockerGroup.NOT_READ, e.speakable)
            }
        }
    }

    @Test
    fun presets_with_present_malformed_fields_fail_the_whole_read() {
        val bodies = listOf(
            """{"loadoutPresets":[{"loadoutType":"CosmeticLoadout:LoadoutSchema_Character","loadoutSlots":null}]}""",
            """{"loadoutPresets":[{"loadoutType":"CosmeticLoadout:LoadoutSchema_Character","loadoutSlots":[
               {"slotTemplate":"LoadoutSlot_Character","equippedItemId":5}]}]}""",
            """{"loadoutPresets":[{"loadoutType":"CosmeticLoadout:LoadoutSchema_Character","loadoutSlots":[
               {"slotTemplate":"LoadoutSlot_Character","equippedItemId":"",
                "itemCustomizations":null}]}]}""",
            """{"loadoutPresets":[{"loadoutType":"CosmeticLoadout:LoadoutSchema_Character","loadoutSlots":[
               {"slotTemplate":"LoadoutSlot_Character","equippedItemId":"",
                "itemCustomizations":[{"channelTag":"Material","variantTag":5}]}]}]}""",
        )
        for (body in bodies) {
            try {
                a23Service(body).presets()
                fail("a malformed preset was accepted: $body")
            } catch (e: LockerException) {
                assertEquals(PresetWords.READ_FAILED, e.speakable)
            }
        }
    }

    @Test
    fun a_present_absent_slot_list_is_still_absent() {
        val presets = a23Service(
            """{"loadoutPresets":[{"loadoutType":"CosmeticLoadout:LoadoutSchema_Character",
               "loadoutSlots":[{"slotTemplate":"LoadoutSlot_Character","equippedItemId":"AthenaCharacter:a"}]}]}"""
        ).presets()
        assertEquals(1, presets.size)
        assertEquals("AthenaCharacter:a", presets.single().slots.single().equippedItemId)
        assertTrue(presets.single().slots.single().customizations.isEmpty())
    }

    @Test
    fun a_fractional_or_out_of_range_preset_index_is_not_truncated() {
        val body = """{"loadoutPresets":[
          {"loadoutType":"CosmeticLoadout:LoadoutSchema_Character","presetIndex":1.5},
          {"loadoutType":"CosmeticLoadout:LoadoutSchema_Character","presetIndex":4294967296},
          {"loadoutType":"CosmeticLoadout:LoadoutSchema_Character","presetIndex":1200.9},
          {"loadoutType":"CosmeticLoadout:LoadoutSchema_Character","presetIndex":2}
        ]}"""
        val presets = a23Service(body).presets()
        assertNull(presets[0].presetIndex)
        assertNull(presets[1].presetIndex)
        assertNull(presets[2].presetIndex)
        assertEquals(2, presets[3].presetIndex)
    }

    @Test
    fun a_present_non_string_next_token_fails_the_page() {
        val bodies = listOf(
            """{"cosmeticItems":[{"templateId":"AthenaCharacter:a"}],"nextToken":123}""",
            """{"cosmeticItems":[{"templateId":"AthenaCharacter:a"}],"nextToken":null}""",
        )
        for (body in bodies) {
            try {
                LockerCatalog.parsePage(body)
                fail("a malformed nextToken was accepted: $body")
            } catch (e: LockerException) {
                assertEquals(LockerCatalog.PAGE_UNREADABLE, e.speakable)
            }
        }
    }

    @Test
    fun a_valid_next_token_is_kept_and_an_absent_one_is_null() {
        val page = LockerCatalog.parsePage(
            """{"cosmeticItems":[{"templateId":"AthenaCharacter:a"}],"nextToken":"tok-one"}"""
        )
        assertEquals("tok-one", page.nextToken)
        val last = LockerCatalog.parsePage(
            """{"cosmeticItems":[{"templateId":"AthenaCharacter:a"}]}"""
        )
        assertNull(last.nextToken)
    }

    @Test
    fun a_malformed_archived_flag_fails_the_profile() {
        val bodies = listOf(
            """{"profileChanges":[{"profile":{"items":{"guid-one":{
               "templateId":"AthenaCharacter:a","attributes":{"archived":"maybe"}}}}}]}""",
            """{"profileChanges":[{"profile":{"items":{"guid-one":{
               "templateId":"AthenaCharacter:a","attributes":{"archived":null}}}}}]}""",
        )
        for (body in bodies) {
            try {
                a23Profile(body)
                fail("a malformed archived flag was accepted: $body")
            } catch (e: LockerException) {
                assertEquals(AthenaProfile.PROFILE_UNREADABLE, e.speakable)
            }
        }
    }

    @Test
    fun a_valid_archived_flag_still_reads() {
        val items = a23Profile(
            """{"profileChanges":[{"profile":{"items":{"guid-one":{
               "templateId":"AthenaCharacter:a","attributes":{"archived":1}}}}}]}"""
        )
        assertTrue(items.getValue("guid-one").archived)
    }
}
