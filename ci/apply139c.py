"""1.0.39 edits, part C: the one filter, quests, the level and the version."""
from pathlib import Path

APP = "app/src/main/java/com/fortnitecloudsync/"
UI = APP + "ui/"


def edit(path, pairs):
    file = Path(path)
    text = file.read_text()
    for old, new in pairs:
        count = text.count(old)
        assert count >= 1, f"{path}: no match for {old[:60]!r}"
        text = text.replace(old, new)
    file.write_text(text)


Path(APP + "data/FriendFilter.kt").write_text('''package com.fortnitecloudsync.data

import com.fortnitecloudsync.eosparties.Friend
import java.util.Locale

/**
 * The friends list, filtered by the words he types.
 *
 * The list is read once, on the Epic `eg1` token. The field only shortens what
 * is already held, so no keystroke sends a request, and an empty answer while
 * the list is still loading is never drawn as "no friend".
 */
object FriendFilter {

    /** The friends whose name holds [query], in name order. A blank query keeps all. */
    fun of(all: List<Friend>, query: String): List<Friend> {
        val wanted = query.trim()
        val kept = if (wanted.isEmpty()) {
            all
        } else {
            all.filter { it.displayName.contains(wanted, ignoreCase = true) }
        }
        return kept.sortedBy { it.displayName.lowercase(Locale.US) }
    }
}
''')

edit(UI + "MainViewModelParty.kt", [
    (
        '''    /** Filter the list already read: name order, and every friend when blank. */
    internal fun filterFriends(all: List<Friend>, query: String): List<Friend> {
        val wanted = query.trim()
        val kept = if (wanted.isEmpty()) {
            all
        } else {
            all.filter { it.displayName.contains(wanted, ignoreCase = true) }
        }
        return kept.sortedBy { it.displayName.lowercase(Locale.US) }
    }''',
        '''    /** Filter the list already read: name order, and every friend when blank. */
    internal fun filterFriends(all: List<Friend>, query: String): List<Friend> =
        FriendFilter.of(all, query)''',
    ),
])

edit(UI + "PartyExtras.kt", [
    (
        '''    private fun filtered(all: List<Friend>, query: String): List<Friend> {
        val wanted = query.trim()
        val kept = if (wanted.isEmpty()) {
            all
        } else {
            all.filter { it.displayName.contains(wanted, ignoreCase = true) }
        }
        return kept.sortedBy { it.displayName.lowercase() }
    }''',
        '''    private fun filtered(all: List<Friend>, query: String): List<Friend> =
        FriendFilter.of(all, query)''',
    ),
    (
        "import com.fortnitecloudsync.data.Session",
        "import com.fortnitecloudsync.data.FriendFilter\nimport com.fortnitecloudsync.data.Session",
    ),
])

edit(UI + "PassesViewModel.kt", [
    (
        "import com.fortnitecloudsync.data.Session",
        "import com.fortnitecloudsync.data.Session\nimport com.fortnitecloudsync.data.StatusLog",
    ),
    (
        "        entries = QuestCatalogue.entries(athena, { id -> text.cached(id) }, xp)",
        '''        entries = QuestCatalogue.entries(
            athena,
            { id -> text.cached(id) },
            xp,
            log = StatusLog::add,
            dropWithoutText = !textFailed
        )''',
    ),
])

