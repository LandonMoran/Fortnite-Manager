package com.fortnitecloudsync.ui

import com.fortnitecloudsync.data.ChangeVoice
import com.fortnitecloudsync.data.Fill
import com.fortnitecloudsync.data.PartyNow
import com.fortnitecloudsync.data.PartyStatusLine
import com.fortnitecloudsync.data.SettingsSaveGuard
import com.fortnitecloudsync.eosparties.PartyInfo
import com.fortnitecloudsync.eosparties.PartyMember
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Regression checks for the Audit 14 app findings and the two extended PR #117 fixes. */
class Audit14FixesTest {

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
    fun finding_1_forget_failure_reports_the_key_and_launch_retries_the_clear() {
        val auth = source("ui/MainViewModelAuth.kt")
        val forget = auth.substringAfter("fun forgetDevice()").substringBefore("private var signOutKeepMessage")
        assertTrue(
            "forget failure must hand the not-removed sentence to logout",
            forget.contains("logout(keepMessage = SignInWords.DEVICE_KEY_NOT_REMOVED)")
        )
        assertFalse("forget failure still logs out silently", Regex("""logout\(\)""").containsMatchIn(forget))
        assertFalse(
            "the backwards comment is still there",
            forget.contains("The key was removed, but the saved sign-in could not be cleared")
        )
        val keeper = source("data/token/SessionKeeper.kt")
        assertTrue("launch does not retry a pending key clear", keeper.contains("retryPendingKeyClear()"))
        assertTrue(
            "the launch retry does not clear the key and its flag",
            keeper.contains("private fun retryPendingKeyClear()") &&
                keeper.contains("if (device.clear()) {")
        )
    }

    @Test
    fun finding_3_a_saved_refresh_success_resets_the_key_refusal() {
        val keeper = source("data/token/SessionKeeper.kt")
        val savedRefresh = keeper.substringAfter("val newAccess = field(response.body")
            .substringBefore("private fun epicTokenLocked")
        assertTrue(
            "saved refresh success does not reset the device key refusal",
            keeper.contains("device.clearRefused()")
        )
        assertTrue(
            "a network failure can still report the device key as dead",
            keeper.contains("val keyRefused = dead && device.refused") ||
                Regex("""(?s)val keyRefused = dead && device\.refused.*?!dead -> SIGN_IN_UNPROVED""")
                    .containsMatchIn(keeper)
        )
        assertTrue(savedRefresh.isNotEmpty() || keeper.contains("device.clearRefused()"))
    }

    @Test
    fun finding_5_solo_change_keeps_live_fill_only_for_now() {
        val shell = source("ui/MainViewModelShell.kt")
        assertFalse(
            "a Solo target still drops the live party Fill for the Now line",
            shell.contains("if (!pending.hasFillStep) now = now.copy(fill = null)")
        )
        assertTrue(
            "the read-back still receives pending.fill instead of chosenFill",
            shell.contains("readBackNow(modeName, target.code, team.key, chosenFill, privacy)")
        )
        val mode = source("data/ModeChange.kt")
        assertTrue(
            "Solo read-back still passes the party Fill to ChangeVoice",
            mode.contains("val voiceAfter = if (readbackSolo) effectiveAfter.copy(fill = null) else effectiveAfter")
        )
        val voice = source("data/ChangeVoice.kt")
        assertTrue(
            "ChangeVoice still speaks Fill for a Solo state with a known Fill",
            voice.contains("if (state.teamWord.isBlank() || isSoloState(state)) \"\" else fillPart(state.fill)")
        )
        assertEquals(
            "Now: Zero Build, Squad, fill on.",
            ChangeVoice.now(PartyNow("Zero Build", "Squad", fill = Fill.ON))
        )
        assertEquals(
            "Zero Build, Solo.",
            ChangeVoice.after(PartyNow("Zero Build", "Solo", fill = Fill.ON))
        )
    }

