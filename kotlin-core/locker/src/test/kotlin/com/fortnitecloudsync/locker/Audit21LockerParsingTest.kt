package com.fortnitecloudsync.locker

import com.fortnitecloudsync.eosparties.PartyRequest
import com.fortnitecloudsync.eosparties.PartyResponse
import com.fortnitecloudsync.eosparties.PartyTransport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

// Fake ids and items only. They are not real accounts.
private const val A21_ME = "0123456789abcdef0123456789abcdef"
private const val A21_TOKEN = "connect-token"

private class A21Answer(private val body: String) : PartyTransport {
    override fun send(request: PartyRequest): PartyResponse = PartyResponse(200, body)
}

private fun a21ProfileCall(body: String): Map<String, ProfileItem> =
    AthenaProfile(A21Answer(body), { A21_TOKEN }, A21_ME).items()

private fun assertPageUnreadable(body: String) {
    try {
        LockerCatalog.parsePage(body)
        fail("a malformed page was accepted: $body")
    } catch (e: LockerException) {
        assertEquals(LockerCatalog.PAGE_UNREADABLE, e.speakable)
    }
}

private fun assertProfileUnreadable(body: String) {
    try {
        a21ProfileCall(body)
        fail("a malformed profile was accepted: $body")
    } catch (e: LockerException) {
        assertEquals(AthenaProfile.PROFILE_UNREADABLE, e.speakable)
    }
}

class Audit21LockerParsingTest {

    @Test
    fun ownedVariantsAsTheLiveChannelObjectReadsEveryStage() {
        val page = LockerCatalog.parsePage(
            """
            {"cosmeticItems":[{
              "templateId":"AthenaBackpack:backpack_agentsherbert",
              "ownedVariants":{"Progressive":[
                {"variantTag":"Stage1"},{"variantTag":"Stage2"}
              ]}
            }]}
            """.trimIndent()
        )

        assertEquals(
            listOf(LockerVariant("Progressive", "Stage1"), LockerVariant("Progressive", "Stage2")),
            page.items.single().ownedVariants
        )
    }

    @Test
    fun ownedVariantsListShapeStillReads() {
        val page = LockerCatalog.parsePage(
            """{"items":[{"templateId":"AthenaCharacter:character_one",
               "ownedVariants":[{"channelTag":"Material","variantTag":"Gold"}]}]}"""
        )

        assertEquals(listOf(LockerVariant("Material", "Gold")), page.items.single().ownedVariants)
    }

    @Test
    fun malformedOwnedVariantsFailTheWholePage() {
        val bodies = listOf(
            """{"items":[{"templateId":"AthenaCharacter:a","ownedVariants":123}]}""",
            """{"items":[{"templateId":"AthenaCharacter:a","ownedVariants":{"Material":"bad"}}]}""",
            """{"items":[{"templateId":"AthenaCharacter:a","ownedVariants":{"":[]}}]}""",
            """{"items":[{"templateId":"AthenaCharacter:a","ownedVariants":{"Material":[123]}}]}""",
            """{"items":[{"templateId":"AthenaCharacter:a","ownedVariants":{"Material":[{"variantTag":""}]}}]}""",
            """{"items":[{"templateId":"AthenaCharacter:a","ownedVariants":{"Material":[{"variantTag":5}]}}]}"""
        )
        for (body in bodies) assertPageUnreadable(body)
    }

    @Test
    fun malformedShuffleTypeMarksTheReadDamaged() {
        val bodies = listOf(
            """{"loadouts":{"CosmeticLoadout:LoadoutSchema_Character":{
               "loadoutSlots":[],"shuffleType":123}}}""",
            """{"loadouts":{"CosmeticLoadout:LoadoutSchema_Character":{
               "loadoutSlots":[],"shuffleType":""}}}""",
            """{"loadouts":{"CosmeticLoadout:LoadoutSchema_Character":{
               "loadoutSlots":[],"shuffleType":null}}}"""
        )
        for (body in bodies) {
            val group = LockerGroup.parseOrNull(body)
            assertTrue("a malformed shuffleType was not marked damaged: $body", group?.damaged == true)
            try {
                LockerGroup.parse(body)
                fail("a damaged group was accepted: $body")
            } catch (e: LockerException) {
                assertEquals(LockerGroup.NOT_READ, e.speakable)
            }
        }
    }

    @Test
    fun aValidShuffleTypeIsKept() {
        val group = LockerGroup.parse(
            """{"loadouts":{"CosmeticLoadout:LoadoutSchema_Character":{
               "loadoutSlots":[],"shuffleType":"RANDOM"}}}"""
        )

        assertEquals("RANDOM", group.shuffle("CosmeticLoadout:LoadoutSchema_Character"))
    }

    @Test
    fun malformedProfileChangesItemsVariantsAndOwnedEntriesFailTheRead() {
        val bodies = listOf(
            """{"profileChanges":{"profile":{"items":{}}}}""",
            """{"profileChanges":[123]}""",
            """{"profileChanges":[{"profile":123}]}""",
            """{"profileChanges":[{"profile":{"items":{"k":123}}}]}""",
            """{"profileChanges":[{"profile":{"items":{"k":{"templateId":""}}}}]}""",
            """{"profileChanges":[{"profile":{"items":{"k":{"templateId":123}}}}]}""",
            """{"profileChanges":[{"profile":{"items":{"k":{"templateId":"AthenaCharacter:a","variants":"bad"}}}}]}""",
            """{"profileChanges":[{"profile":{"items":{"k":{"templateId":"AthenaCharacter:a","variants":[123]}}}}]}""",
            """{"profileChanges":[{"profile":{"items":{"k":{"templateId":"AthenaCharacter:a","variants":[{"channel":""}]}}}}]}""",
            """{"profileChanges":[{"profile":{"items":{"k":{"templateId":"AthenaCharacter:a",
               "variants":[{"channel":"Material","owned":"bad"}]}}}}]}""",
            """{"profileChanges":[{"profile":{"items":{"k":{"templateId":"AthenaCharacter:a",
               "variants":[{"channel":"Material","owned":[123]}]}}}}]}""",
            """{"profileChanges":[{"profile":{"items":{"k":{"templateId":"AthenaCharacter:a",
               "attributes":"bad"}}}}]}"""
        )
        for (body in bodies) assertProfileUnreadable(body)
    }

    @Test
    fun aValidProfileStillReads() {
        val items = a21ProfileCall(
            """{"profileChanges":[{"profile":{"items":{"guid-one":{
               "templateId":"AthenaCharacter:character_one","itemId":"guid-one",
               "attributes":{"archived":true},
               "variants":[{"channel":"Material","active":"Gold","owned":["Gold","Silver"]}]}}}}]}"""
        )

        val item = items.getValue("guid-one")
        assertEquals(listOf("Gold", "Silver"), item.variants.single().owned)
        assertTrue(item.archived)
    }
}
