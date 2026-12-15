package com.fortnitecloudsync.locker

import com.fortnitecloudsync.eosparties.Json
import com.fortnitecloudsync.eosparties.PartyRequest
import com.fortnitecloudsync.eosparties.PartyResponse
import com.fortnitecloudsync.eosparties.PartyTransport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

private const val ME = "0123456789abcdef0123456789abcdef"
private const val TOKEN = "connect-token"

private const val CHARACTER_ONLY = """
{"loadouts":{"CosmeticLoadout:LoadoutSchema_Character":{
 "loadoutSlots":[{"slotTemplate":"LoadoutSlot_Character","equippedItemId":"AthenaCharacter:character_lethalpoison",
 "itemCustomizations":[]}],"shuffleType":"DISABLED"}}}
"""

private class CallScripted(vararg answers: PartyResponse) : PartyTransport {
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
}

private fun callApi(transport: PartyTransport) = LockerApi(
    transport = transport,
    accessToken = { TOKEN },
    accountId = ME,
    newCorrelationId = { "correlation-id-for-test" }
)

class LockerCallsTest {

    @Test
    fun an_emote_goes_into_the_row_he_chose_and_the_other_five_stay_empty() {
        val transport = CallScripted(PartyResponse(200, CHARACTER_ONLY), PartyResponse(200, "{}"))
        LockerService(callApi(transport)).equip(LockerSlots.byKey("emotes")!!, 2, "AthenaDance:eid_breakboy")

        val body = transport.requests[1].body!!
        assertTrue(body.contains("\"CosmeticLoadout:LoadoutSchema_Emotes\""))
        val slots = (0..5).map { index ->
            val template = "LoadoutSlot_Emote_$index"
            val entry = Regex(
                "\\{\"slotTemplate\":\"$template\",\"equippedItemId\":\"([^\"]*)\""
            ).find(body)
            entry?.groupValues?.get(1)
        }
        assertEquals(listOf("", "", "AthenaDance:eid_breakboy", "", "", ""), slots)
        assertTrue("the character schema is not written", !body.contains("LoadoutSchema_Character"))
    }

    @Test
    fun paging_reads_every_page_and_waits_on_a_429_instead_of_failing() {
        val transport = CallScripted(
            PartyResponse(429, "{}", mapOf("Retry-After" to "1")),
            PartyResponse(200, "{\"items\":[{\"templateId\":\"AthenaCharacter:character_one\"}]," +
                "\"nextToken\":\"page2\"}"),
            PartyResponse(200, "{\"items\":[{\"templateId\":\"AthenaPickaxe:pickaxe_id_190_golfclub\"}]}")
        )
        val waits = mutableListOf<Long>()
        val catalog = LockerCatalog(callApi(transport), sleep = { waits.add(it) })

        val items = catalog.all()

        assertEquals(listOf("AthenaCharacter:character_one", "AthenaPickaxe:pickaxe_id_190_golfclub"),
            items.map { it.templateId })
        assertEquals(listOf(1_000L), waits)
        assertEquals(3, transport.requests.size)
        // The retry is the same page, and the second page names the token.
        assertEquals(transport.requests[0].url, transport.requests[1].url)
        assertTrue(transport.requests[2].url.endsWith("/cosmetic-data?limit=100&nextToken=page2"))
    }

    @Test
    fun a_429_that_never_clears_is_one_sentence() {
        val transport = CallScripted(*Array(8) { PartyResponse(429, "{}", mapOf("Retry-After" to "1")) })
        val catalog = LockerCatalog(callApi(transport), sleep = { })

        val failure = runCatching { catalog.all() }.exceptionOrNull()

        assertTrue(failure is LockerException)
        assertEquals(429, (failure as LockerException).status)
        assertEquals(LockerCatalog.MAX_RETRIES + 1, transport.requests.size)
    }

    @Test
    fun a_read_that_stops_at_the_page_limit_says_the_list_is_not_all_of_it() {
        // Every page names a next one, so the limit is the only reason to stop.
        val transport = CallScripted(
            *Array(LockerCatalog.MAX_PAGES) { index ->
                PartyResponse(
                    200,
                    "{\"items\":[{\"templateId\":\"AthenaCharacter:character_$index\"}]," +
                        "\"nextToken\":\"page${index + 1}\"}"
                )
            }
        )

        val read = LockerCatalog(callApi(transport), sleep = { }).read()

        assertTrue("the read is not marked partial", read.stoppedEarly)
        assertTrue("no sentence says the list is partial", read.notice.isNotBlank())
        assertEquals("the items that were read are kept", LockerCatalog.MAX_PAGES, read.items.size)
        assertEquals(LockerCatalog.MAX_PAGES, transport.requests.size)
        // The sentence is plain: no template id, no code and no file name.
        assertFalse(read.notice, read.notice.contains("_"))
        assertFalse(read.notice, read.notice.contains("Athena"))
        assertFalse(read.notice, read.notice.contains("HTTP"))
    }

