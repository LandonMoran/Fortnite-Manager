package com.fortnitecloudsync.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Source checks for the crash and hang sweep:
 * no main-thread SettingsDataStore blocking, startup IO, off-main locker cache,
 * unique lazy-row keys and no force unwraps in the app.
 */
class CrashSweepSourceTest {

    private fun repoRoot(): File {
        var folder: File? = File("").absoluteFile
        while (folder != null) {
            if (File(folder, "settings.gradle.kts").isFile) return folder
            folder = folder.parentFile
        }
        error("The repository root was not found")
    }

    private fun source(path: String): String =
        File(repoRoot(), "app/src/main/java/com/fortnitecloudsync/$path").readText()

    @Test
    fun settings_datastore_has_no_run_blocking_and_handles_corruption() {
        val store = source("data/SettingsDataStore.kt")
        assertFalse("SettingsDataStore blocks again", store.contains("runBlocking"))
        assertTrue("the corruption handler is missing", store.contains("ReplaceFileCorruptionHandler"))
        assertTrue("corruption recovery is not logged", store.contains("SessionLog.add"))
        assertTrue("unchanged writes are not skipped", store.contains("cache[full] == value"))
    }

    @Test
    fun main_activity_does_startup_on_io_and_installs_the_guard_first() {
        val main = source("MainActivity.kt")
        val guardAt = main.indexOf("installStartCrashGuard()")
        val contentAt = main.indexOf("setContent {")
        assertTrue("the crash guard is not installed", guardAt >= 0)
        assertTrue("the crash guard must be installed before the screen", guardAt < contentAt)
        assertTrue("startup is not on IO", main.contains("withContext(Dispatchers.IO)"))
        assertTrue("prepareStartup is not called", main.contains("prepareStartup(applicationContext)"))
        assertTrue("the crash trace is not shown", main.contains("CrashTrace.showOnNextLaunch(app)"))
        assertTrue("the crash trace is not recorded", main.contains("CrashTrace.record(this, error)"))
        assertTrue(
            "the crash trace is deleted before the Log screen opens",
            source("data/CrashTrace.kt").contains("fun acknowledge")
        )
        assertTrue(
            "the Log screen does not acknowledge the saved crash trace",
            source("ui/LogScreen.kt").contains("CrashTrace.acknowledge")
        )
        assertTrue(
            "a safe launch can relaunch itself again",
            main.contains("safeModeLaunch || StartFailure.hasCrashMarker(this)")
        )
        assertTrue("the start window is closed on a frame", main.contains("withFrameNanos"))

        val prepare = main.substringAfter("private suspend fun prepareStartup")
            .substringBefore("private fun installStartCrashGuard")
        assertTrue("settings are not preloaded on IO", prepare.contains("SettingsDataStore.preload(app)"))
        assertTrue("Session.configure is not in startup IO", prepare.contains("Session.configure(app)"))
        assertTrue("AppBackend.prepare is not in startup IO", prepare.contains("AppBackend.prepare(app)"))
        assertTrue(
            "BackupCleanupWorker.schedule is not in startup IO",
            prepare.contains("BackupCleanupWorker.schedule(app)")
        )
        assertTrue(
            "StartFailure.consumeSafeMode is not in startup IO",
            prepare.contains("StartFailure.consumeSafeMode(app)")
        )
    }

    @Test
    fun locker_cache_work_is_off_main_and_parses_safely() {
        val viewModel = source("ui/LockerViewModel.kt")
        val cache = source("ui/LockerCache.kt")
        assertTrue(
            "the locker cache is read on the main thread again",
            viewModel.contains("withContext(Dispatchers.IO) { cache.read(account) }")
        )
        assertTrue(
            "the locker cache is written on the main thread again",
            viewModel.contains("viewModelScope.launch(Dispatchers.IO) {\n            if (gen != generation || epoch != writeEpoch) return@launch\n            cache.write(account, value)")
        )
        assertTrue("the cache read failure is silent", cache.contains("The locker cache could not be read."))
        assertTrue("the cache write failure is silent", cache.contains("The locker cache could not be saved."))
    }

    @Test
    fun lazy_rows_have_unique_keys() {
        assertTrue(source("ui/ModeListScreen.kt").contains("key = { row -> rowKey(row) }"))
        assertTrue(source("ui/LockerScreen.kt").contains("\"row-\$position-\$label\""))
        assertTrue(source("ui/SettingsChoiceDialogs.kt").contains("\"choice-\$index-\" + choice.value"))
        assertTrue(
            source("ui/PartySectionRows.kt")
                .contains("itemsIndexed(state.partyMembers, key = { index, member ->")
        )
        assertTrue(
            source("ui/PartySectionRows.kt")
                .contains("itemsIndexed(state.invites, key = { index, invite ->")
        )
        assertTrue(
            source("ui/PartySectionRows.kt")
                .contains("itemsIndexed(state.joinRequests, key = { index, request ->")
        )
        assertTrue(
            source("ui/PartyChatSections.kt")
                .contains("chatRowKey(line.id, line.sender, index)")
        )
        assertTrue(source("ui/ModeTabScreen.kt").contains("itemsIndexed(shown, key = { index, result ->"))
        assertTrue(source("ui/PassesQuests.kt").contains("itemsIndexed(group.rows, key = { rowIndex, row ->"))
        assertTrue(source("ui/ShopRows.kt").contains("itemsIndexed(state.purchases, key = { index, purchase ->"))
        assertTrue(source("ui/ShopScreen.kt").contains("itemsIndexed(state.lines, key = { index, line ->"))
        assertTrue(source("ui/SettingsScreen.kt").contains("\"tab-\$index-\" + tab.name"))
        assertTrue(source("ui/SettingsScreen.kt").contains("\"file-\$index-\" + row.name"))
    }

    @Test
    fun no_ranked_row_or_force_unwrap_crashes() {
        val shell = source("ui/ShellActionWiring.kt")
        assertTrue("the ranked row still uses first()", shell.contains("rowsFor(game, mode).firstOrNull() ?: return"))
        assertFalse("the ranked row calls first() on an empty list", shell.contains("rowsFor(game, mode).first()"))

        val root = File(repoRoot(), "app/src/main/java/com/fortnitecloudsync")
        val forced = root.walkTopDown()
            .filter { it.isFile && it.name.endsWith(".kt") }
            .filter { it.readText().contains("!!") }
            .map { it.name }
            .toList()
        assertTrue("unsafe force unwraps remain: $forced", forced.isEmpty())
    }
}
