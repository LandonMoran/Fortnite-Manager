package com.fortnitecloudsync.ui

import com.fortnitecloudsync.data.PassesUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Regression checks for the Audit 15 shell, party, notice and Fill findings. */
class Audit15ShellTest {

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
    fun finding_3_unknown_fill_dialog_offers_both_answers_and_keep_explains() {
        val modeTab = source("ui/ModeTabScreen.kt")
        val dialog = modeTab.substringAfter("internal fun FillDialog")
            .substringBefore("internal fun PrivacyDialog")
        assertTrue("unknown Fill does not get its own choice branch", dialog.contains("if (current == null)"))
        assertTrue("Fill on cannot be chosen directly", dialog.contains("onPick(Fill.ON)"))
        assertTrue("No fill cannot be chosen directly", dialog.contains("onPick(Fill.OFF)"))
        assertTrue("the Fill on choice has no spoken label", dialog.contains("Choose Fill on."))
        assertTrue("the No fill choice has no spoken label", dialog.contains("Choose No fill."))

        val shell = source("ui/MainViewModelShell.kt")
        val keep = shell.substringAfter("fun keepFill()").substringBefore("fun choosePrivacy")
        assertTrue("Keep does not explain that both answers stay available", keep.contains("FillForChange.CHOOSE"))
        assertFalse("Keep still points to the Home switch", keep.contains("FillForChange.MISSING"))
        assertFalse("Keep still depends on the Home switch visibility", keep.contains("fillControlVisible"))

        val screen = source("ui/ShellScreen.kt")
        assertTrue(
            "the dialog does not start from the live Fill, then the saved value",
            screen.contains("current = FillForChange.of(null, state.partyFill, state.usualMode.fill)")
        )
    }

    @Test
    fun finding_5_now_line_keeps_live_party_fill() {
        val shell = source("ui/MainViewModelShell.kt")
        val run = shell.substringAfter("internal fun runChange").substringBefore("private fun readBackNow")
        assertFalse("Now still uses the chosen Fill instead of the live party Fill", run.contains("now = now.copy(fill = chosenFill)"))
        assertTrue("Now does not speak the party state", run.contains("speak(ChangeVoice.now(now))"))
        assertTrue(
            "the read-back does not receive the chosen Fill",
            run.contains("readBackNow(modeName, target.code, team.key, chosenFill, privacy)")
        )
    }

    @Test
    fun finding_6_mode_change_checks_pause_before_speech_state_and_follow_up() {
        val shell = source("ui/MainViewModelShell.kt")
        val run = shell.substringAfter("internal fun runChange").substringBefore("private fun readBackNow")
        assertTrue("runChange does not capture the pause epoch", run.contains("val pauseAtStart = partyPauseEpoch()"))
        assertTrue("runChange does not capture the foreground state", run.contains("if (!partyShellInFront())"))
        assertTrue("runChange does not check foreground and pause throughout", run.contains("partyShellInFront() && partyPauseEpoch() == pauseAtStart"))
        assertTrue("runChange does not recheck after the delay", Regex("""delay\(1_200\)\s+if \(gen != sessionGeneration\) return@launchWithLoading\s+if \(!live\(\)\) return@launchWithLoading""").containsMatchIn(run))
        assertTrue("the runner abort ignores pause", run.contains("abort = { !live() }"))
        assertTrue("the read-back abort ignores pause", run.contains("!live()"))

        val after = shell.substringAfter("internal suspend fun afterModeSwitch")
        assertTrue("afterModeSwitch does not check the pause epoch", after.contains("val pauseAtStart = partyPauseEpoch()"))
        assertTrue("afterModeSwitch does not check the foreground", after.contains("partyShellInFront()"))
        val beforeWrite = after.substringBefore("_state.value = _state.value.copy(usualMode = usual")
        assertTrue("afterModeSwitch can write state while paused", beforeWrite.contains("if (!stillLive()) return"))
        val beforeRefresh = after.substringBefore("refreshPartyInternal()")
        assertTrue("afterModeSwitch can start a refresh while paused", beforeRefresh.contains("if (!stillLive()) return"))

        val party = source("ui/MainViewModelParty.kt")
        val refresh = party.substringAfter("internal suspend fun refreshPartyInternal")
            .substringBefore("private suspend fun watchPartyOnce")
        val start = refresh.substringBefore("val pauseAtStart = pauseEpoch")
        assertTrue("a party read that starts while paused is not refused", start.contains("if (!shellInFront) return"))
    }

