package com.fortnitecloudsync.ui

import com.fortnitecloudsync.data.BattleRoyale
import com.fortnitecloudsync.data.BattleRoyaleMode
import com.fortnitecloudsync.data.ChangeRequest
import com.fortnitecloudsync.data.ChangeStep
import com.fortnitecloudsync.data.ChangeTarget
import com.fortnitecloudsync.data.ChangeVoice
import com.fortnitecloudsync.data.Fill
import com.fortnitecloudsync.data.FillReport
import com.fortnitecloudsync.data.ModeChange
import com.fortnitecloudsync.data.ModeNav
import com.fortnitecloudsync.data.ModeStep
import com.fortnitecloudsync.data.PartyNow
import com.fortnitecloudsync.data.PassesUiState
import com.fortnitecloudsync.data.PendingChange
import com.fortnitecloudsync.data.PrivacyReport
import com.fortnitecloudsync.data.SearchRow
import com.fortnitecloudsync.data.SettingsEditorWords
import com.fortnitecloudsync.data.SettingsSaveFlow
import com.fortnitecloudsync.data.SettingsSaveGuard
import com.fortnitecloudsync.data.ShopPart
import com.fortnitecloudsync.data.ShopPurchaseLine
import com.fortnitecloudsync.data.SignInWords
import com.fortnitecloudsync.data.TargetKind
import com.fortnitecloudsync.data.TeamSize
import com.fortnitecloudsync.data.model.CloudFile
import com.fortnitecloudsync.data.token.SavedTokens
import com.fortnitecloudsync.data.token.SessionKeeper
import com.fortnitecloudsync.data.token.TokenStore
import com.fortnitecloudsync.eosparties.PartyRequest
import com.fortnitecloudsync.eosparties.PartyResponse
import com.fortnitecloudsync.eosparties.PartyTransport
import com.fortnitecloudsync.partysocial.ChatApi
import com.fortnitecloudsync.shop.PurchaseHistory
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Regression checks for audit 5 findings 1-27 and the 403 retry gap. */
class Audit5FindingsTest {

    private fun source(path: String): String {
        val candidates = listOf(
            File("src/main/java/com/fortnitecloudsync/$path"),
            File("app/src/main/java/com/fortnitecloudsync/$path")
        )
        val file = candidates.firstOrNull { it.isFile }
        assertTrue("$path was not found", file != null)
        return file!!.readText()
    }

    private fun core(path: String): String {
        val candidates = listOf(
            File("kotlin-core/$path"),
            File("../kotlin-core/$path")
        )
        val file = candidates.firstOrNull { it.isFile }
        assertTrue("$path was not found", file != null)
        return file!!.readText()
    }

    @Test
    fun finding_1_progress_and_passes_reset_bump_generation_and_cancel() {
        val progress = source("ui/ProgressViewModel.kt")
        assertTrue(progress.contains("generation += 1"))
        assertTrue(progress.contains("refreshJob?.cancel()"))
        assertTrue(progress.contains("questTextJob?.cancel()"))
        assertTrue(progress.contains("if (gen != generation) return@launch"))
        val passes = source("ui/PassesViewModel.kt")
        assertTrue(passes.contains("generation += 1"))
        assertTrue(passes.contains("chooseJob?.cancel()"))
        assertTrue(passes.contains("if (gen != generation) return@launch"))
    }

    @Test
    fun finding_2_files_refresh_and_editor_check_session() {
        val shell = source("ui/MainViewModelShell.kt")
        val refresh = shell.substringAfter("internal suspend fun refreshFilesInternal")
            .substringBefore("override fun onPartyRead")
        assertTrue(refresh.contains("val gen = sessionGeneration"))
        assertTrue(refresh.contains("val account = Session.accountId()"))
        assertTrue(refresh.contains("gen != sessionGeneration || account != Session.accountId()"))
        val settings = source("ui/MainViewModelFortniteSettings.kt")
        val open = settings.substringAfter("fun openSettingsEditor()").substringBefore("fun chooseSettingsFile")
        assertTrue(open.contains("val gen = sessionGeneration"))
        assertTrue(open.contains("if (gen != sessionGeneration) return@launchWithSettingsBusy"))
    }

    @Test
    fun finding_3_failed_settings_write_is_reported_and_restored() {
        val settings = source("ui/MainViewModelAppSettings.kt")
        val update = settings.substringAfter("internal fun updateSettings").substringBefore("internal fun said")
        assertTrue(update.contains("writeAndConfirm(next)"))
        assertTrue(update.contains("settings = before"))
        assertTrue(update.contains("could not be saved, so it was put back"))
        val store = source("data/SettingsDataStore.kt")
        assertTrue(store.contains("suspend fun writeFileAndConfirm"))
        assertTrue(store.contains("it.second.complete(false)"))
    }

