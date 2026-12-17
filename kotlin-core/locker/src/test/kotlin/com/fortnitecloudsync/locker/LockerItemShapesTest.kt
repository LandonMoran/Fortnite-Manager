package com.fortnitecloudsync.locker

import com.fortnitecloudsync.eosparties.PartyRequest
import com.fortnitecloudsync.eosparties.PartyResponse
import com.fortnitecloudsync.eosparties.PartyTransport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

// Fake ids and items only. They are not real accounts.
private const val ME = "0123456789abcdef0123456789abcdef"
private const val TOKEN = "connect-token"

private class ShapeTransport(vararg answers: PartyResponse) : PartyTransport {
    private val queue = answers.toMutableList()
    val requests = mutableListOf<PartyRequest>()

    override fun send(request: PartyRequest): PartyResponse {
        requests.add(request)
        return if (queue.isEmpty()) PartyResponse(200, "{}") else queue.removeAt(0)
    }
}

private fun shapeApi(transport: PartyTransport) = LockerApi(
    transport = transport,
    accessToken = { TOKEN },
    accountId = ME,
    newCorrelationId = { "correlation-id-for-test" }
)

/**
 * The item shapes Epic really sends, through the code the Locker tab runs.
 *
 * These shapes are the ones that closed the app: an item that is only a template
 * id, an item with no variants and no styles, an item with an empty name, and a
 * slot group with no slots at all.
 */
class LockerItemShapesTest {

    // One item, sent twice in one page, with a variant on each copy.
    private val REPEATED = """
    {"items":[
      {"templateId":"AthenaCharacter:character_lethalpoison",
       "variants":[{"channelTag":"Material","variantTag":"Lethal Poisons"}]},
      {"templateId":"AthenaCharacter:character_lethalpoison",
       "variants":[{"channelTag":"Clothing","variantTag":"Lethal Poisons"}]}
    ],"nextToken":null}
    """

    @Test
    fun anItemSentTwiceIsOneRowWithEveryStyle() {
        val transport = ShapeTransport(PartyResponse(200, REPEATED))

        val owned = LockerCatalog(shapeApi(transport)).all()

        assertEquals("one row for one item", 1, owned.size)
        assertEquals(
            listOf("Material", "Clothing"),
            owned.single().ownedVariants.map { it.channelTag as String }
        )
    }

    @Test
    fun theSamePageAnsweredTwiceIsStillOneRow() {
        val page = """{"items":[{"templateId":"AthenaDance:eid_breakboy"}],"nextToken":"same"}"""
        val transport = ShapeTransport(
            PartyResponse(200, page),
            PartyResponse(200, page),
            PartyResponse(200, page)
        )

        val owned = LockerCatalog(shapeApi(transport)).all()

        assertEquals(1, owned.size)
        assertEquals("AthenaDance:eid_breakboy", owned.single().templateId)
    }

    @Test
    fun anItemThatIsOnlyATemplateIdReadsWithNoStyles() {
        val page = LockerCatalog.parsePage("""{"items":[{"templateId":"AthenaPickaxe:pickaxe_id_stw01"}],"nextToken":null}""")

        val item = page.items.single()
        assertEquals("AthenaPickaxe:pickaxe_id_stw01", item.templateId)
        assertTrue("no variant is fine", item.ownedVariants.isEmpty())
    }

    @Test
    fun anItemWithNoTemplateIdFailsThePage() {
        val bodies = listOf(
            """{"items":[{"variants":[{"channel":"Material","owned":["x"]}]}],"nextToken":null}""",
            """{"items":[{"templateId":""}],"nextToken":null}"""
        )
        for (body in bodies) {
            try {
                LockerCatalog.parsePage(body)
                fail("an item without a template id was accepted: $body")
            } catch (e: LockerException) {
                assertEquals(LockerCatalog.PAGE_UNREADABLE, e.speakable)
            }
        }
    }

