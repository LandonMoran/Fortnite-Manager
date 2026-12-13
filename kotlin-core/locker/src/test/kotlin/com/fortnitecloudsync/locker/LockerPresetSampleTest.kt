package com.fortnitecloudsync.locker

import com.fortnitecloudsync.eosparties.PartyResponse
import com.fortnitecloudsync.eosparties.PartyTransport
import com.fortnitecloudsync.eosparties.PartyRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

private const val SAMPLE = "/locker/locker-v4-sample.json"

private fun sample(): String =
    LockerPresetSampleTest::class.java.getResource(SAMPLE)!!.readText()

private class OneAnswer(private val answer: PartyResponse) : PartyTransport {
    override fun send(request: PartyRequest): PartyResponse = answer
}

private fun api(transport: PartyTransport) = LockerApi(
    transport = transport,
    accessToken = { "connect-token" },
    accountId = "0123456789abcdef0123456789abcdef",
    newCorrelationId = { "correlation-id-for-test" }
)

/**
 * The preset list, read from the real 200 body of
 * `GET /api/locker/v4/<deployment>/account/<account>/items`.
 *
 * The fixture keeps the body's shape and the values that matter: the type name,
 * `presetIndex` restarting per type, a `displayName` that holds the game's own
 * number, and the two presets that carry no name at all. Account ids are blank.
 */
class LockerPresetSampleTest {

    private val groups = LockerService(api(OneAnswer(PartyResponse(200, sample())))).presetGroups()

    @Test
    fun the_presets_are_grouped_by_their_own_type_with_a_readable_label() {
        assertEquals(listOf("Character", "Platform"), groups.map { it.label })
        assertEquals(listOf(3, 1), groups.map { it.presets.size })
        assertEquals(
            "CosmeticLoadout:LoadoutSchema_Character",
            groups.first().loadoutType
        )
    }

    @Test
    fun the_game_number_is_the_display_name_and_never_the_index() {
        val character = groups.first().presets
        assertEquals("PRESET 96", character[0].shownName)
        assertEquals("PRESET 2", character[1].shownName)
        // The reply's index is 1 and 2; the game's own names are 96 and 2, and the
        // game's name must win over any number built from the index.
        assertFalse(character[0].shownName.contains("Preset 2"))
    }

    @Test
    fun only_a_preset_with_no_name_falls_back_to_a_number_from_its_index() {
        val unnamed = groups.first().presets[2]
        assertEquals(14, unnamed.presetIndex)
        assertEquals("Preset 15", unnamed.shownName)
        assertTrue(groups.first().presets.count { it.displayName.isBlank() } == 1)
    }

    @Test
    fun the_count_is_said_with_the_number_of_presets_and_types() {
        assertEquals("4 presets, under 2 types.", PresetWords.countLine(groups))
    }

    @Test
    fun one_type_says_its_own_name_and_its_count() {
        assertEquals("Character, 3 presets.", PresetWords.groupLine(groups.first()))
        assertEquals("Platform, 1 preset.", PresetWords.groupLine(groups[1]))
    }

    @Test
    fun spaces_in_the_schema_name_are_read_as_words() {
        assertEquals(
            "Battle Royale",
            PresetWords.schemaLabel("CosmeticLoadout:LoadoutSchema_Battle_Royale")
        )
        // A type with nothing after the schema prefix has no name of its own.
        assertEquals("Loadout", PresetWords.schemaLabel("CosmeticLoadout:LoadoutSchema_"))
    }

    @Test
    fun a_read_that_fails_says_the_preset_list_could_not_be_read() {
        val failed = LockerService(api(OneAnswer(PartyResponse(401, """{"errorCode":"invalid_token"}"""))))
        val error = runCatching { failed.presetGroups() }.exceptionOrNull()
        val sentence = (error as? LockerException)?.speakable
        assertEquals(PresetWords.READ_FAILED, sentence)
        assertEquals("The preset list could not be read.", sentence)
    }

    @Test
    fun a_body_with_no_presets_says_the_game_has_none() {
        val empty = LockerService(api(OneAnswer(PartyResponse(200, """{"loadoutPresets":[]}"""))))
        assertEquals(emptyList<PresetGroup>(), empty.presetGroups())
        assertEquals("The game has no saved presets.", PresetWords.countLine(emptyList()))
    }
}
