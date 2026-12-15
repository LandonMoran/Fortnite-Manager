package com.fortnitecloudsync.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/**
 * Fill and privacy stay on the proved old party call: no live proof exists for
 * the internal v2 call shape, so the endpoint is not swapped.
 */
class PartyEndpointsUnchangedTest {

    private val partyId = "e5ebb42431c649b68887369cb5b3c3d4-60067245-default"

    @Test
    fun fill_still_uses_the_proved_party_patch() {
        val request = PartyFill.patchRequest(partyId, 5, "TOKEN", Fill.OFF)

        assertEquals(
            "https://party-service-prod.ol.epicgames.com/party/api/v1/Fortnite/parties/$partyId",
            request.url
        )
        assertFalse(request.url.contains("internal/v2"))
    }

    @Test
    fun privacy_still_uses_the_proved_party_patch() {
        val request = PartyPrivacy.patchRequest(
            partyId,
            5,
            "TOKEN",
            Joinability.INVITE_ONLY,
            InvitePermission.ANYONE
        )

        assertEquals(
            "https://party-service-prod.ol.epicgames.com/party/api/v1/Fortnite/parties/$partyId",
            request.url
        )
        assertFalse(request.url.contains("internal/v2"))
    }
}
