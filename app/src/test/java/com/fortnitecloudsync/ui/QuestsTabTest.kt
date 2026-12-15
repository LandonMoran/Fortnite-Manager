package com.fortnitecloudsync.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The Quests tab holds the one quest list, whatever pass is open.
 *
 * Before, the quests were a section of the Battle Pass list that only showed
 * while the Battle Pass was the open pass. The Quests tab showed level and wins
 * instead, so the quests could not be reached at all.
 */
class QuestsTabTest {

    private fun file(name: String): String =
        repoFile("app/src/main/java/com/fortnitecloudsync/ui/$name").readText()

    private fun repoFile(path: String): File {
        var folder: File? = File(System.getProperty("user.dir"))
        var steps = 0
        while (folder != null && steps < 5) {
            val direct = File(folder, path)
            if (direct.isFile) return direct
            folder = folder.parentFile
            steps += 1
        }
        return File(path)
    }

    @Test
    fun the_quests_tab_shows_the_quest_list() {
        val shell = file("ShellScreen.kt")
        assertTrue(shell.contains("ShellTab.QUESTS -> QuestsTab(passes, passesActions)"))
        assertFalse(shell.contains("ShellTab.QUESTS -> ProgressTab"))

        val quests = file("QuestsScreen.kt")
        assertTrue(quests.contains("questsSection(state, actions)"))
        assertTrue(quests.contains("actions.questSectionOpened()"))
        assertTrue(quests.contains("actions.questSectionClosed()"))
    }

    @Test
    fun the_battle_pass_tab_no_longer_hides_the_quests() {
        val passes = file("PassesScreen.kt")
        assertFalse(passes.contains("questsSection("))
        assertFalse(passes.contains("battlePassOpen"))
    }
}
