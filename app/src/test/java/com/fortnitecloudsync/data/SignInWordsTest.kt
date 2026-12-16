package com.fortnitecloudsync.data

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The words a failure is said with.
 *
 * A refusal from Epic is never called a connection problem: the first needs a
 * new sign-in, the second needs a better connection, and he can only act on it
 * if the sentence is true.
 */
class SignInWordsTest {

    @Test
    fun a_400_from_the_exchange_is_a_refusal() {
        val message =
            "Authentication failed: 400\nError: invalid_grant " +
                "[errors.com.epicgames.account.oauth.exchange_code_not_found]"
        assertEquals(SignInWords.CODE_REFUSED, SignInWords.exchangeFailed(message))
    }

    @Test
    fun a_missing_token_from_the_exchange_is_a_refusal() {
        assertEquals(
            SignInWords.CODE_REFUSED,
            SignInWords.exchangeFailed("Authentication failed: Missing token or account ID")
        )
    }

    @Test
    fun a_network_error_keeps_the_connection_words() {
        val message = "The sign-in request failed: could not connect to " +
            "account-public-service-prod03.ol.epicgames.com:443"
        assertEquals(SignInWords.CODE_NO_ANSWER, SignInWords.exchangeFailed(message))
    }

    @Test
    fun an_empty_message_is_a_refusal() {
        assertEquals(SignInWords.CODE_REFUSED, SignInWords.exchangeFailed(""))
    }

    @Test
    fun a_200_html_answer_is_unreadable_not_a_refused_code() {
        assertEquals(
            SignInWords.UNREADABLE,
            SignInWords.exchangeFailed("Epic sent an answer the app could not read. Try again.")
        )
        assertEquals(
            SignInWords.UNREADABLE,
            SignInWords.exchangeFailed("Epic's token answer was not a JSON object")
        )
        assertEquals(
            SignInWords.UNREADABLE,
            SignInWords.exchangeFailed("com.google.gson.stream.MalformedJsonException: Use JsonReader")
        )
    }

    @Test
    fun a_profile_refusal_says_epic_refused() {
        assertEquals(
            SignInWords.REFUSED,
            SignInWords.profileFailure(refused = true, unreadable = false)
        )
    }

    @Test
    fun a_profile_with_no_answer_says_the_connection() {
        assertEquals(
            SignInWords.PROFILE_NO_ANSWER,
            SignInWords.profileFailure(refused = false, unreadable = false)
        )
    }

    @Test
    fun a_profile_403_is_not_a_sign_in_problem() {
        val sentence = SignInWords.profileFailure(
            refused = false,
            unreadable = false,
            forbidden = true
        )
        assertEquals(SignInWords.PROFILE_FORBIDDEN, sentence)
        assertEquals(false, sentence.contains("Sign in again"))
    }

    @Test
    fun the_three_settings_lines_are_short_and_plain() {
        assertEquals("Signed in.", SignInWords.SIGNED_IN)
        assertEquals("Not signed in.", SignInWords.NOT_SIGNED_IN)
        assertEquals("Sign-in expired.", SignInWords.EXPIRED)
    }
}