    @Test
    fun finding_8_nested_fill_reads_all_matchmaking_keys() {
        val me = "0f0e0d0c0b0a09080706050403020100"
        for ((key, wrapper) in listOf(
            "Default:MatchmakingData1_j" to "MatchmakingData1",
            "Default:MatchmakingData2_j" to "MatchmakingData2"
        )) {
            val nested =
                """{"$wrapper":{"islandSelection":{"island":{"MatchmakingSettingsV2":{"/Fortnite.com/Matchmaking:SquadFill":"Fill"}}}}}"""
            val info = PartyInfo(
                id = "party-1",
                leaderId = me,
                memberIds = listOf(me),
                chatConversationId = "",
                members = listOf(
                    PartyMember(
                        accountId = me,
                        displayName = "Player",
                        connections = emptyList(),
                        meta = mapOf(key to nested)
                    )
                ),
                meta = emptyMap()
            )
            assertEquals(
                "nested Fill in $key was not read",
                true,
                PartyStatusLine.fillSetting(info, me)
            )
        }
    }

    @Test
    fun finding_9_manual_sign_in_prefetches_mode_names() {
        val auth = source("ui/MainViewModelAuth.kt")
        assertTrue(
            "manual sign-in does not load mode names",
            Regex("""refreshPartyInternal\(\)\s+prefetchModeNames\(\)""").containsMatchIn(auth)
        )
    }

    @Test
    fun finding_10_log_updates_status_messages_atomically() {
        val fields = source("ui/MainViewModelFields.kt")
        val log = fields.substringAfter("internal fun log(message: String)").substringBefore("internal fun getFilenameFromUri")
        assertTrue("log does not update the state atomically", log.contains("_state.update { current ->"))
        assertTrue(
            "log does not append to the current state's lines",
            log.contains("StatusLines.append(current.statusMessages, entry)")
        )
        assertFalse("log still reads and writes the old list separately", log.contains("appendTo("))
        assertFalse("log still reads _state.value.statusMessages", log.contains("_state.value.statusMessages"))
    }

    @Test
    fun finding_11_passes_combines_two_failure_speeches() {
        val passes = source("ui/PassesViewModel.kt")
        assertTrue(
            "Passes still speaks catalogue and XP failures separately",
            passes.contains("CATALOGUE_FAILED.takeIf { season == null }") &&
                passes.contains("CATALOGUE_FAILED.takeIf { currentSeason == null }")
        )
        assertFalse(
            "two speak calls in a row still lose the first sentence",
            Regex("""if \(season == null\) \{\s+speak\(CATALOGUE_FAILED\)\s+\}""")
                .containsMatchIn(passes)
        )
        assertFalse(
            "the else branch still speaks two sentences in a row",
            passes.contains("if (currentSeason == null) speak(CATALOGUE_FAILED)\n                        if (xpFailed) speak(SeasonXpText.FAILED)")
        )
        assertEquals(2, Regex("""val notice = listOfNotNull\(""").findAll(passes).count())
    }

    @Test
    fun finding_12_old_notices_do_not_repeat_on_tab_reentry() {
        for (path in listOf(
            "ui/LockerScreen.kt",
            "ui/ShopScreen.kt",
            "ui/SpritesScreen.kt",
            "ui/ProgressScreen.kt"
        )) {
            val text = source(path)
            assertTrue("$path has no last-seen notice guard", text.contains("var lastNoticeId by remember { mutableStateOf(state.noticeId) }"))
            assertTrue("$path does not ignore an old notice", text.contains("if (state.noticeId > lastNoticeId)"))
            assertTrue("$path does not record the seen notice", text.contains("lastNoticeId = state.noticeId"))
        }
    }

