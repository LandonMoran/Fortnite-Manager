package com.fortnitecloudsync.ui

import com.fortnitecloudsync.data.Fill
import com.fortnitecloudsync.data.PartyTeamMemory
import com.fortnitecloudsync.data.rememberModeNamesFixture
import com.fortnitecloudsync.eosparties.PartyInfo
import com.fortnitecloudsync.eosparties.PartyState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

/** Regression checks for the Audit 10 party refresh and Fill findings. */
class Audit10PartyRefreshTest {

    private fun source(path: String): String {
        val candidates = listOf(
            File("src/main/java/com/fortnitecloudsync/$path"),
            File("app/src/main/java/com/fortnitecloudsync/$path")
        )
        val file = candidates.firstOrNull { it.isFile }
        assertTrue("$path was not found", file != null)
        return file!!.readText()
    }

    @Before
    fun rememberNames() {
        PartyTeamMemory.clear()
        rememberModeNamesFixture()
    }

    @Test
    fun party_tab_open_and_resume_announce_and_queue_while_reading() {
        val party = source("ui/MainViewModelParty.kt")
        assertTrue(
            "opening the Party tab or resuming still refreshes silently",
            party.contains("fun refreshParty(announce: Boolean = true)")
        )
        assertTrue(
            "a refresh during another read is not queued for the same session",
            party.contains("if (partyReadInFlight && partyReadGeneration == gen) {")
        )
        assertTrue(
            "a direct refreshPartyInternal call during a read is not queued",
            Regex("""internal suspend fun refreshPartyInternal\(announceResult: Boolean = false\) \{\s+val gen = sessionGeneration\s+if \(partyReadInFlight && partyReadGeneration == gen\) \{\s+pendingRefresh = true""")
                .containsMatchIn(party)
        )
        assertEquals(
            "the pending refresh must drain after both the normal read and the watch read",
            2,
            Regex("""drainPendingPartyRefresh\(gen\)""").findAll(party).count()
        )
        val shell = source("ui/MainViewModelShell.kt")
        val select = shell.substringAfter("fun selectTab(tab: ShellTab)")
            .substringBefore("fun cancelModeChoice")
        assertTrue(
            "opening the Party tab does not announce the refresh",
            select.contains("refreshParty(announce = true)")
        )
        val resumed = party.substringAfter("fun shellResumed()")
            .substringBefore("fun shellPaused()")
        assertTrue(
            "resuming the Party tab does not refresh and announce",
            resumed.contains("refreshParty(announce = true)")
        )
    }

    @Test
    fun solo_change_is_not_refused_for_unknown_fill_but_a_fill_step_still_is() {
        val shell = source("ui/MainViewModelShell.kt")
        val block = shell.substringAfter("val chosenFill = if (pending.hasFillStep) {")
            .substringBefore("// A privacy write")
        assertTrue(
            "only a change with a fill step may stop for an unknown Fill",
            block.contains("if (chosenFill == null && pending.hasFillStep) {")
        )
        assertFalse(
            "a solo change is still refused when Fill is unknown",
            Regex("""if \(chosenFill == null\) \{""").containsMatchIn(block)
        )
        assertTrue(
            "the missing-Fill sentence must point to the Fill control on Home",
            FillForChange.MISSING.contains("on Home")
        )
        assertFalse(
            "the Fill control is not on the Party tab",
            FillForChange.MISSING.contains("Party tab")
        )
    }

    @Test
    fun live_fill_is_kept_when_the_playlist_cannot_be_read() {
        val state = PartyState(
            party = PartyInfo(
                id = "party-id-1234",
                leaderId = "self",
                memberIds = listOf("self"),
                chatConversationId = "",
                members = emptyList(),
                meta = mapOf("Default:PreferredPrivacy_s" to "Fill")
            ),
            invites = emptyList(),
            joinRequests = emptyList()
        )
        assertNull("the record has no readable playlist", PartyFactsReader.of(state, "self"))
        assertEquals(Fill.ON, PartyFactsReader.fillOf(state, "self"))
        assertNull(PartyFactsReader.fillOf(null, "self"))

        val shell = source("ui/MainViewModelShell.kt")
        val note = shell.substringAfter("internal fun notePartyFacts")
            .substringBefore("}\n}", missingDelimiterValue = shell.substringAfter("internal fun notePartyFacts"))
        assertTrue(
            "notePartyFacts does not read live Fill when playlist facts are missing",
            note.contains("PartyFactsReader.fillOf(party, accountId)")
        )
        assertTrue(
            "notePartyFacts clears live Fill when playlist facts are unreadable",
            note.contains("partyFill = liveFill ?: _state.value.partyFill")
        )
    }
}