    @Test
    fun finding_7_party_and_friend_actions_check_foreground_before_speech_and_state() {
        val settings = source("ui/MainViewModelAppSettings.kt")
        val leave = settings.substringAfter("fun leaveParty()")
        assertTrue("leaveParty does not check the foreground", leave.contains("!partyShellInFront()"))
        assertTrue(
            "leaveParty can still speak after pause",
            leave.substringBefore("speak(\"You left the party.\")").contains("!partyShellInFront()")
        )

        val actions = source("ui/MainViewModelPartyActions.kt")
        for (name in listOf("promoteMember", "kickMember")) {
            val body = actions.substringAfter("fun $name(").substringBefore("\n    fun ")
            assertTrue("$name does not check foreground after the API read", body.contains("!partyShellInFront()"))
            assertTrue(
                "$name can still say not in a party while paused",
                body.substringBefore("speak(\"You are not in a party.\")").contains("!partyShellInFront()")
            )
        }

        val party = source("ui/MainViewModelParty.kt")
        val friends = party.substringAfter("fun loadFriends()").substringBefore("private fun readFriends")
        assertTrue("loadFriends does not refuse to start while paused", friends.contains("if (!partyShellInFront()) return"))
        assertTrue("loadFriends does not check foreground and pause after awaits", friends.contains("partyShellInFront() && partyPauseEpoch() == pauseAtStart"))
        assertTrue(
            "loadFriends can still speak the read failure while paused",
            friends.substringBefore("speak(Friends.READ_FAILED)").contains("if (!live()) return@launch")
        )
        assertTrue(
            "loadFriends can still write the list while paused",
            friends.substringBefore("friendsLoaded = true").contains("if (!live()) return@launch")
        )
    }

    @Test
    fun finding_11_consecutive_speaks_are_combined_in_locker_and_shop() {
        val locker = source("ui/LockerViewModel.kt")
        val ensure = locker.substringAfter("private fun ensureSlotItems").substringBefore("fun tryAgain()")
        assertTrue("item read sentence is not combined with the preset sentence", ensure.contains("listOfNotNull(opening?.takeIf { it.isNotBlank() }, LockerWords.ITEMS_STARTED)"))
        assertFalse("ITEMS_STARTED is still spoken separately", locker.contains("speak(LockerWords.ITEMS_STARTED)"))
        assertTrue("the preset sentence is still spoken separately", locker.contains("ensureSlotItems(LockerSlots.byKey(open), opening = readLine)"))
        assertTrue("the style opening and ready sentences are still separate", locker.contains("speak(\"Opening the styles of \$name. \" + stylesReadySentence(name, choices.size))"))
        assertFalse("the style opening sentence is still spoken alone", locker.contains("speak(\"Opening the styles of \$name.\")\n"))

        val shop = source("ui/ShopViewModel.kt")
        val buy = shop.substringAfter("fun confirmBuy()").substringBefore("private fun restartOwnedRead")
        assertTrue(
            "buy sets skipBalanceSpeech after the outcome sentence",
            buy.contains("skipBalanceSpeech = true\n                    speak(result.sentence)")
        )
        val refund = shop.substringAfter("fun confirmRefund()").substringBefore("private fun restartOwnedRead", missingDelimiterValue = shop.substringAfter("fun confirmRefund()"))
        assertTrue(
            "refund sets skipBalanceSpeech after showHistory",
            refund.contains("skipBalanceSpeech = true\n                    showHistory()\n                    speak(purchase.refundedSentence)")
        )
        assertTrue(
            "refund outcome-unknown sets skipBalanceSpeech before showHistory",
            refund.contains("skipBalanceSpeech = true\n                        showHistory()")
        )
    }