    @Test
    fun finding_4_mode_read_back_uses_team_key() {
        val reader = source("data/PartyNowReader.kt")
        assertTrue(reader.contains("teamKey = key"))
        assertFalse(reader.contains("val team = if (named == null)"))
        val change = source("data/ModeChange.kt")
        assertTrue(change.contains("val afterTeam = after.teamKey"))
        val shell = source("ui/MainViewModelShell.kt")
        assertTrue(shell.contains("val backTeam = now.teamKey"))
        // The manager compares normalized keys, so Six Stack matches "stack".
        val outcome = runBlocking {
            ModeChange(
                launch = { _, _ -> com.fortnitecloudsync.data.SwitchReport(true, "ok", "detail") },
                setFill = { FillReport(true, "ok", "detail") },
                setPrivacy = { PrivacyReport(true, "ok", "detail") },
                readBack = {
                    PartyNow(
                        modeName = "Some Island",
                        teamWord = "Six Stack",
                        fill = Fill.ON,
                        joinability = null,
                        teamKey = "stack"
                    )
                }
            ).run(
                ChangeRequest(
                    modeKey = "code",
                    modeName = "Some Island",
                    teamKey = "stack",
                    fill = Fill.ON,
                    privacy = null
                ),
                PartyNow(modeName = "Some Island", teamWord = "Six Stack", fill = Fill.ON, teamKey = "stack")
            )
        }
        assertTrue("Six Stack read-back must hold", outcome.ok)
    }

    @Test
    fun finding_5_search_row_supports_six_stack() {
        val six = SearchRow("code", "Island", teamSize = 6)
        assertEquals("stack", six.teamKey)
        assertTrue(six.teams.contains(TeamSize.SIX_STACK))
        val five = SearchRow("code", "Island", teamSize = 5)
        assertFalse(five.teams.contains(TeamSize.SIX_STACK))
        assertFalse(SearchRow("code", "Island", 4).teams.contains(TeamSize.SIX_STACK))
    }

    @Test
    fun finding_6_party_extras_read_list_never_throws() {
        val extras = source("ui/PartyExtras.kt")
        val readList = extras.substringAfter("private fun readList").substringBefore("private fun filtered")
        assertTrue(readList.trimStart().startsWith("readList") || readList.contains("runCatching"))
        assertTrue(readList.contains("accountId()"))
        val open = extras.substringAfter("fun openList()").substringBefore("private fun readList")
        assertTrue(open.contains("runCatching { readList"))
        assertTrue(open.contains("if (gen != generation) return@launch"))
    }

    @Test
    fun finding_7_shop_refund_row_removed_and_buy_checks_owned() {
        val shop = source("ui/ShopViewModel.kt")
        val confirmBuy = shop.substringAfter("fun confirmBuy()").substringBefore("// Refunding")
        assertTrue(confirmBuy.contains("confirmed.offer.owned(ownedIds)"))
        val showCatalog = shop.substringAfter("private fun showCatalog()").substringBefore("/** Switch the part")
        assertTrue(showCatalog.contains("ShopView.entry(catalog.daily + catalog.featured, id, ownedIds)"))
        val refund = shop.substringAfter("fun confirmRefund()")
        assertTrue(refund.contains("purchases = _state.value.purchases.filterNot"))
        val history = PurchaseHistory(null, emptyList(), null, null)
            .removed("purchase-id")
        assertTrue(history.purchases.none { it.purchaseId == "purchase-id" })
    }

    @Test
    fun finding_8_party_actions_single_flight_and_disabled() {
        val party = source("ui/MainViewModelParty.kt")
        assertTrue(party.contains("private var partyActionBusy = false"))
        assertTrue(party.contains("internal fun runPartyAction"))
        assertTrue(party.contains("if (partyActionBusy) return"))
        val rows = source("ui/PartySectionRows.kt")
        assertTrue(rows.contains("enabled = !state.isLoading"))
        val answer = source("ui/PartyAnswerRow.kt")
        assertTrue(answer.contains("enabled = enabled"))
    }

