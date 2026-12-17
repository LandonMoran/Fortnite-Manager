package com.fortnitecloudsync.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Regression checks for the Audit 12 findings and the two incomplete Audit 11 fixes. */
class Audit12FixesTest {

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
    fun finding_1_locker_and_shop_tokens_are_bound_to_the_account_and_generation() {
        val connect = repoSource("kotlin-core/locker/src/main/kotlin/com/fortnitecloudsync/locker/ConnectToken.kt")
        assertTrue(connect.contains("private var owner: String?"))
        assertTrue(connect.contains("private var generation = 0L"))
        assertTrue(connect.contains("if (generation != startGeneration || !isCurrent())"))
        assertTrue(connect.contains("if (mintSeq == ticket)"))
        assertTrue(connect.contains("if (!stored)"))

        val access = source("ui/LockerAccess.kt")
        assertTrue(access.contains("connect.validToken(epic, account, isCurrent)"))
        assertTrue(access.contains("connect.validToken(fresh, account, isCurrent)"))

        val shop = source("ui/ShopViewModel.kt")
        assertTrue(shop.contains("connect.validToken(epic, account) { gen == generation && request == ownedRequest }"))
        assertTrue(shop.contains("connect.validToken(fresh, account)"))

        val locker = source("ui/LockerViewModel.kt")
        assertTrue(locker.contains("access.token { gen == generation }"))
        assertTrue(locker.contains("access.renew(Session.freshEpicToken(), account) { !stale() }"))
    }

    @Test
    fun finding_2_session_keeper_clear_is_atomic_and_abandoned_is_set_under_the_lock() {
        val keeper = source("data/token/SessionKeeper.kt")
        assertTrue(keeper.contains("fun signOut(): Boolean = synchronized(tokenStoreLock)"))
        assertTrue(keeper.contains("private fun clearSavedIfCurrent("))
        assertTrue(keeper.contains("synchronized(tokenStoreLock) { abandoned.set(true) }"))
        assertTrue(keeper.contains("ClearOutcome.FAILED ->"))
        assertTrue(keeper.contains("ClearOutcome.ABANDONED ->"))
    }

    @Test
    fun finding_3_legacy_migration_rechecks_the_current_value_under_the_lock() {
        val store = source("data/token/SharedPreferencesTokenStore.kt")
        assertTrue(store.contains("private fun migratePlaintext(stored: String): String?"))
        assertTrue(store.contains("if (current != stored)"))
        assertTrue(store.contains("synchronized(tokenStoreLock)"))
    }

    @Test
    fun finding_4_device_key_clear_is_confirmed_and_retried_on_the_next_sign_in() {
        val key = source("data/token/DeviceKey.kt")
        assertTrue(key.contains("fun clear(): Boolean"))
        val encrypted = source("data/token/EncryptedDeviceKeyStore.kt")
        assertTrue(encrypted.contains("override fun clear(): Boolean"))
        assertTrue(encrypted.contains(".commit()"))
        val keeper = source("data/token/SessionKeeper.kt")
        assertTrue(keeper.contains("private var keyClearPending = false"))
        assertTrue(keeper.contains("val keyCleared = device.clear()"))
        assertTrue(keeper.contains("setKeyClearPending(true)"))
        assertTrue(keeper.contains("synchronized(tokenStoreLock) { signOutLocked().tokensCleared }"))
        assertTrue(keeper.contains("val cleared = result.tokensCleared && result.keyCleared"))
        val tokens = source("data/token/TokenStore.kt")
        assertTrue(tokens.contains("val deviceKeyClearPending: Boolean = false"))
        val prefs = source("data/token/SharedPreferencesTokenStore.kt")
        assertTrue(prefs.contains("\"deviceKeyClearPending\""))
        val forget = keeper.substringAfter("fun forgetDevice()").substringBefore("/** Restore")
        assertFalse("forgetDevice still clears the key separately", forget.contains("device.clear()"))
    }