    @Test
    fun finding_13_sign_in_retry_starts_the_page_again_when_the_url_is_blank() {
        val screen = source("ui/WebLoginScreen.kt")
        assertTrue("sign-in start is not shared", screen.contains("suspend fun startSignIn()"))
        assertTrue("sign-in start does not check an empty login URL", screen.contains("if (urls.loginUrl.isBlank())"))
        assertTrue(
            "a retry with no login URL does not start sign-in again",
            Regex("""if \(loginUrl\.isNotBlank\(\)\) \{\s+webView\.loadUrl\(loginUrl\)\s+\} else \{.*?startSignIn\(\)""", RegexOption.DOT_MATCHES_ALL)
                .containsMatchIn(screen)
        )
        assertTrue(
            "sign-in start does not show an error when it fails",
            screen.contains("banner = \"Epic's sign-in page did not open. Check your connection, then try again.\"")
        )
    }

    @Test
    fun finding_14_party_link_switch_sets_state_description_once() {
        val tab = source("ui/PartyTabScreen.kt")
        assertTrue("the switch does not set its own state description", tab.contains("stateDescription = stateWord"))
        assertFalse("the label still speaks the state twice", tab.contains("Party link, \$stateWord"))
        assertTrue(
            "the switch text still includes the state word",
            tab.contains("\"Party link. The connection notice stays in the notification shade.\"")
        )
    }

    @Test
    fun finding_15_friend_requests_clear_stale_notice_and_load_after_busy() {
        val extras = source("ui/PartyExtras.kt")
        val load = extras.substringAfter("fun loadRequests()").substringBefore("private fun startRequestsLoad()")
        assertTrue("opening friend requests does not clear a stale notice", load.contains("clearNotice()"))
        assertTrue("opening friend requests still skips a busy load", load.contains("requestsLoadPending = true"))
        assertTrue("the pending flag is not reset with the account", extras.contains("requestsLoadPending = false"))
        assertTrue(
            "a deferred load does not run after busy clears",
            extras.contains("private fun drainPendingRequestsLoad()") &&
                Regex("""drainPendingRequestsLoad\(\)""").findAll(extras).count() >= 5
        )
    }

    @Test
    fun finding_17_a_null_hash_says_the_file_could_not_be_checked() {
        val line = SettingsSaveGuard.notProven(null)
        assertTrue("the unknown-hash sentence does not say the file could not be checked: $line",
            line.contains("could not be checked"))
        assertFalse("the unknown-hash sentence still claims Epic holds no copy: $line",
            line.contains("holds no copy"))
        val held = SettingsSaveGuard.notProven("abc123")
        assertTrue("the known-hash sentence lost the hash: $held", held.contains("abc123"))
    }

    @Test
    fun finding_29_party_actions_check_the_foreground_before_speaking_or_writing() {
        val party = source("ui/MainViewModelParty.kt")
        for (name in listOf(
            "acceptInvite",
            "declineInvite",
            "acceptJoinRequest",
            "declineJoinRequest",
            "setFill",
            "setJoinability",
            "setInvitePermission"
        )) {
            val body = party.substringAfter("fun $name(").substringBefore("\n    fun ", missingDelimiterValue = party.substringAfter("fun $name("))
            assertTrue("$name does not check shellInFront", body.contains("shellInFront"))
        }
        val privacy = party.substringAfter("private suspend fun writePrivacy(").substringBefore("/** The joinability")
        assertTrue("writePrivacy does not check shellInFront", privacy.contains("shellInFront"))
        val api = party.substringAfter("internal suspend fun partyApi(").substringBefore("/**\n     * One party client")
        assertTrue("partyApi can still speak a token failure while paused", api.contains("if (!shellInFront) return null"))
        assertTrue("the foreground helper is missing", party.contains("internal fun partyShellInFront(): Boolean = shellInFront"))
        val actions = source("ui/MainViewModelPartyActions.kt")
        assertTrue(
            "party actions in the sibling class do not check the foreground",
            Regex("""!partyShellInFront\(\)""").findAll(actions).count() >= 9
        )
    }
}