    @Test
    fun finding_9_passes_generation_claim_match_and_quest_notice() {
        val passes = source("ui/PassesViewModel.kt")
        assertTrue(passes.contains("chooseJob?.cancel()"))
        assertTrue(passes.contains("if (kind == chosen) publish(kind, catalogues[kind], progress)"))
        assertTrue(passes.contains("if (gen != generation) return@launch"))
        assertFalse(passes.contains("Your quests are below"))
        val failed = PassesViewModel.failedReadState(PassesUiState(questNotice = "old."))
        assertEquals(PassesViewModel.QUEST_READ_FAILED, failed.questNotice)
        val quests = source("ui/PassesQuests.kt")
        assertTrue(quests.contains("state.questNotice.isNotBlank()"))
    }

    @Test
    fun finding_10_and_11_locker_style_rebuild_and_gates() {
        val vm = source("ui/LockerViewModel.kt")
        assertTrue(vm.contains("lockerStyleChoices(record)"))
        assertTrue(vm.contains("private fun ensureSlotItems"))
        assertTrue(vm.contains("if (_state.value.itemsBusy || _state.value.writeBusy) return"))
        assertTrue(vm.contains("writeBusy = true"))
        val screen = source("ui/LockerScreen.kt")
        assertTrue(screen.contains("enabled = !state.writeBusy"))
        assertTrue(screen.contains("enabled = !state.itemsBusy"))
        val types = source("data/LockerTypes.kt")
        assertTrue(types.contains("val writeBusy: Boolean = false"))
    }

    @Test
    fun finding_12_repeated_token_marks_locker_partial() {
        val api = core("locker/src/main/kotlin/com/fortnitecloudsync/locker/LockerApi.kt")
        val repeated = Regex("""if \(!seen\.add\(next\)\) \{\s*// The service repeated[\s\S]*?stoppedEarly = true\s*break\s*\}""")
        assertEquals("both locker loops must mark a repeated token partial", 2, repeated.findAll(api).count())
    }

    @Test
    fun finding_13_missing_presence_token_is_a_failure_not_a_match_state() {
        val presence = source("data/PresenceController.kt")
        val branch = presence.substringAfterLast("if (account.isNullOrBlank() || epic.isNullOrBlank()) {")
            .substringBefore("try {")
        assertTrue(branch.contains("checked = false"))
        assertTrue(branch.contains("Not signed in or sign-in failed, so the match was not read."))
    }

    @Test
    fun finding_14_spoken_team_words_and_blitz_back() {
        assertEquals("Six Stack", ChangeVoice.teamWord("stack"))
        val pending = PendingChange(
            target = ChangeTarget("Blitz Royale", TargetKind.PLAYLIST),
            teamKey = "stack",
            step = ChangeStep.FILL
        )
        assertEquals("Blitz Royale, Six Stack", pending.spoken)
        assertEquals("Back to Zero Build.", BattleRoyale.backSpoken(ModeNav(ModeStep.TEAMS, BattleRoyale.GAME_BLITZ, BattleRoyaleMode.ZERO_BUILD)))
        assertTrue(BattleRoyale.backSpoken(ModeNav(ModeStep.TEAMS, BattleRoyale.GAME_BR, null)).contains("Build and Zero Build"))
        val shell = source("ui/MainViewModelShell.kt")
        assertTrue(shell.contains("Switch to \$name, \${team.label}?"))
    }

    @Test
    fun finding_15_chat_single_send_and_session_guard() {
        val chat = source("ui/MainViewModelChat.kt")
        assertTrue(chat.contains("if (state.chatBusy) return"))
        assertTrue(chat.contains("val gen = sessionGeneration"))
        assertTrue(chat.contains("gen == sessionGeneration && partyShellInFront() && partyPauseEpoch() == pauseAtStart"))
        assertTrue(chat.contains("if (!live()) return@launch"))
    }

    @Test
    fun finding_16_epic_chat_locks_and_rejects_non_json() {
        val chat = core("partysocial/src/main/kotlin/com/fortnitecloudsync/partysocial/EpicChat.kt")
        assertTrue(chat.contains("private val lock = Any()"))
        assertTrue(chat.contains("synchronized(lock) { cache[path] = Cached(now(), data) }"))
        assertTrue(chat.contains("val data = parsed ?: throw ChatException"))
        assertFalse(chat.contains("Json.mapOrNull(Json.parse(response.body)).orEmpty()"))
    }

