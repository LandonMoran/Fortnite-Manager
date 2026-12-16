package com.fortnitecloudsync.locker

import com.fortnitecloudsync.eosparties.PartyRequest
import com.fortnitecloudsync.eosparties.PartyResponse
import com.fortnitecloudsync.eosparties.PartyTransport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

private const val TEST_ACCOUNT = "0123456789abcdef0123456789abcdef"
private const val TEST_TOKEN = "connect-token"

/** A present Character schema with only one of the seven required slots. */
private const val PARTIAL_CHARACTER = """
{"loadouts":{"CosmeticLoadout:LoadoutSchema_Character":{"loadoutSlots":[
 {"slotTemplate":"LoadoutSlot_Character","equippedItemId":"AthenaCharacter:character_lethalpoison","itemCustomizations":[]}
],"shuffleType":"DISABLED"}}}
"""

/** An empty present Character schema: the shape that used to wipe six slots. */
private const val EMPTY_CHARACTER = """
{"loadouts":{"CosmeticLoadout:LoadoutSchema_Character":{"loadoutSlots":[],"shuffleType":"DISABLED"}}}
"""

/** A Character schema with one malformed slot entry that parseAnswer skips. */
private const val MALFORMED_CHARACTER = """
{"loadouts":{"CosmeticLoadout:LoadoutSchema_Character":{"loadoutSlots":[
 {"equippedItemId":"AthenaCharacter:character_lethalpoison"},
 {"slotTemplate":"LoadoutSlot_Backpack","equippedItemId":"","itemCustomizations":[]}
],"shuffleType":"DISABLED"}}}
"""

private class SchemaScripted(private val body: String) : PartyTransport {
    val requests = mutableListOf<PartyRequest>()
    private var lastWrite: String? = null
    override fun send(request: PartyRequest): PartyResponse {
        requests.add(request)
        if (request.method == "PUT") lastWrite = request.body
        val echoed = lastWrite
        if (request.method == "GET" && echoed != null) return PartyResponse(200, echoed)
        return PartyResponse(200, body)
    }
    fun writes(): List<PartyRequest> = requests.filter { it.method == "PUT" }
}

private fun schemaService(transport: PartyTransport) = LockerService(
    LockerApi(
        transport = transport,
        accessToken = { TEST_TOKEN },
        accountId = TEST_ACCOUNT,
        newCorrelationId = { "correlation-id-for-test" }
    )
)

class PartialSchemaGuardTest {

    @Test
    fun a_partial_character_schema_is_refused_and_nothing_is_sent() {
        for (body in listOf(PARTIAL_CHARACTER, EMPTY_CHARACTER, MALFORMED_CHARACTER)) {
            val transport = SchemaScripted(body)
            try {
                schemaService(transport).equip(
                    LockerSlots.byKey("skin")!!,
                    0,
                    "AthenaCharacter:character_skye"
                )
                fail("a partial schema was written")
            } catch (e: LockerException) {
                assertEquals(LockerService.LOADOUT_NOT_LOADED, e.speakable)
            }
            assertTrue("a write went out for a partial schema", transport.writes().isEmpty())
        }
    }

    @Test
    fun an_absent_schema_is_rebuilt_with_every_known_template() {
        // A GET answer with no Character schema: the write must carry all seven slots.
        val transport = SchemaScripted("""{"loadouts":{}}""")
        schemaService(transport).equip(
            LockerSlots.byKey("skin")!!,
            0,
            "AthenaCharacter:character_skye"
        )
        val body = transport.writes().single().body.orEmpty()
        for (slot in LockerSlots.templatesFor(LockerSlots.CHARACTER_SCHEMA)) {
            assertTrue("missing slot $slot", body.contains("\"slotTemplate\":\"$slot\""))
        }
    }

    @Test
    fun the_platform_schema_requires_all_four_slots() {
        val partial = """{"loadouts":{"CosmeticLoadout:LoadoutSchema_Platform":{"loadoutSlots":[
            {"slotTemplate":"LoadoutSlot_LobbyMusic","equippedItemId":"AthenaMusicPack:musicpack_random","itemCustomizations":[]}
        ],"shuffleType":"DISABLED"}}}"""
        val transport = SchemaScripted(partial)
        try {
            schemaService(transport).equip(
                LockerSlots.lobbyMusic,
                0,
                "AthenaMusicPack:musicpack_001"
            )
            fail("a partial Platform schema was written")
        } catch (e: LockerException) {
            assertEquals(LockerService.LOADOUT_NOT_LOADED, e.speakable)
        }
        assertTrue(transport.writes().isEmpty())
    }
}