    @Test
    fun finding_6_party_watch_never_restarts_while_paused() {
        val party = source("ui/MainViewModelParty.kt")
        assertTrue(party.contains("private var shellInFront = false"))
        val start = party.substringAfter("fun startPartyWatch()").substringBefore("fun stopPartyWatch()")
        assertTrue(start.contains("if (!shellInFront) return"))
        assertTrue(start.contains("lane.shell.tab != ShellTab.PARTY || !shellInFront"))
        val drain = party.substringAfter("private fun drainPendingPartyRefresh").substringBefore("internal suspend fun partyApi")
        assertTrue(drain.contains("if (!shellInFront)"))
        val resumed = party.substringAfter("fun shellResumed()").substringBefore("fun shellPaused()")
        assertTrue(resumed.contains("shellInFront = true"))
        val paused = party.substringAfter("fun shellPaused()").substringBefore("private suspend fun watchPartyOnce")
        assertTrue(paused.contains("shellInFront = false"))
    }

    @Test
    fun finding_7_party_link_switch_returns_a_truthful_failure_when_start_fails() {
        val switch = source("service/PartyLinkSwitch.kt")
        assertTrue(switch.contains("suspend fun start(): Boolean"))
        assertTrue(switch.contains("if (!started)"))
        assertTrue(switch.contains("return START_FAILED"))
        assertTrue(switch.contains("const val START_FAILED"))
        val settings = source("ui/MainViewModelAppSettings.kt")
        assertTrue(settings.contains("LinkService.start(getApplication())"))
    }

    @Test
    fun finding_8_quests_tab_has_refresh_and_the_watch_starts_after_a_failed_read() {
        val screen = source("ui/QuestsScreen.kt")
        assertTrue(screen.contains("onClick = actions.refresh"))
        assertTrue(screen.contains("Refresh your quests"))
        val passes = source("ui/PassesViewModel.kt")
        val count = Regex("""if \(watchOpen\) startQuestWatch\(\)""").findAll(passes).count()
        assertTrue("failed reads do not start the quest watch: $count", count >= 4)
    }

    @Test
    fun finding_9_and_10_shop_owned_reads_are_guarded_and_a_different_offer_stays_open() {
        val shop = source("ui/ShopViewModel.kt")
        assertTrue(shop.contains("private var ownedRequest = 0L"))
        assertTrue(shop.contains("val request = ++ownedRequest"))
        assertTrue(shop.contains("request != ownedRequest"))
        val reset = shop.substringAfter("fun reset()").substringBefore("fun load()")
        assertTrue(reset.contains("ownedRequest += 1"))
        val buy = shop.substringAfter("fun confirmBuy()").substringBefore("// Refunding")
        assertTrue(buy.contains("ownedRequest += 1"))
        assertTrue(buy.contains("if (_state.value.openOfferId == confirmed.offer.offerId)"))
        val refund = shop.substringAfter("fun confirmRefund()")
        assertTrue(refund.contains("ownedRequest += 1"))
    }

    @Test
    fun finding_11_fill_setting_does_not_guess_on_a_member_disagreement() {
        val line = source("data/StatusLine.kt")
        val fill = line.substringAfter("fun fillSetting(").substringBefore("private fun nestedFill")
        assertTrue(fill.contains("val direct = party.members"))
        assertTrue(fill.contains(".mapNotNull { fillWord(it) }"))
        assertTrue(fill.contains("if (direct.isNotEmpty())"))
        assertTrue(fill.contains("return direct.distinct().singleOrNull()"))
    }

    @Test
    fun finding_12_quest_text_store_keeps_stage_and_max_stage() {
        val store = repoSource("kotlin-core/progress/src/main/kotlin/com/fortnitecloudsync/progress/QuestTextStore.kt")
        assertTrue(store.contains("\"st\" to objective.stage"))
        assertTrue(store.contains("\"ms\" to objective.maxStage"))
        assertTrue(store.contains("stage = Numbers.int(objective[\"st\"])"))
        assertTrue(store.contains("maxStage = Numbers.int(objective[\"ms\"])"))
    }

    @Test
    fun finding_13_live_blitz_codes_are_blitz() {
        val countdown = repoSource("kotlin-core/presence/src/main/kotlin/com/fortnitecloudsync/presence/Countdown.kt")
        val blitz = countdown.indexOf("key.contains(\"forbiddenfruit\")")
        val noBuild = countdown.indexOf("key.contains(\"nobuildbr\")")
        assertTrue("Blitz is not checked before Zero Build", blitz >= 0 && noBuild > blitz)
    }

