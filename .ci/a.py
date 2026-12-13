"""1.0.36, part A: the changelog, the version and the one quest sentence.

Epic pays quest XP when the quest is finished, so a quest row never says
`Claimed` or `Not claimed`. A finished quest says `Done`, and the row adds
`XP paid.` when the profile already shows the XP in the account.

Every replacement asserts its own anchor, so a changed file stops the run
instead of writing a wrong line.
"""

from pathlib import Path

CHANGELOG_SECTION = """## [1.0.36] - 2026-12-13

### Fixed — a quest has no claim step
- **Epic pays the XP when the quest is finished.** A quest row no longer says
  `Claimed` or `Not claimed`, because there is nothing to claim. The only claim
  buttons in Fortnite are for Battle Pass tier rewards.
- **An open quest still says its two numbers and its percent**, for example
  `Damage opponents beyond 50 meters. 1,358 of 2,000 done, 68 percent. 10,000 XP.`
- **A finished quest says `Done`**, for example `Search chests. Done. 10,000 XP.`
  A quest counts as finished when an objective reaches its target, or when the
  profile marks the quest `Claimed`.
- **`XP paid.`** is added after the amount when the profile already shows the XP
  is in the account. It is one short sentence, and only for a finished quest.
- **The live line is unchanged**, for example
  `Damage opponents beyond 50 meters is complete.`
- **Nothing else moved:** the seven filters, the `Closest to done` default, the
  sixty-second read, `Updated 1 minute ago.`, and no read while the section is
  closed or the app is behind another app.

"""


def sub(path, old, new):
    p = Path(path)
    text = p.read_text(encoding="utf-8")
    count = text.count(old)
    assert count == 1, f"{path}: expected 1 match, found {count}"
    p.write_text(text.replace(old, new), encoding="utf-8")


sub(
    "CHANGELOG.md",
    "## [1.0.35] - 2026-12-12",
    CHANGELOG_SECTION + "## [1.0.35] - 2026-12-12",
)

sub(
    "app/build.gradle.kts",
    'versionCode = 37\n        versionName = "1.0.35"',
    'versionCode = 38\n        versionName = "1.0.36"',
)

QL = "kotlin-core/progress/src/main/kotlin/com/fortnitecloudsync/progress/QuestList.kt"

sub(
    QL,
    """    /** The same line for a claimed quest: the target is reached. */
    fun claimedLine(): String = QuestTarget(target, target).line()

""",
    "",
)

sub(
    QL,
    """    /** True when the quest is done: claimed by him, or at its target. */
    val complete: Boolean get() = claimed || target()?.complete == true
""",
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
)

sub(
    QL,
    "    fun sentence(): String = QuestSentence.of(description, target(), xp, claimed)",
    "    fun sentence(): String = QuestSentence.of(description, target(), xp, claimed, xpPaid)",
)

sub(
    QL,
    """ * part is the two numbers and the percent, "Done", or "Progress not available".
 * A quest with no XP says nothing about XP. No id or template name is read.
 */""",
    """ * part is the two numbers and the percent, "Done", or "Progress not available".
 * A quest with no XP says nothing about XP. No id or template name is read.
 *
 * A quest has no claim step: Epic pays the XP when the quest is finished. So a
 * row never says claimed or not claimed. A finished quest says "Done", and when
 * the profile shows the XP is already paid the row adds "XP paid".
 */""",
)

sub(
    QL,
    """    fun of(description: String?, target: QuestTarget?, xp: Int?, claimed: Boolean): String {
        val parts = ArrayList<String>(4)
        parts.add(description?.takeIf { it.isNotBlank() } ?: NO_TEXT)
        parts.add(
            when {
                target == null && claimed -> "Done"
                target == null -> "Progress not available"
                claimed -> target.claimedLine()
                else -> target.line()
            }
        )
        // A quest that pays no XP says nothing about XP, and 0 is never said.
        if (xp != null && xp > 0) parts.add(SeasonXpText.amount(xp))
        parts.add(if (claimed) "Claimed" else "Not claimed")
        return parts.joinToString(". ") + "."
    }

    fun of(entry: QuestEntry): String =
        of(entry.description, entry.target(), entry.xp, entry.claimed)""",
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
)
