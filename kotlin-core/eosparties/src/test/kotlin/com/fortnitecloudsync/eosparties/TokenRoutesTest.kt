package com.fortnitecloudsync.eosparties

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The two token routes in 1.0.62 were one route, and the party broke. These tests
 * fail on 1.0.62.
 */
class TokenRoutesTest {

    @Test
    fun thePartyAndTheLockerTakeDifferentRoutes() {
        assertEquals("/epic/oauth/v2/token", TokenRoutes.PARTY_PATH)
        assertEquals("/auth/v1/oauth/token", TokenRoutes.EOS_PATH)
        assertNotEquals(
            "the party and the locker must not share a route",
            TokenRoutes.PARTY_PATH,
            TokenRoutes.EOS_PATH
        )
        assertEquals("https://api.epicgames.dev/epic/oauth/v2/token", TokenRoutes.PARTY_TOKEN_URL)
        assertEquals("https://api.epicgames.dev/auth/v1/oauth/token", TokenRoutes.EOS_TOKEN_URL)
        assertEquals(
            "https://account-public-service-prod03.ol.epicgames.com/account/api/oauth/exchange",
            TokenRoutes.EXCHANGE_CODE_URL
        )
    }

    @Test
    fun thePartyTokenClientUsesThePartyRoute() {
        assertEquals(TokenRoutes.PARTY_PATH, EasToken.EAS_TOKEN_PATH)
        assertEquals(TokenRoutes.EXCHANGE_PATH, EasToken.EXCHANGE_PATH)
        assertEquals(TokenRoutes.ACCOUNT_BASE_URL, EasToken.DEFAULT_ACCOUNT_BASE_URL)
        assertEquals(TokenRoutes.EAS_BASE_URL, EasToken.DEFAULT_EAS_BASE_URL)
        assertNotEquals(
            "the party token is never built at the locker's route",
            TokenRoutes.EOS_PATH,
            EasToken.EAS_TOKEN_PATH
        )
    }

    @Test
    fun theLockerTokenClientUsesTheEosRoute() {
        // Read through the source, because the locker module owns the constant.
        val source = java.io.File(
            "../kotlin-core/locker/src/main/kotlin/com/fortnitecloudsync/locker/ConnectToken.kt"
        )
        if (!source.exists()) return
        val text = source.readText()
        assertTrue(
            "the locker token names the one route table",
            text.contains("TokenRoutes.EOS_PATH")
        )
        assertFalse(
            "the locker token must not name the party route",
            text.contains("TokenRoutes.PARTY_PATH")
        )
    }
}
