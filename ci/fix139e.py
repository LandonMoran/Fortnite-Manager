from pathlib import Path

TEST = "kotlin-core/progress/src/test/kotlin/com/fortnitecloudsync/progress/QuestListTest.kt"
file = Path(TEST)
text = file.read_text()

old = '''            xp = mapOf("quest_s44_bp_br_c1_04" to 10_000)
        )
        assertEquals(298, entries.size)'''

new = '''            xp = mapOf("quest_s44_bp_br_c1_04" to 10_000),
            // This test is the profile, the filters and the rows. The one quest
            // with text here is the row it reads; the drop rule has its own test.
            dropWithoutText = false
        )
        assertEquals(298, entries.size)'''

count = text.count(old)
assert count == 1, count
file.write_text(text.replace(old, new))

print("fix139e: ok")
