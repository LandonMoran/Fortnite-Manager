"""1.0.37, part A: the changelog, the version and the fold of the row."""

from pathlib import Path

CHANGELOG_SECTION = """## [1.0.37] - 2026-12-13

### Changed — a quest row reads like a progress bar
- **A row says four things in this order:** the quest text, the count as a plain
  fraction, `Completed` once it is done, then the XP. For example
  `Damage opponents beyond 50 meters. 1,358 of 2,000. 10,000 XP.`
- **A done quest keeps its fraction**, for example
  `Eliminate opponents in a single match. 5 of 5. Completed. 10,000 XP.`
- **No row says `done`, `Done`, a percent or `XP paid.`** The fraction is the
  whole count.
- **A quest with no known target says no count**, for example
  `Talk to Aria. 10,000 XP.` Nothing is guessed.
- **Nothing else moved:** the seven filters, `Closest to done` as the default,
  the same fraction for the count filters, `Quests, 298 quests`, the sixty-second
  read, `Updated 1 minute ago.`, and the words `claimed` and `not claimed` only
  on Battle Pass tier reward rows.

"""


def sub(path, old, new):
    p = Path(path)
    text = p.read_text(encoding="utf-8")
    count = text.count(old)
    assert count == 1, f"{path}: expected 1 match, found {count}"
    p.write_text(text.replace(old, new), encoding="utf-8")


sub(
    "CHANGELOG.md",
    "## [1.0.36] - 2026-12-13",
    CHANGELOG_SECTION + "## [1.0.36] - 2026-12-13",
)

sub(
    "app/build.gradle.kts",
    'versionCode = 38\n        versionName = "1.0.36"',
    'versionCode = 39\n        versionName = "1.0.37"',
)

QL = "kotlin-core/progress/src/main/kotlin/com/fortnitecloudsync/progress/QuestList.kt"

sub(
    QL,
    """data class QuestTarget(val done: Int, val target: Int) {

    val percent: Int
        get() = if (target <= 0) 0 else Math.round(filled * 100f / target)

    val complete: Boolean get() = target > 0 && done >= target

    val fraction: Double get() = if (target <= 0) 0.0 else filled.toDouble() / target

    /** `1,358 of 2,000 done, 68 percent` */
    fun line(): String =
        ProgressText.grouped(filled) + " of " + ProgressText.grouped(target) +
            " done, " + percent + " percent"
""",
    """data class QuestTarget(val done: Int, val target: Int) {

    val complete: Boolean get() = target > 0 && done >= target

    val fraction: Double get() = if (target <= 0) 0.0 else filled.toDouble() / target

    /** `1,358 of 2,000`. A plain fraction, the way a progress bar reads. */
    fun line(): String =
        ProgressText.grouped(filled) + " of " + ProgressText.grouped(target)
""",
)

sub(
    QL,
    """    /** True when the quest is done: claimed by him, or at its target. */
    val complete: Boolean get() = claimed || target()?.complete == true

    /**
     * True when the profile says the XP is already in the account.
     *
     * Epic pays quest XP when the quest is finished, so there is no claim step.
     * The profile marks a paid quest `Claimed`, and that mark is the only proof
     * the app has. A quest at its target that is still `Active` is done, and the
     * app does not yet know the XP has arrived.
     */
    val xpPaid: Boolean get() = claimed && xp != null
""",
    """    /** True when the quest is done: claimed by him, or at its target. */
    val complete: Boolean get() = claimed || target()?.complete == true
""",
)

sub(
    QL,
    "    fun sentence(): String = QuestSentence.of(description, target(), xp, claimed, xpPaid)",
    "    fun sentence(): String = QuestSentence.of(description, target(), xp, claimed)",
)

sub(
    QL,
    """/**
 * The one sentence a quest row says. It never holds a bare number: the progress
 * part is the two numbers and the percent, "Done", or "Progress not available".
 * A quest with no XP says nothing about XP. No id or template name is read.
 *
 * A quest has no claim step: Epic pays the XP when the quest is finished. So a
 * row never says claimed or not claimed. A finished quest says "Done", and when
 * the profile shows the XP is already paid the row adds "XP paid".
 */""",
    """/**
 * The one sentence a quest row says, in the order he asked for: the quest text,
 * then its progress as a plain fraction such as `3 of 5`, then `Completed` once
 * it is done, then the XP. A done quest keeps its fraction, `5 of 5`.
 *
 * A quest whose target is not known says no fraction and no guess. A quest that
 * pays no XP says nothing about XP. No id or template name is read.
 *
 * A quest has no claim step: Epic pays the XP when the quest is finished, so a
 * row never says claimed or not claimed.
 */""",
)

sub(
    QL,
    """    fun of(
        description: String?,
        target: QuestTarget?,
        xp: Int?,
        claimed: Boolean,
        xpPaid: Boolean = false
    ): String {
        val parts = ArrayList<String>(4)
        parts.add(description?.takeIf { it.isNotBlank() } ?: NO_TEXT)
        val complete = claimed || target?.complete == true
        parts.add(
            when {
                complete -> "Done"
                target == null -> "Progress not available"
                else -> target.line()
            }
        )
        // A quest that pays no XP says nothing about XP, and 0 is never said.
        val amount = xp?.takeIf { it > 0 }
        if (amount != null) parts.add(SeasonXpText.amount(amount))
        // One short sentence, only when the profile shows the XP was paid.
        if (xpPaid && complete && amount != null) parts.add("XP paid")
        return parts.joinToString(". ") + "."
    }

    fun of(entry: QuestEntry): String =
        of(entry.description, entry.target(), entry.xp, entry.claimed, entry.xpPaid)""",
    """    fun of(
        description: String?,
        target: QuestTarget?,
        xp: Int?,
        claimed: Boolean
    ): String {
        val parts = ArrayList<String>(4)
        parts.add(description?.takeIf { it.isNotBlank() } ?: NO_TEXT)
        // The count as a progress bar reads it. A done quest keeps its 5 of 5.
        if (target != null) parts.add(target.line())
        if (claimed || target?.complete == true) parts.add("Completed")
        // A quest that pays no XP says nothing about XP, and 0 is never said.
        xp?.takeIf { it > 0 }?.let { parts.add(SeasonXpText.amount(it)) }
        return parts.joinToString(". ") + "."
    }

    fun of(entry: QuestEntry): String =
        of(entry.description, entry.target(), entry.xp, entry.claimed)""",
)