    @Test
    fun a_read_that_reaches_the_last_page_is_whole_and_says_nothing() {
        val transport = CallScripted(
            PartyResponse(200, "{\"items\":[{\"templateId\":\"AthenaCharacter:character_one\"}]}")
        )

        val read = LockerCatalog(callApi(transport), sleep = { }).read()

        assertFalse(read.stoppedEarly)
        assertEquals("", read.notice)
        assertEquals(1, read.items.size)
    }

    @Test
    fun the_batch_unarchive_is_the_mcp_route_with_the_item_guids() {
        val transport = CallScripted(PartyResponse(200, "{}"))
        val profile = AthenaProfile(transport, { "eg1-token" }, ME, newCorrelationId = { "cid" })

        profile.unarchive(listOf("guid-one", "guid-two"))

        val request = transport.requests.single()
        assertEquals("POST", request.method)
        assertEquals(
            "https://fortnite-public-service-prod11.ol.epicgames.com/fortnite/api/game/v2/profile/" +
                "$ME/client/SetItemArchivedStatusBatch?profileId=athena&rvn=-1",
            request.url
        )
        assertEquals("{\"itemIds\":[\"guid-one\",\"guid-two\"],\"archived\":false}", request.body)
        assertEquals("Bearer eg1-token", request.headers["Authorization"])
        assertEquals("application/json", request.headers["Content-Type"])
    }

    @Test
    fun the_profile_is_found_by_template_id_and_lists_owned_styles() {
        val payload = Json.write(
            linkedMapOf<String, Any?>(
                "profileChanges" to listOf(
                    linkedMapOf<String, Any?>(
                        "profile" to linkedMapOf<String, Any?>(
                            "items" to linkedMapOf<String, Any?>(
                                "AthenaCharacter:character_lethalpoison" to linkedMapOf<String, Any?>(
                                    "templateId" to "AthenaCharacter:character_lethalpoison",
                                    "itemId" to "guid-one",
                                    "attributes" to linkedMapOf<String, Any?>("archived" to true),
                                    "variants" to listOf(
                                        linkedMapOf<String, Any?>(
                                            "channel" to "Material",
                                            "active" to "Lethal Poisons",
                                            "owned" to listOf("Lethal Poisons", "Frozen")
                                        )
                                    )
                                )
                            )
                        )
                    )
                )
            )
        )
        val transport = CallScripted(PartyResponse(200, payload))
        val items = AthenaProfile(transport, { "eg1-token" }, ME).items()

        // The map is keyed by the item guid now, so a duplicate template id keeps both ids.
        val item = items.itemFor("AthenaCharacter:character_lethalpoison")!!
        assertEquals("guid-one", item.itemId)
        assertTrue(item.archived)
        assertEquals(listOf("Lethal Poisons", "Frozen"), item.variants.single().owned)
        assertTrue(transport.requests.single().url.endsWith("/client/QueryProfile?profileId=athena&rvn=-1"))
    }

    @Test
    fun a_saved_preset_is_read_with_its_type_and_slot_list() {
        val transport = CallScripted(
            PartyResponse(
                200,
                """{"loadoutPresets":[{"loadoutType":"CosmeticLoadout:LoadoutSchema_Character",
                "presetIndex":0,"displayName":"Main look","loadoutSlots":[
                {"slotTemplate":"LoadoutSlot_Character","equippedItemId":"AthenaCharacter:character_skye",
                 "itemCustomizations":[]}]}],"activeLoadoutGroup":{}}"""
            )
        )
        val presets = LockerService(callApi(transport)).presets()

        val preset = presets.single()
        assertEquals("Main look", preset.shownName)
        assertEquals("CosmeticLoadout:LoadoutSchema_Character", preset.loadoutType)
        assertEquals("AthenaCharacter:character_skye", preset.slots.single().equippedItemId)
    }

    @Test
    fun every_slot_takes_one_item_type() {
        val expected = mapOf(
            "skin" to "AthenaCharacter:",
            "backbling" to "AthenaBackpack:",
            "pickaxe" to "AthenaPickaxe:",
            "glider" to "AthenaGlider:",
            "contrail" to "AthenaSkyDiveContrail:",
            "shoes" to "CosmeticShoes:",
            "aura" to "AthenaSparksAura:",
            "emotes" to "AthenaDance:",
            "wraps" to "AthenaItemWrap:",
            "jam" to "SparksSong:",
            "music" to "AthenaMusicPack:"
        )
        assertEquals(expected, LockerSlots.all.associate { it.key to it.itemType })
        val skin = LockerSlots.byKey("skin")!!
        assertTrue(skin.fits("AthenaCharacter:character_lethalpoison"))
        assertTrue(!skin.fits("AthenaBackpack:backpack_sizetribe"))
    }

    @Test
    fun a_name_is_the_cosmetics_real_name_and_never_its_file_name() {
        assertEquals("Switchstep", LockerName.tidy("AthenaDance:eid_breakboy"))
        assertEquals("Charlotte-Sensei", LockerName.tidy("AthenaCharacter:Character_LethalPoison"))
        assertEquals("Driver", LockerName.tidy("AthenaPickaxe:Pickaxe_ID_190_GolfClub"))
        assertEquals("Emote one", LockerName.slotLabel("LoadoutSlot_Emote_0"))
        assertEquals("Emote six", LockerName.slotLabel("LoadoutSlot_Emote_5"))
    }
}