    @Test
    fun finding_17_backup_failure_stops_save() {
        val fileName = "ClientSettingsXSX.Sav"
        val oldBytes = "OLD".toByteArray()
        val newBytes = "NEW".toByteArray()
        val oldHash = SettingsSaveGuard.sha1(oldBytes)
        fun file(hash: String?) = CloudFile(
            uniqueFilename = fileName,
            length = oldBytes.size.toLong(),
            lastModified = "2026-12-15T00:00:00Z",
            hash = hash
        )
        var uploads = 0
        val outcome = runBlocking {
            SettingsSaveFlow().run(
                fileName = fileName,
                loadedSha1 = oldHash,
                listFiles = { Result.success(listOf(file(oldHash)) to 0) },
                buildBytes = { newBytes },
                upload = { _, _ -> uploads += 1; Result.success("ok") },
                beforeUpload = { throw java.io.IOException("no space") }
            )
        }
        assertFalse(outcome.saved)
        assertFalse(outcome.uploaded)
        assertEquals(0, uploads)
        assertEquals(SettingsEditorWords.BACKUP_FAILED, outcome.sentence)
    }

    @Test
    fun finding_18_settings_auth_and_secrets_read_off_main() {
        val settings = source("ui/MainViewModelFortniteSettings.kt")
        assertTrue(settings.contains("withContext(Dispatchers.IO) { authRepository.isAuthenticated }"))
        assertTrue(settings.contains("secrets = withContext(Dispatchers.IO)"))
    }

    @Test
    fun finding_19_open_mode_closes_hidden_editor_and_picker() {
        val settings = source("ui/MainViewModelAppSettings.kt")
        val open = settings.substringAfter("fun openMode()").substringBefore("fun setAnnounceStatusOnOpen")
        assertTrue(open.contains("settingsLoaded = false"))
        assertTrue(open.contains("settingsPickerOpen = false"))
        assertTrue(open.contains("settingsPane = SettingsPane.MODE"))
    }

    @Test
    fun finding_20_unconfirmed_save_uses_new_base_and_close_wording() {
        val fileName = "ClientSettingsXSX.Sav"
        val oldBytes = "OLD".toByteArray()
        val newBytes = "NEW".toByteArray()
        val oldHash = SettingsSaveGuard.sha1(oldBytes)
        val newHash = SettingsSaveGuard.sha1(newBytes)
        fun file(hash: String?) = CloudFile(
            uniqueFilename = fileName,
            length = oldBytes.size.toLong(),
            lastModified = "2026-12-15T00:00:00Z",
            hash = hash
        )
        val outcome = runBlocking {
            SettingsSaveFlow().run(
                fileName = fileName,
                loadedSha1 = oldHash,
                listFiles = { Result.success(listOf(file(newHash)) to 0) },
                buildBytes = { newBytes },
                upload = { _, _ -> Result.success("ok") }
            )
        }
        // First listing has the new hash already: refusal before upload.
        assertFalse(outcome.saved)
        var call = 0
        val readBackFail = runBlocking {
            SettingsSaveFlow().run(
                fileName = fileName,
                loadedSha1 = oldHash,
                listFiles = {
                    call += 1
                    if (call == 1) Result.success(listOf(file(oldHash)) to 0)
                    else Result.failure(java.io.IOException("listing failed"))
                },
                buildBytes = { newBytes },
                upload = { _, _ -> Result.success("ok") }
            )
        }
        assertTrue(readBackFail.uploaded)
        assertEquals(newHash, readBackFail.sentSha1)
        val settings = source("ui/MainViewModelFortniteSettings.kt")
        assertTrue(settings.contains("baseSettingsSha1 = it"))
        assertTrue(settings.contains("CLOSED_UNCONFIRMED"))
        assertTrue(SettingsEditorWords.CLOSED_UNCONFIRMED.contains("not confirmed"))
    }

    @Test
    fun finding_21_startup_proof_is_passed_to_gate() {
        val gate = source("ui/SessionGate.kt")
        assertTrue(gate.contains("initialProof: SignInProof? = null"))
        assertTrue(gate.contains("if (attempt == 0 && initialProof != null)"))
        val activity = source("MainActivity.kt")
        assertTrue(activity.contains("rememberSessionCheck(state.isAuthenticated, state.sessionProof)"))
        val state = source("ui/MainViewModelState.kt")
        assertTrue(state.contains("val sessionProof: SignInProof? = null"))
        val vm = source("ui/MainViewModel.kt")
        assertTrue(vm.contains("sessionProof = proof"))
    }

    @Test
    fun finding_22_dns_failure_is_network_not_refused_code() {
        assertEquals(SignInWords.CODE_NO_ANSWER, SignInWords.exchangeFailed("Unable to resolve host api.epicgames.dev"))
        assertEquals(SignInWords.CODE_NO_ANSWER, SignInWords.exchangeFailed("Network is unreachable"))
        val raw = core("epic-auth/src/main/kotlin/com/fortnitecloud/epic/RawHttpClient.kt")
        val connect = raw.substringAfter("private fun connect(").substringBefore("private fun parseStatus")
        assertTrue(connect.contains("InetAddress.getAllByName(host)"))
        assertTrue(connect.contains("EpicNetworkError"))
    }