edit(UI + "ProgressViewModel.kt", [
    (
        "import com.fortnitecloudsync.progress.progressLine",
        "import com.fortnitecloudsync.progress.progressLine\nimport com.fortnitecloudsync.progress.rowText",
    ),
    (
        "    private val text = QuestTextApi(transport)",
        "    private val text = QuestTextApi(transport, log = StatusLog::add)",
    ),
    (
        "            progress = fresh\n            StatusLog.add(",
        "            progress = fresh\n            withContext(Dispatchers.IO) { text.fetchAll() }\n            StatusLog.add(",
    ),
    (
        "                levelText = fresh.level?.let { ProgressText.level(it) }.orEmpty(),",
        "                levelText = (fresh.bookLevel ?: fresh.level)?.let { ProgressText.level(it) }.orEmpty(),",
    ),
    (
        '''    private fun lines(source: AthenaProgress): List<QuestLine> = source.orderedQuests().map { quest ->
        val words = text.cached(quest.templateId)
        QuestLine(
            templateId = quest.templateId,
            label = words?.name?.takeIf { it.isNotBlank() } ?: quest.templateId,
            progressText = quest.progressLine(words) ?: ProgressText.NOT_AVAILABLE,
            claimed = quest.claimed,
            description = words?.description.orEmpty(),
            expiry = quest.expiry.orEmpty()
        )
    }''',
        '''    private fun lines(source: AthenaProgress): List<QuestLine> =
        source.orderedQuests().mapNotNull { quest ->
            val words = text.cached(quest.templateId)
            val label = words?.rowText()
            if (label.isNullOrBlank()) {
                // No words in any of the three places. The row is left out and
                // the template id goes to the log, so it can be found.
                StatusLog.add(
                    "Quest text: no words for ${quest.templateId}, so the row is left out."
                )
                return@mapNotNull null
            }
            QuestLine(
                templateId = quest.templateId,
                label = label,
                progressText = quest.progressLine(words) ?: ProgressText.NOT_AVAILABLE,
                claimed = quest.claimed,
                description = words?.description.orEmpty(),
                expiry = quest.expiry.orEmpty()
            )
        }''',
    ),
])

edit("app/src/test/java/com/fortnitecloudsync/data/StatusLineTest.kt", [
    (
        'assertEquals("Zero Build, solo, no fill. Party of one. You are the leader.", line)',
        'assertEquals("Mode, Zero Build Solos no fill. Party of one. You are the leader.", line)',
    ),
    (
        'assertEquals("Zero Build, duo, fill on. Party of two. You are not the leader.", line)',
        'assertEquals("Mode, Zero Build Duos fill on. Party of two. You are not the leader.", line)',
    ),
    (
        'assertTrue(line.startsWith("Zero Build, squad, no fill."))',
        'assertTrue(line.startsWith("Mode, Zero Build Squads no fill."))',
    ),
    (
        'assertEquals("No party. Your usual mode is Blitz Royale, squad, fill on.", line)',
        'assertEquals("Mode, not in a party.", line)',
    ),
    (
        'assertTrue(line.startsWith("Blitz Royale, duo, no fill."))',
        'assertTrue(line.startsWith("Mode, Blitz Royale Duos no fill."))',
    ),
    (
        'assertTrue(PartyStatusLine.text(state, ME, UsualMode()).startsWith("Battle Royale, duo, no fill."))',
        'assertTrue(PartyStatusLine.text(state, ME, UsualMode()).startsWith("Mode, Battle Royale Duos no fill."))',
    ),
    (
        'assertTrue(line.startsWith("Reload, solo, no fill."))',
        'assertTrue(line.startsWith("Mode, not known from the party."))',
    ),
])

edit("app/src/test/java/com/fortnitecloudsync/data/AppSettingsTest.kt", [
    (
        '''            "No party. Your usual mode is Zero Build, solo, no fill.",
            PartyStatusLine.noParty(UsualMode(), Wording.SHORT)''',
        '''            "Mode, not in a party.",
            PartyStatusLine.noParty(UsualMode(), Wording.SHORT)''',
    ),
    (
        '''        assertEquals(
            "You are not in a party. Your usual mode is Blitz Royale, duo, fill on.",
            line
        )''',
        '''        assertEquals("Mode, not in a party.", line)''',
    ),
])

edit("app/src/test/java/com/fortnitecloudsync/data/BuildFeaturesTest.kt", [
    (
        'assertEquals("Zero Build, solo, no fill. Party of one. You are the leader.", line)',
        'assertEquals("Mode, Zero Build Solos no fill. Party of one. You are the leader.", line)',
    ),
])

edit("app/build.gradle.kts", [
    ("        versionCode = 40", "        versionCode = 41"),
    ('        versionName = "1.0.38"', '        versionName = "1.0.39"'),
])

print("apply139c: ok")
