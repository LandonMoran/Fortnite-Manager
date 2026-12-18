"""Short spoken sentences. Every sentence stays under 25 words.

Each sentence starts with the fact that helps most: what will happen, or what
is set now.
"""

from __future__ import annotations

from . import modes as mode_table, routes

MAX_WORDS = 25


def sentence(text: str) -> str:
    """One tidy sentence: no extra spaces, capital first letter, full stop."""
    clean = " ".join(str(text).split()).strip()
    if not clean:
        return ""
    clean = clean[0].upper() + clean[1:]
    if clean[-1] not in ".!?":
        clean += "."
    return clean


def words(text: str) -> int:
    return len([part for part in str(text).split() if part])


def assert_short(text: str) -> str:
    """Raise if a sentence is 25 words or more. Used by the tests."""
    count = words(text)
    if count >= MAX_WORDS:
        raise ValueError(f"{count} words is too long: {text}")
    return text


def list_lines(table) -> list:
    """One sentence per mode, and a first sentence that gives the count."""
    count = len(table)
    first = sentence(f"{_count_word(count)} mode{'s' if count != 1 else ''} can be set")
    lines = [first]
    for mode in table:
        if mode.confirmed:
            lines.append(sentence(f"{mode.name} is confirmed and ready"))
        else:
            lines.append(sentence(f"{mode.name} is unverified, because we have not run it yet"))
    return lines


def set_sentence(mode, status: str, saved: str | None = None) -> str:
    """Say what will happen after a push."""
    name = mode.name
    unverified = not mode.confirmed
    if saved is not None and saved != mode.code:
        if not saved:
            return readback_failed_sentence(name)
        return sentence(f"Epic saved a different code, {saved}, so {name} may not be set; "
                        "run mode status to check")
    if status == "notified":
        if unverified:
            return sentence(f"Fortnite is running and was told now to open {name}, "
                            "which is unverified; restart if it does not change")
        return sentence(f"Fortnite is running, so it was told now to open {name}; "
                        "restart it if that does not happen")
    if status == "queued":
        if unverified:
            return sentence(f"Fortnite will open in {name} next time you launch it, "
                            "and this mode is unverified")
        return sentence(f"Fortnite will open in {name} next time you launch it")
    return sentence(f"Epic took the link for {name}, but did not say when it applies; "
                    "run mode status to check")


def live_success_sentence(mode) -> str:
    """Say that the lobby holds the new mode now."""
    return sentence(f"Fortnite is now on {mode.name}")


def live_failure_sentence() -> str:
    """Say that the lobby kept its own mode."""
    return sentence("That did not work; your lobby kept its own mode")


def live_taken_back_sentence(tries: int) -> str:
    """Say plainly that the client put its own value back."""
    count = _count_word(tries)
    return sentence(f"Fortnite took its own mode back after {count} "
                    f"{'try' if tries == 1 else 'tries'}. That did not work; "
                    "your lobby kept its own mode")


def readback_failed_sentence(name: str) -> str:
    """Say the link went out, but the saved mode could not be checked."""
    return sentence(f"The link for {name} was sent, but the saved mode could not "
                    "be checked; it may be set")


def clear_sentence(status: str, saved: str | None = None) -> str:
    """Say what plain Battle Royale will do after a clear."""
    if saved is not None and saved != routes.PLAIN_BATTLE_ROYALE:
        if not saved:
            return readback_failed_sentence("plain Battle Royale")
        return sentence(f"Epic saved a different code, {saved}, so plain Battle Royale "
                        "may not be set; run mode status to check")
    if status == "notified":
        return sentence("Plain Battle Royale is set now, and Fortnite is running; "
                        "restart it if the mode does not change")
    if status == "queued":
        return sentence("Plain Battle Royale is set, so Fortnite will open in plain "
                        "Battle Royale next time you launch it")
    return sentence("Epic took the plain Battle Royale link, but did not say when it "
                    "applies; run mode status to check")


def status_sentence(code: str, table=None) -> str:
    """Say what the launch record holds."""
    if not code:
        return sentence("Nothing is set, so Fortnite will open the usual way")
    mode = mode_table.by_code(code, table) if table is not None else None
    if mode is None:
        return sentence(f"The set code is {code}, and that is not in your mode list; "
                        "run mode clear to go back to plain Battle Royale")
    if mode.confirmed:
        return sentence(f"{mode.name} is set for your next launch")
    return sentence(f"{mode.name} is set for your next launch, and this mode is unverified")


def _count_word(value: int) -> str:
    words = "zero one two three four five six seven eight nine ten".split()
    return words[value] if 0 <= value < len(words) else str(value)
