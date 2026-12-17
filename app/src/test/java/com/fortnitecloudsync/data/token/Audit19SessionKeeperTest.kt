package com.fortnitecloudsync.data.token

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Audit 19: a new account never inherits the previous account's refresh token. */
class Audit19SessionKeeperTest {

    private val oldAccount = "0123456789abcdef0123456789abcdef"
    private val newAccount = "fedcba9876543210fedcba9876543210"
    private val now = 1_700_000_000_000L

    private fun savedStore() = MemoryTokenStore(
        SavedTokens(
            accountId = oldAccount,
            epicAccessToken = "eg1~old",
            epicRefreshToken = "rt-old",
            epicExpiresAtMs = now + 60_000L,
            epicRefreshExpiresAtMs = now + 86_400_000L
        )
    )

    @Test
    fun a_new_account_without_a_refresh_token_fails_and_keeps_the_old_tokens() {
        val store = savedStore()
        val keeper = SessionKeeper(store, now = { now })

        assertFalse(
            "a new account with no refresh token must not save",
            keeper.saveSignIn("eg1~new", null, newAccount)
        )
        assertEquals("the old account id changed", oldAccount, store.read()?.accountId)
        assertEquals("the old access token changed", "eg1~old", store.read()?.epicAccessToken)
        assertEquals("the old refresh token changed", "rt-old", store.read()?.epicRefreshToken)
    }

    @Test
    fun the_same_account_may_keep_its_refresh_token_when_the_reply_omits_one() {
        val store = savedStore()
        val keeper = SessionKeeper(store, now = { now })

        assertTrue(keeper.saveSignIn("eg1~new", null, oldAccount))
        assertEquals(oldAccount, store.read()?.accountId)
        assertEquals("eg1~new", store.read()?.epicAccessToken)
        assertEquals("rt-old", store.read()?.epicRefreshToken)
    }

    @Test
    fun a_new_account_with_its_own_refresh_token_saves_both() {
        val store = savedStore()
        val keeper = SessionKeeper(store, now = { now })

        assertTrue(keeper.saveSignIn("eg1~new", "rt-new", newAccount))
        assertEquals(newAccount, store.read()?.accountId)
        assertEquals("rt-new", store.read()?.epicRefreshToken)
    }
}