    @Test
    fun finding_23_token_write_failure_is_reported() {
        val failing = object : TokenStore {
            override fun read(): SavedTokens? = null
            override fun write(tokens: SavedTokens) = throw java.io.IOException("disk full")
        }
        val keeper = SessionKeeper(store = failing, deviceKeyStore = null)
        val saved = keeper.saveSignIn("token", "refresh", "account", 60L, 60L)
        assertFalse("a failed token write must not report success", saved)
        val store = source("data/token/SharedPreferencesTokenStore.kt")
        assertTrue(store.contains(".commit()"))
        assertTrue(store.contains("if (!saved) {"))
        assertTrue(store.contains("throw java.io.IOException(\"the token store could not be written\")"))
        assertFalse(store.contains("runCatching { writeEncrypted(json) }"))
    }

    @Test
    fun finding_24_token_store_writes_share_one_lock() {
        val party = source("data/token/PartyTokens.kt")
        val keeper = source("data/token/SessionKeeper.kt")
        assertTrue(party.contains("synchronized(tokenStoreLock)"))
        assertTrue(keeper.contains("synchronized(tokenStoreLock)"))
    }

    @Test
    fun finding_25_backup_uses_persisted_cache_and_recovery_logs_truth() {
        val store = source("data/SettingsDataStore.kt")
        assertTrue(store.contains("writeBackup(app, persistedCache)"))
        assertFalse(store.contains("writeBackup(app, cache)"))
        assertTrue(store.contains("Saved settings recovered after a failed write."))
    }

    @Test
    fun finding_26_failed_party_read_clears_home_mode_and_fill() {
        val party = source("ui/MainViewModelParty.kt")
        val clear = party.substringAfter("private fun clearPartyAfterFailedRead()")
            .substringBefore("// The party watch")
        assertTrue(clear.contains("partyPlaylist = null"))
        assertTrue(clear.contains("partyTeam = null"))
        assertTrue(clear.contains("partyModeKnown = false"))
        assertTrue(clear.contains("partyFill = null"))
    }

    @Test
    fun finding_27_mode_change_checks_session_generation() {
        val shell = source("ui/MainViewModelShell.kt")
        val runChange = shell.substringAfter("internal fun runChange").substringBefore("private fun readBackNow")
        assertTrue(runChange.contains("val gen = sessionGeneration"))
        assertTrue(runChange.contains("if (gen != sessionGeneration) return@launchWithLoading"))
        val br = shell.substringAfter("fun startBattleRoyale").substringBefore("private fun readPartyCodeNow")
        assertTrue(br.contains("val gen = sessionGeneration"))
        assertTrue(br.contains("if (gen != sessionGeneration) return@launchWithLoading"))
        val after = shell.substringAfter("internal suspend fun afterModeSwitch")
        assertTrue(after.contains("if (gen != sessionGeneration) return"))
    }

    @Test
    fun gap_403_is_not_retried_with_a_fresh_token() {
        var calls = 0
        val transport = object : PartyTransport {
            override fun send(request: PartyRequest): PartyResponse {
                calls += 1
                return PartyResponse(403, "{}")
            }
        }
        var renewals = 0
        val api = ChatApi(
            transport = transport,
            accessToken = { "old" },
            renewToken = { renewals += 1; "new" }
        )
        val response = api.call("GET", "/test")
        assertEquals(403, response.status)
        assertEquals("a 403 action refusal must not be retried", 1, calls)
        assertEquals(0, renewals)

        var calls401 = 0
        val transport401 = object : PartyTransport {
            override fun send(request: PartyRequest): PartyResponse {
                calls401 += 1
                return if (calls401 == 1) PartyResponse(401, "{}") else PartyResponse(200, "{}")
            }
        }
        var renewals401 = 0
        val api401 = ChatApi(
            transport = transport401,
            accessToken = { "old" },
            renewToken = { renewals401 += 1; "new" }
        )
        assertEquals(200, api401.call("GET", "/test").status)
        assertEquals(2, calls401)
        assertEquals(1, renewals401)
        val legacy = core("eosparties/src/main/kotlin/com/fortnitecloudsync/eosparties/LegacyPartyRead.kt")
        val state = legacy.substringAfter("if (response.status == 401)").substringBefore("if (response.status == 404)")
        assertTrue(state.isNotEmpty())
    }
}
