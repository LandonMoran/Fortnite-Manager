from pathlib import Path


def edit(path, pairs):
    file = Path(path)
    text = file.read_text()
    for old, new in pairs:
        count = text.count(old)
        assert count == 1, f"{path}: {count} for {old[:60]!r}"
        text = text.replace(old, new)
    file.write_text(text)


# The mode is its own sentence, then the fill: full sentences for TalkBack.
edit("app/src/main/java/com/fortnitecloudsync/data/StatusLine.kt", [
    (
        '''            Wording.SHORT ->
                "$mode ${fillWord(fill)}. ${partyWord(size)}. $leader"
            Wording.FRIENDLY ->
                "You are in a party. $mode ${fillWord(fill)}. " +
                    "${partyWord(size)}. $leader"''',
        '''            Wording.SHORT ->
                "$mode ${fillSentence(fill)}. ${partyWord(size)}. $leader"
            Wording.FRIENDLY ->
                "You are in a party. $mode ${fillSentence(fill)}. " +
                    "${partyWord(size)}. $leader"''',
    ),
    (
        '''    private fun fillWord(fill: Boolean): String = if (fill) "fill on" else "no fill"''',
        '''    private fun fillWord(fill: Boolean): String = if (fill) "fill on" else "no fill"

    /** `No fill` and `Fill on`: the start of a sentence. */
    private fun fillSentence(fill: Boolean): String =
        fillWord(fill).replaceFirstChar { it.uppercase(Locale.US) }''',
    ),
])

edit("app/src/test/java/com/fortnitecloudsync/data/StatusLineTest.kt", [
    (
        'assertEquals("Mode, Zero Build Solos no fill. Party of one. You are the leader.", line)',
        'assertEquals("Mode, Zero Build Solos. No fill. Party of one. You are the leader.", line)',
    ),
    (
        'assertEquals("Mode, Zero Build Duos fill on. Party of two. You are not the leader.", line)',
        'assertEquals("Mode, Zero Build Duos. Fill on. Party of two. You are not the leader.", line)',
    ),
    (
        'assertTrue(line.startsWith("Mode, Zero Build Squads no fill."))',
        'assertTrue(line.startsWith("Mode, Zero Build Squads. No fill."))',
    ),
    (
        'assertTrue(line.startsWith("Mode, Blitz Royale Duos no fill."))',
        'assertTrue(line.startsWith("Mode, Blitz Royale Duos. No fill."))',
    ),
    (
        'assertTrue(PartyStatusLine.text(state, ME, UsualMode()).startsWith("Mode, Battle Royale Duos no fill."))',
        'assertTrue(PartyStatusLine.text(state, ME, UsualMode()).startsWith("Mode, Battle Royale Duos. No fill."))',
    ),
])

edit("app/src/test/java/com/fortnitecloudsync/data/BuildFeaturesTest.kt", [
    (
        'assertEquals("Mode, Zero Build Solos no fill. Party of one. You are the leader.", line)',
        'assertEquals("Mode, Zero Build Solos. No fill. Party of one. You are the leader.", line)',
    ),
])

edit("app/src/test/java/com/fortnitecloudsync/ui/FriendsListTest.kt", [
    (
        '''        val all = listOf(kit, sam)
        assertEquals(listOf(sam, kit), FriendFilter.of(all, ""))''',
        '''        val all = listOf(sam, kit)
        assertEquals("Kit comes first by name", listOf(kit, sam), FriendFilter.of(all, ""))''',
    ),
])

print("fix139f: ok")
