package com.fortnitecloudsync.data

import java.security.MessageDigest

/**
 * The guards a settings save passes, in the order FA11y's `CloudSettingsAPI.upload` uses.
 *
 * 1. Fortnite must be closed, or it writes its own copy back over the change.
 * 2. The cloud file must still be the one the editor loaded, or a change made in the game
 *    would be overwritten.
 * 3. The replaced file is kept as a backup, before the upload.
 * 4. One upload, and only one.
 * 5. The stored hash must be the hash of the bytes that were sent.
 * 6. The game's own copy is updated, when that folder exists.
 *
 * Every sentence here is a full sentence for TalkBack, and each one says what happened.
 */
object SettingsSaveGuard {

    /** Said first, before anything is read or written. */
    const val FORTNITE_RUNNING =
        "Close Fortnite first. While it runs, it would put its own settings back."

    /** Said when the cloud file is not the one the editor loaded. */
    const val CHANGED_ON_CLOUD =
        "Your Fortnite settings changed since the editor loaded them. Reload them, then make " +
            "your changes again."

    /** Said when a hash is missing, so no change can be proved or ruled out. */
    const val HASH_NOT_CHECKED =
        "The settings file could not be checked, so nothing was saved. Reload the settings, " +
            "then make your changes again."

    /** Said when the upload was taken but the stored hash does not match the bytes sent. */
    const val NOT_PROVEN =
        "Epic took the upload, but its copy does not match. Reload the settings to see what " +
            "Epic has."

    /** Said when the stored hash does not match, and shows the hash Epic actually holds. */
    fun notProven(storedSha1: String?): String {
        val held = storedSha1?.takeIf { it.isNotBlank() }
        return if (held == null) {
            "Epic took the upload, but the file could not be checked. Reload the settings to " +
                "see what Epic has."
        } else {
            "Epic took the upload, but its copy does not match. Epic holds hash $held. " +
                "Reload the settings to see what Epic has."
        }
    }

    /**
     * The sentence that stops the save before anything is written, or null to go on.
     *
     * The running check comes first: it costs nothing and it is the one that matters most.
     * A hash missing on either side is not a match, so the save is refused rather than
     * guessed: an unknown file is never overwritten.
     */
    fun refusal(fortniteRunning: Boolean, loadedSha1: String?, cloudSha1: String?): String? = when {
        fortniteRunning -> FORTNITE_RUNNING
        loadedSha1.isNullOrBlank() || cloudSha1.isNullOrBlank() -> HASH_NOT_CHECKED
        !loadedSha1.equals(cloudSha1, ignoreCase = true) -> CHANGED_ON_CLOUD
        else -> null
    }

    /** The SHA-1 of the bytes, in lower-case hex, as Epic lists it. */
    fun sha1(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-1").digest(bytes)
            .joinToString("") { (it.toInt() and 0xFF).toString(16).padStart(2, '0') }
}
