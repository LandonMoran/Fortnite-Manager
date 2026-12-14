package com.fortnitecloudsync.data

import com.fortnitecloud.discovery.ModeResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

private class MemorySettingsStore(var settings: AppSettings = AppSettings.DEFAULT) : AppSettingsStore {
    var writes = 0
    override fun read(): AppSettings = settings
    override fun write(settings: AppSettings) {
        this.settings = settings
        writes += 1
    }
}

class AppSettingsTest {

    @Test
    fun the_defaults_are_the_ones_he_starts_with() {
        val settings = AppSettings.DEFAULT
        assertTrue(settings.announceStatusOnOpen)
        assertEquals(ResultDetail.FULL, settings.resultDetail)
        assertEquals(10, settings.pageSize)
        assertFalse(settings.askBeforeSwitch)
        assertTrue(settings.announceJoinLeave)
        assertFalse(settings.vibrateOnSwitch)
        assertEquals(Wording.SHORT, settings.wording)
    }

    @Test
    fun every_setting_survives_a_save_and_a_load() {
        val written = AppSettings(
            announceStatusOnOpen = false,
            resultDetail = ResultDetail.NAME_ONLY,
            resultsPerPage = 20,
            askBeforeSwitch = true,
            announceJoinLeave = false,
            vibrateOnSwitch = true,
            wording = Wording.FRIENDLY
        )
        val loaded = AppSettings.from(written.toMap())
        assertEquals(written.toMap(), loaded.toMap())
        assertEquals(written.toMap().keys, loaded.stored)
    }

    @Test
    fun a_setting_he_never_saved_is_spoken_as_the_apps_default() {
        // A fresh install has an empty store, so no key is his own value yet.
        val fresh = AppSettings.from(emptyMap())
        assertFalse(fresh.isStored(AppSettings.PARTY_LINK))
        assertEquals("At its default, on", AppSettings.switchWord(fresh.partyLinkOn, stored = false))
        assertEquals(
            "At its default, off",
            AppSettings.switchWord(fresh.askBeforeSwitch, stored = false)
        )
        assertEquals(
            "Name, team size and players, at its default",
            AppSettings.choiceWord(fresh.resultDetail.spoken, current = true, stored = false)
        )

        // A value he saved is said as it is, with no default in front of it.
        val saved = AppSettings.from(mapOf(AppSettings.PARTY_LINK to "false"))
        assertTrue(saved.isStored(AppSettings.PARTY_LINK))
        assertFalse(saved.partyLinkOn)
        assertEquals("Off", AppSettings.switchWord(saved.partyLinkOn, stored = true))
        assertEquals(
            "Name, team size and players",
            AppSettings.choiceWord(saved.resultDetail.spoken, current = true, stored = true)
        )

        // A change made this session is his value, even before the next read.
        val changed = AppSettings(partyLinkOn = false)
        assertTrue(changed.isStored(AppSettings.PARTY_LINK))
        assertEquals(
            "Off",
            AppSettings.switchWord(
                changed.partyLinkOn,
                stored = changed.isStored(AppSettings.PARTY_LINK)
            )
        )
    }

    @Test
    fun the_file_the_editor_used_last_survives_a_save_and_a_load() {
        val written = AppSettings(settingsLastFile = "ClientSettingsXSX.Sav")
        assertEquals("ClientSettingsXSX.Sav", AppSettings.from(written.toMap()).settingsLastFile)
        assertEquals("", AppSettings.DEFAULT.settingsLastFile)
    }

    @Test
    fun an_unknown_or_broken_value_keeps_the_default() {
        val loaded = AppSettings.from(
            mapOf(
                AppSettings.RESULTS_PER_PAGE to "12",
                AppSettings.RESULT_DETAIL to "everything",
                AppSettings.ASK_BEFORE_SWITCH to "maybe"
            )
        )
        assertEquals(10, loaded.pageSize)
        assertEquals(ResultDetail.FULL, loaded.resultDetail)
        assertFalse(loaded.askBeforeSwitch)
    }

    @Test
    fun the_store_reads_back_what_it_wrote() {
        val store = MemorySettingsStore()
        val next = AppSettings(resultsPerPage = 5, wording = Wording.FRIENDLY, askBeforeSwitch = true)
        store.write(next)
        assertEquals(next, store.read())
        assertEquals(1, store.writes)
    }

    @Test
    fun a_name_only_result_says_only_the_name() {
        val result = ModeResult(code = "playlist_blitz", title = "Blitz Royale", teamSize = 1, maxPlayers = 32)
        assertEquals("Blitz Royale", SearchSpeech.text(result, ResultDetail.NAME_ONLY))
        assertTrue(
            SearchSpeech.text(result, ResultDetail.FULL)
                .startsWith("Blitz Royale, solo, 32 players")
        )
    }

    @Test
    fun the_list_stops_at_the_page_size_and_says_how_many_it_shows() {
        val results = (1..12).map { ModeResult(code = "code$it", title = "Mode $it") }
        assertEquals(5, SearchSpeech.page(results, 5).size)
        assertEquals("Showing 5 of 12 matches.", SearchSpeech.pageNote(5, 12))
        assertEquals("", SearchSpeech.pageNote(12, 12))
    }

    @Test
    fun a_join_and_a_leave_are_one_sentence_each() {
        val watch = PartyChanges()
        watch.observe(
            PartySnapshot(
                "me", "p", "a",
                listOf(PartyPerson("a", "Sam", null), PartyPerson("b", "Lee", null))
            )
        )
        assertEquals(
            listOf("Kit joined your party.", "Lee left your party."),
            watch.observe(
                PartySnapshot(
                    "me", "p", "a",
                    listOf(PartyPerson("a", "Sam", null), PartyPerson("c", "Kit", null))
                )
            )
        )
    }

    @Test
    fun no_change_says_nothing() {
        val watch = PartyChanges()
        val same = PartySnapshot("me", "p", "a", listOf(PartyPerson("a", "Sam", null)))
        watch.observe(same)
        assertTrue(watch.observe(same).isEmpty())
    }

    @Test
    fun the_short_wording_stays_exactly_as_it_was() {
        assertEquals(
            "Mode, not in a party.",
            PartyStatusLine.noParty(UsualMode(), Wording.SHORT)
        )
    }

    @Test
    fun the_friendly_wording_says_the_same_facts_in_its_own_words() {
        // The old line was the short one word for word, so the setting did
        // nothing when there was no party.
        val line = PartyStatusLine.noParty(UsualMode(teamKey = "duo", fill = true), Wording.FRIENDLY)
        assertEquals("You are not in a party. Join one and I will say the mode.", line)
        assertFalse("the friendly line is the short one again", line == PartyStatusLine.noParty(UsualMode(), Wording.SHORT))
        assertFalse("the usual mode was said as a live one", line.contains("Blitz") || line.contains("Duos"))
    }
}
