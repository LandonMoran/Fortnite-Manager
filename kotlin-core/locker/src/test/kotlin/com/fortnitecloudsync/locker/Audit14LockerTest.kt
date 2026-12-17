package com.fortnitecloudsync.locker

import com.fortnitecloudsync.eosparties.PartyRequest
import com.fortnitecloudsync.eosparties.PartyResponse
import com.fortnitecloudsync.eosparties.PartyTransport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

private const val AUDIT_ACCOUNT = "0123456789abcdef0123456789abcdef"

private class Audit14OneAnswer(private val answer: PartyResponse) : PartyTransport {
    override fun send(request: PartyRequest): PartyResponse = answer
}

private fun audit14Service(body: String) = LockerService(
    LockerApi(
        transport = Audit14OneAnswer(PartyResponse(200, body)),
        accessToken = { "connect-token" },
        accountId = AUDIT_ACCOUNT,
        newCorrelationId = { "correlation-id-for-test" }
    )
)

class Audit14LockerTest {

    @Test
    fun a_failure_with_no_status_still_says_the_service_sentence() {
        val read = CatalogRead(
            items = emptyList(),
            stoppedEarly = false,
            failedStatus = 0,
            pageUnreadable = false,
            failureSentence = "The locker service had a problem with reading what you own. Try again in a moment."
        )

        assertTrue(
            "the service sentence was lost: ${read.notice}",
            read.notice.contains("locker service had a problem")
        )
        assertEquals(
            "The locker service had a problem with reading what you own. Try again in a moment. " +
                "Your locker list may be short.",
            read.notice
        )
    }

    @Test
    fun a_missing_null_or_non_list_preset_field_is_a_failed_read() {
        for (body in listOf(
            "{}",
            """{"loadoutPresets":null}""",
            """{"loadoutPresets":{}}""",
            """{"loadoutPresets":"none"}""",
            """{"loadoutPresets":5}"""
        )) {
            val direct = runCatching { audit14Service(body).presets() }.exceptionOrNull()
            assertEquals(
                "direct read for $body",
                PresetWords.READ_FAILED,
                (direct as? LockerException)?.speakable
            )
            val grouped = runCatching { audit14Service(body).presetGroups() }.exceptionOrNull()
            assertEquals(
                "grouped read for $body",
                PresetWords.READ_FAILED,
                (grouped as? LockerException)?.speakable
            )
        }
    }

    @Test
    fun a_malformed_preset_entry_is_a_failed_read() {
        for (body in listOf(
            """{"loadoutPresets":[123]}""",
            """{"loadoutPresets":[{}]}""",
            """{"loadoutPresets":[{"loadoutType":"X","loadoutSlots":[123]}]}""",
            """{"loadoutPresets":[{"loadoutType":"X","loadoutSlots":[{"slotTemplate":"S","itemCustomizations":[123]}]}]}"""
        )) {
            assertEquals(
                "direct read for $body",
                PresetWords.READ_FAILED,
                (runCatching { audit14Service(body).presets() }.exceptionOrNull() as? LockerException)?.speakable
            )
            assertEquals(
                "grouped read for $body",
                PresetWords.READ_FAILED,
                (runCatching { audit14Service(body).presetGroups() }.exceptionOrNull() as? LockerException)?.speakable
            )
        }
    }

    @Test
    fun an_empty_preset_list_is_still_a_real_empty_answer() {
        assertEquals(emptyList<LockerPreset>(), audit14Service("""{"loadoutPresets":[]}""").presets())
    }
}
