package com.fortnitecloudsync.data.token

import com.fortnitecloudsync.data.EpicRequest
import com.fortnitecloudsync.data.EpicResponse
import com.fortnitecloudsync.data.EpicTransport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Audit 19: a device key is never saved for another account, and a failed saved
 * sign-in keeps its own sentence instead of "Not signed in".
 */
class Audit19SocialTokenTest {

    private class Audit19TokenEpic(vararg answers: Pair<Int, String>) : EpicTransport {
        private val queue = answers.toMutableList()
        val requests = mutableListOf<EpicRequest>()

        override fun send(request: EpicRequest): EpicResponse {
            requests.add(request)
            val answer = if (queue.isEmpty()) 500 to "" else queue.removeAt(0)
            return EpicResponse(answer.first, answer.second)
        }
    }

    private fun source(path: String): String {
        val candidates = listOf(
            File("src/main/java/com/fortnitecloudsync/$path"),
            File("app/src/main/java/com/fortnitecloudsync/$path")
        )
        val file = candidates.firstOrNull { it.isFile }
        assertTrue("$path was not found", file != null)
        return file!!.readText()
    }

    @Test
    fun a_device_key_for_another_account_is_not_saved() {
        val account = "0123456789abcdef0123456789abcdef"
        val other = "fedcba9876543210fedcba9876543210"
        val clock = 1_700_000_000_000L
        val exchange = """{"code":"one-time-code"}"""
        val android = """{"access_token":"android-token","expires_in":7200}"""
        val createdOther =
            """{"deviceId":"dev-other","accountId":"$other","secret":"secret-other"}"""
        val store = MemoryTokenStore(
            SavedTokens(
                accountId = account,
                epicAccessToken = "eg1~old",
                epicRefreshToken = "rt-old",
                epicExpiresAtMs = clock + 7_200_000L,
                epicRefreshExpiresAtMs = clock + 86_400_000L
            )
        )
        val keys = MemoryDeviceKeyStore()
        val logs = mutableListOf<String>()
        // The create is retried once, so both attempts answer with the other account.
        val epic = Audit19TokenEpic(
            200 to exchange, 200 to android, 200 to createdOther,
            200 to exchange, 200 to android, 200 to createdOther
        )
        val session = DeviceKeySession(
            tokens = store,
            keys = keys,
            transport = epic,
            now = { clock },
            log = { logs.add(it) }
        )

        val saved = session.ensure("eg1~old", account, "rt-old")

        assertFalse("a key made for another account was accepted", saved)
        assertNull("the other account's key was saved", keys.read())
        assertTrue(logs.any { it.contains("another account") })
        assertEquals(SessionKeeper.DEVICE_KEY_FAILED, session.takeLine())
    }

    @Test
    fun a_failed_saved_sign_in_keeps_its_renewal_sentence_in_the_launch_token() {
        val renewal = "Your saved Epic sign-in is no longer valid. Sign in again."
        val transport = Audit19TokenEpic()
        val token = LaunchToken(
            savedToken = { null },
            transport = transport,
            signInFailure = { renewal }
        )

        assertNull(token.value())
        assertEquals(renewal, token.failure)
        assertTrue("nothing is sent without a saved sign-in", transport.requests.isEmpty())
    }

    @Test
    fun the_session_wires_the_renewal_sentence_into_the_launch_token() {
        val session = source("data/Session.kt")
        assertTrue(
            "the launch token does not ask whether a saved sign-in failed to renew",
            session.contains("signInFailure = { if (hasSignIn()) lastFailureSentence() else null }")
        )
    }
}
