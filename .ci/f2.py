"""1.0.37, part C2: the other reading tests and the shared count line."""

from pathlib import Path


def sub(path, old, new):
    p = Path(path)
    text = p.read_text(encoding="utf-8")
    count = text.count(old)
    assert count == 1, f"{path}: expected 1 match, found {count}"
    p.write_text(text.replace(old, new), encoding="utf-8")


sub(
    "app/src/testDebug/java/com/fortnitecloudsync/ui/ComposeSemanticsTest.kt",
    '    private val quest = "Quest. Damage opponents beyond 50 meters. 1351 of 2000."',
    '    private val quest = "Damage opponents beyond 50 meters. 1,351 of 2,000. 10,000 XP."',
)

sub(
    "app/src/test/java/com/fortnitecloudsync/data/BuildFeaturesTest.kt",
    'assertTrue(sentence, sentence.contains("3 of 10 done, 30 percent"))',
    'assertTrue(sentence, sentence.contains("3 of 10"))',
)

QP = "kotlin-core/progress/src/test/kotlin/com/fortnitecloudsync/progress/QuestProgressLineTest.kt"

sub(QP, '"1,351 of 2,000 done, 68 percent"', '"1,351 of 2,000"')
sub(QP, '"0 of 2,000 done, 0 percent"', '"0 of 2,000"')
sub(QP, '"2 of 5 done, 40 percent"', '"2 of 5"')
sub(QP, '"10 of 10 done, 100 percent"', '"10 of 10"')
sub(QP, '"2 of 3 done, 67 percent"', '"2 of 3"')
sub(QP, '"2 of 7 done, 29 percent"', '"2 of 7"')

sub(
    "kotlin-core/progress/src/test/kotlin/com/fortnitecloudsync/progress/QuestTextTest.kt",
    '"1 of 1 done, 100 percent"',
    '"1 of 1"',
)

print("The shared count line and the other reading tests are rewritten.")