    // The profile shapes: no variants, no series, no styles, no added date.
    private val PROFILE = """
    {"profileChanges":[{"profile":{"items":{
      "1":{"templateId":"AthenaCharacter:character_lethalpoison","itemId":"guid-one",
           "attributes":{}},
      "2":{"templateId":"AthenaDance:eid_breakboy","itemId":"guid-two"},
      "3":{"templateId":"AthenaBackpack:backpack_sizetribe","itemId":"guid-three",
           "attributes":{"archived":true}},
      "4":{"templateId":"AthenaGlider:glider_plain","itemId":"guid-four",
           "variants":[{"channel":"Material","active":"A","owned":["A","B"]}]}
    }}}]}
    """

    @Test
    fun aProfileItemWithNoVariantsStylesOrDateIsKept() {
        val transport = ShapeTransport(PartyResponse(200, PROFILE))
        val profile = AthenaProfile(transport, { TOKEN }, ME)

        val items = profile.items()

        val plain = items.itemFor("AthenaCharacter:character_lethalpoison")!!
        assertEquals("guid-one", plain.itemId)
        assertFalse(plain.archived)
        assertTrue("no styles is fine", plain.variants.isEmpty())
        assertFalse(items.itemFor("AthenaDance:eid_breakboy")!!.archived)
        assertTrue("archived 1 reads as true", items.itemFor("AthenaBackpack:backpack_sizetribe")!!.archived)
        assertEquals(listOf("A", "B"), items.itemFor("AthenaGlider:glider_plain")!!.variants.single().owned)
    }

    @Test
    fun aSlotGroupWithNoSlotsSaysSoInsteadOfThrowingAnIndexError() {
        val ghost = LockerSlotKind("ghost", "Ghost", "CosmeticLoadout:LoadoutSchema_Ghost", emptyList(), "AthenaCharacter:")

        assertEquals(0, ghost.rows)
        assertEquals("", ghost.slotTemplate(0))
        assertEquals("", ghost.slotTemplate(9))
        assertEquals("", ghost.slotTemplate(-1))

        try {
            LockerGroup.EMPTY.changing(ghost, 0, "AthenaCharacter:character_lethalpoison", emptyList())
            fail("expected a LockerException")
        } catch (e: LockerException) {
            assertTrue(e.speakable, e.speakable.contains("no place in your loadout"))
        } catch (e: IllegalArgumentException) {
            fail("the app must not throw an index error: " + e.message)
        }
    }

    @Test
    fun duplicateTemplateIdsFoldIntoOneRowForStatusAndStyles() {
        val duplicate = """
        {"profileChanges":[{"profile":{"items":{
          "1":{"templateId":"AthenaCharacter:character_lethalpoison","itemId":"guid-one",
               "attributes":{"archived":false},
               "variants":[{"channel":"Material","active":"A","owned":["A","B"]}]},
          "2":{"templateId":"AthenaCharacter:character_lethalpoison","itemId":"guid-two",
               "attributes":{"archived":true},
               "variants":[
                 {"channel":"Material","active":"A","owned":["B","C"]},
                 {"channel":"Clothing","active":"X","owned":["X","Y"]}
               ]}
        }}}]}
        """
        val profile = AthenaProfile(ShapeTransport(PartyResponse(200, duplicate)), { TOKEN }, ME)

        val items = profile.items()

        assertEquals("both guids survive", 2, items.size)
        assertEquals(
            listOf("guid-one", "guid-two"),
            items.itemsFor("AthenaCharacter:character_lethalpoison").map { it.itemId }
        )
        val row = items.itemFor("AthenaCharacter:character_lethalpoison")!!
        assertEquals("the first guid is kept for one-id callers", "guid-one", row.itemId)
        assertTrue("the row is archived when any record is archived", row.archived)
        assertEquals(2, row.variants.size)
        assertEquals(
            listOf("A", "B", "C"),
            row.variants.first { it.channel == "Material" }.owned
        )
    }

    @Test
    fun anEmptySlotListStillReadsTheOtherSchemas() {
        val group = LockerGroup.parse("""{"loadouts":{}}""")

        LockerSlots.all.forEach { kind ->
            assertEquals("", group.equipped(kind, 0))
        }
    }
}
