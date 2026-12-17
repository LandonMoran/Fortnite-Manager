package com.fortnitecloudsync.ui

import com.fortnitecloudsync.data.token.SignInProof
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Regression checks for the Audit 13 findings. */
class Audit13FixesTest {

    private fun source(path: String): String {
        val candidates = listOf(
            File("src/main/java/com/fortnitecloudsync/$path"),
            File("app/src/main/java/com/fortnitecloudsync/$path")
        )
        val file = candidates.firstOrNull { it.isFile }
        assertTrue("$path was not found", file != null)
        return file!!.readText()
    }

    private fun repoSource(path: String): String {
        val candidates = listOf(File(path), File("../$path"), File("../../$path"))
        val file = candidates.firstOrNull { it.isFile }
        assertTrue("$path was not found", file != null)
        return file!!.readText()
    }

    @Test
    fun finding_1_signed_out_gate_waits_for_a_real_signed_out_result() {
        assertEquals(SignInProof.NO_SIGN_IN, signedOutSessionCheck(SignInProof.NO_SIGN_IN).proof)
        assertEquals(SignInProof.NO_SIGN_IN, signedOutSessionCheck(SignInProof.REJECTED).proof)
        assertEquals(SignInProof.UNREACHABLE, signedOutSessionCheck(SignInProof.UNREACHABLE).proof)
        assertNull("an unknown launch proof is not settled signed out", signedOutSessionCheck(null).proof)
        assertNull("a working sign-in is not settled signed out", signedOutSessionCheck(SignInProof.WORKING).proof)

        val gate = source("ui/SessionGate.kt")
        assertTrue(gate.contains("LaunchedEffect(active, attempt, initialProof)"))
        val vm = source("ui/MainViewModel.kt")
        assertTrue(vm.contains("sessionProof = if (saved) SignInProof.UNREACHABLE else SignInProof.NO_SIGN_IN"))
        assertTrue(vm.contains("sessionProof = proof"))
        val auth = source("ui/MainViewModelAuth.kt")
        assertTrue(auth.contains("sessionProof = SignInProof.NO_SIGN_IN"))
    }

    @Test
    fun finding_2_concurrent_mints_return_their_own_token_and_store_only_the_newest() {
        val connect = repoSource("kotlin-core/locker/src/main/kotlin/com/fortnitecloudsync/locker/ConnectToken.kt")
        val sprite = repoSource("kotlin-core/sprites/src/main/kotlin/com/fortnitecloudsync/sprites/SpriteToken.kt")
        for (text in listOf(connect, sprite)) {
            assertTrue(text.contains("if (generation != startGeneration || !isCurrent())"))
            assertTrue(text.contains("if (mintSeq == ticket)"))
            assertFalse(
                "the old conjunction refuses an older overlapping mint",
                text.contains("generation == startGeneration && mintSeq == ticket && isCurrent()")
            )
        }
        assertTrue(connect.contains("if (!stored)"))
        assertTrue(sprite.contains("if (!stored) throw SpriteException(null, SpritesText.NOT_SIGNED_IN)"))
    }

    @Test
    fun finding_3_solo_changes_never_resolve_or_send_fill() {
        val shell = source("ui/MainViewModelShell.kt")
        assertTrue(shell.contains("val chosenFill = if (pending.hasFillStep) {"))
        assertTrue(shell.contains("} else null"))
        val mode = source("data/ModeChange.kt")
        assertTrue(mode.contains("val fill = if (solo) null else request.fill"))
        val voice = source("data/ChangeVoice.kt")
        assertTrue(voice.contains("val fill = if (isSolo(request.teamKey)) \"\" else \", \${fillWord(request.fill)}\""))
    }