    @Test
    fun finding_12_quests_notice_has_an_id_and_last_seen_guard() {
        val types = source("data/ProgressTypes.kt")
        assertTrue("PassesUiState has no quest notice id", types.contains("val questNoticeId: Long = 0L"))
        val passes = source("ui/PassesViewModel.kt")
        assertTrue("publishQuests still uses a separate quest notice counter", !passes.contains("questNoticeSeq"))
        assertTrue("publishQuests does not advance the quest notice id from the current state", passes.contains("current.questNoticeId + 1"))
        assertTrue("publishQuests does not update the state atomically", passes.contains("_state.update { current ->"))
        assertTrue("failedReadState does not advance the quest notice id", passes.contains("questNoticeId: Long = state.questNoticeId + 1"))
        val failed = PassesViewModel.failedReadState(
            PassesUiState(questNotice = PassesViewModel.QUEST_READ_FAILED, questNoticeId = 4L)
        )
        assertEquals(5L, failed.questNoticeId)
        assertEquals(PassesViewModel.QUEST_READ_FAILED, failed.questNotice)

        val quests = source("ui/QuestsScreen.kt")
        assertFalse("Quests still keys its effect by the notice text", quests.contains("LaunchedEffect(state.questNotice) {"))
        assertTrue("Quests has no last-seen notice guard", quests.contains("var lastQuestNoticeId by remember { mutableStateOf(state.questNoticeId) }"))
        assertTrue("Quests does not ignore an old notice", quests.contains("if (state.questNoticeId > lastQuestNoticeId)"))
        assertTrue("Quests does not record the seen notice", quests.contains("lastQuestNoticeId = state.questNoticeId"))
    }

    @Test
    fun finding_13_friend_requests_and_list_loads_track_their_own_pending_work() {
        val extras = source("ui/PartyExtras.kt")
        assertTrue("PartyExtras does not track the running operation", extras.contains("private enum class BusyOperation"))
        assertTrue("busyOperation is not reset with the account", extras.contains("busyOperation = null"))
        val load = extras.substringAfter("fun loadRequests()").substringBefore("private fun startRequestsLoad()")
        assertTrue("a running requests load still schedules a second one", load.contains("if (busyOperation != BusyOperation.REQUESTS) requestsLoadPending = true"))
        assertTrue("loadRequests does not clear and start a real load", load.contains("clearNotice()") && load.contains("startRequestsLoad()"))
        val open = extras.substringAfter("fun openList()").substringBefore("private fun startListLoad()")
        assertTrue("openList busy still skips silently", open.contains("if (busyOperation != BusyOperation.LIST) listLoadPending = true"))
        assertTrue("openList does not start the list load", open.contains("startListLoad()"))
        val drain = extras.substringAfter("private fun drainPendingRequestsLoad()").substringBefore("fun accept(")
        assertTrue("drain does not start a pending list load", drain.contains("if (listLoadPending)"))
        assertTrue("drain does not reset the list pending flag", drain.contains("listLoadPending = false"))
        assertTrue("drain does not keep the requests pending flag reset", drain.contains("requestsLoadPending = false"))
    }

    @Test
    fun finding_29_fill_switch_uses_state_description_and_not_off_when_unknown() {
        val modeTab = source("ui/ModeTabScreen.kt")
        val row = modeTab.substringAfter("internal fun FillSwitchRow").substringBefore("internal fun FillDialog")
        assertTrue("the Fill switch has no state description", row.contains("stateDescription = stateWord"))
        assertTrue("the Fill switch content description still includes the state", row.contains("contentDescription = FillSwitch.DESCRIPTION"))
        assertFalse("the Fill switch still prepends the state to its description", row.contains("val description = FillSwitch.state(fill) + \" \" + FillSwitch.DESCRIPTION"))
        assertTrue("unknown Fill is still enabled and reads as off", row.contains("val known = fill != null") && row.contains("enabled = enabled && known"))
        assertTrue("unknown Fill has no explicit state word", row.contains("null -> \"not read yet\""))

        val home = source("ui/HomeScreen.kt")
        assertTrue("Home does not use the shared Fill switch", home.contains("FillSwitchRow("))
    }
}