    @Test
    fun finding_14_missing_token_chat_sentence_matches_the_method() {
        val chat = repoSource("kotlin-core/partysocial/src/main/kotlin/com/fortnitecloudsync/partysocial/ChatApi.kt")
        assertTrue(chat.contains("method.equals(\"GET\", ignoreCase = true)"))
        assertTrue(chat.contains("I cannot send your message."))
    }

    @Test
    fun finding_15_quest_sentences_trim_trailing_periods() {
        val list = repoSource("kotlin-core/progress/src/main/kotlin/com/fortnitecloudsync/progress/QuestList.kt")
        assertTrue(list.contains(".trimEnd('.')"))
        assertTrue(list.contains("return \"\$head is complete.\""))
    }

    @Test
    fun finding_16_signed_out_session_check_is_settled() {
        val gate = source("ui/SessionGate.kt")
        val inactive = gate.substringAfter("if (!active)").substringBefore("return@LaunchedEffect")
        assertTrue(inactive.contains("signedOutSessionCheck(initialProof)"))
        assertTrue(gate.contains("SignInProof.NO_SIGN_IN, SignInProof.REJECTED -> SessionCheck(SignInProof.NO_SIGN_IN)"))
        assertTrue(gate.contains("SignInProof.UNREACHABLE -> SessionCheck(SignInProof.UNREACHABLE)"))
        assertTrue(gate.contains("SessionCheck()"))
        assertTrue(gate.contains("LaunchedEffect(active, attempt, initialProof)"))
    }

    @Test
    fun finding_17_live_updates_the_party_id_and_checks_the_member() {
        val live = repoSource("mode-launch/modelaunch/live.py")
        assertTrue(live.contains("def _party_id("))
        assertTrue(live.contains("party_id = _party_id(current, party_id)"))
        assertTrue(live.contains("if party is None or member is None or value is None or value != target:"))
    }

    @Test
    fun finding_18_progress_and_home_refresh_the_age_immediately() {
        val progress = source("ui/ProgressScreen.kt")
        assertTrue(
            Regex("""if \(!state\.loaded\) return@LaunchedEffect\s+actions\.refreshAge\(\)\s+while \(true\)""")
                .containsMatchIn(progress)
        )
        val home = source("ui/HomeScreen.kt")
        assertTrue(
            Regex("""if \(!progress\.loaded\) return@LaunchedEffect\s+progressActions\.refreshAge\(\)\s+while \(true\)""")
                .containsMatchIn(home)
        )
    }

    @Test
    fun audit11_fix1_keep_fill_honors_fill_only() {
        val shell = source("ui/MainViewModelShell.kt")
        val keep = shell.substringAfter("fun keepFill()").substringBefore("fun choosePrivacy")
        assertTrue(keep.contains("val pending = _state.value.shell.pendingChange ?: return"))
        assertTrue(keep.contains("if (pending.fillOnly)"))
        assertTrue(keep.contains("runChange(answered, privacy = null)"))
        assertTrue(keep.contains("fillControlVisible(_state.value)"))
    }

    @Test
    fun audit11_fix4_sprite_token_and_service_drop_old_account_work() {
        val token = repoSource("kotlin-core/sprites/src/main/kotlin/com/fortnitecloudsync/sprites/SpriteToken.kt")
        assertTrue(token.contains("isCurrent: () -> Boolean"))
        assertTrue(token.contains("if (!stored) throw SpriteException(null, SpritesText.NOT_SIGNED_IN)"))
        val service = repoSource("kotlin-core/sprites/src/main/kotlin/com/fortnitecloudsync/sprites/SpritesService.kt")
        assertTrue(service.contains("private val readGeneration = AtomicLong(0L)"))
        assertTrue(service.contains("readGeneration.incrementAndGet()"))
        assertTrue(service.contains("readGeneration.get() == readAt && isCurrent()"))
        val vm = source("ui/SpritesViewModel.kt")
        assertTrue(vm.contains("@Volatile"))
        assertTrue(vm.contains("service.read(epic, account) { gen == generation }"))
    }
}