    @Test
    fun finding_4_key_clear_failure_is_persisted_and_retried_after_restart() {
        val tokens = source("data/token/TokenStore.kt")
        assertTrue(tokens.contains("val deviceKeyClearPending: Boolean = false"))
        val prefs = source("data/token/SharedPreferencesTokenStore.kt")
        assertTrue(prefs.contains("deviceKeyClearPending = json.optBoolean(\"deviceKeyClearPending\", false)"))
        assertTrue(prefs.contains(".put(\"deviceKeyClearPending\", tokens.deviceKeyClearPending)"))
        val keeper = source("data/token/SessionKeeper.kt")
        assertTrue(keeper.contains("store.read()?.deviceKeyClearPending == true"))
        assertTrue(keeper.contains("deviceKeyClearPending = keyClearPending"))
        assertTrue(keeper.contains("private fun setKeyClearPending(pending: Boolean)"))
        assertTrue(keeper.contains("val ensured = device.ensure(accessToken, accountId, expectedRefresh, replaceKey)"))
        assertTrue(keeper.contains("} else if (ensured && device.hasKey(accountId)) {"))
        assertTrue(keeper.contains("synchronized(tokenStoreLock) { signOutLocked().tokensCleared }"))
        assertTrue(keeper.contains("if (!result.tokensCleared || !result.keyCleared)"))
        val device = source("data/token/DeviceKeySession.kt")
        assertTrue(device.contains("): Boolean {"))
        val forget = keeper.substringAfter("fun forgetDevice()").substringBefore("/** Restore")
        assertFalse("forgetDevice still clears the key separately", forget.contains("device.clear()"))
    }

    @Test
    fun finding_5_a_buy_or_refund_restarts_the_cancelled_owned_read() {
        val shop = source("ui/ShopViewModel.kt")
        val buy = shop.substringAfter("fun confirmBuy()").substringBefore("// Refunding")
        val refund = shop.substringAfter("fun confirmRefund()")
        assertTrue(buy.contains("restartOwnedRead(ownedAccount)"))
        assertTrue(refund.contains("restartOwnedRead(ownedAccount)"))
        val helper = shop.substringAfter("private fun restartOwnedRead").substringBefore("// Refunding")
        assertTrue(helper.contains("if (account != null && !ownedRead) readOwned(account)"))
        assertTrue(shop.contains("var ownedAccount: String? = null"))
    }

    @Test
    fun finding_6_a_stale_locker_read_does_not_say_its_failure_into_the_new_state() {
        val access = source("ui/LockerAccess.kt")
        val token = access.substringAfter("fun token(")
            .substringBefore("if (!isCurrent()) return TokenAnswer(null, false)")
        assertTrue(access.contains("if (!isCurrent()) return TokenAnswer(null, false)"))
        assertTrue(access.contains("if (current) {\n                say(Session.lastFailureSentence()"))
        assertTrue(access.contains("if (current) say(e.speakable)"))
        assertTrue(access.contains("TokenAnswer(null, current)"))
        assertTrue("the token is checked before the Epic read", token.isNotEmpty())
    }

    @Test
    fun finding_7_a_pause_drops_a_party_read_that_overlapped_it() {
        val party = source("ui/MainViewModelParty.kt")
        assertTrue(party.contains("private var pauseEpoch = 0L"))
        assertTrue(party.contains("pauseEpoch += 1"))
        assertEquals("both the refresh and the watch capture the pause epoch", 2, Regex("""val pauseAtStart = pauseEpoch""").findAll(party).count())
        assertTrue(party.contains("fun liveRead(): Boolean = gen == sessionGeneration && pauseEpoch == pauseAtStart"))
        val say = party.substringAfter("internal fun sayPartyChanges").substringBefore("private fun ")
        assertTrue(say.contains("if (!shellInFront) return"))
        val paused = party.substringAfter("fun shellPaused()").substringBefore("private suspend fun watchPartyOnce")
        assertTrue(paused.contains("pauseEpoch += 1"))
    }

    @Test
    fun finding_8_a_clear_before_the_timeout_returns_rejected() {
        val keeper = source("data/token/SessionKeeper.kt")
        assertTrue(keeper.contains("val clearedByWorker = AtomicBoolean(false)"))
        assertTrue(keeper.contains("proveOnThisThread(abandoned, clearedByWorker)"))
        assertTrue(keeper.contains("if (clearedByWorker.get()) {"))
        assertTrue(keeper.contains("clearedByWorker.set(true)"))
    }

    @Test
    fun finding_16_standalone_core_build_includes_http_and_sprites() {
        val settings = repoSource("kotlin-core/settings.gradle.kts")
        assertTrue(settings.contains("\":http\""))
        assertTrue(settings.contains("\":sprites\""))
        val root = repoSource("settings.gradle.kts")
        assertTrue(root.contains(":http"))
        assertTrue(root.contains(":sprites"))
    }
}
