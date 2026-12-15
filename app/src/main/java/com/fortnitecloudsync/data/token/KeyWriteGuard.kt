package com.fortnitecloudsync.data.token

import com.fortnitecloudsync.data.StatusLog

/**
 * One write that must never crash the app.
 *
 * The Android keystore can refuse a write, and the disk can be full. Either one
 * used to escape from [EncryptedDeviceKeyStore.write] and close the app. Here the
 * write is tried twice; a failure is caught, said once in plain words, and
 * answered false, so the caller can leave a marker and make a fresh key at the
 * next start instead of dying.
 *
 * Nothing here reads or writes the key itself, and the sentence never holds a
 * value: no device id, no secret, no account id.
 */
internal object KeyWriteGuard {

    /** Said once when both attempts failed. A full sentence, with no code in it. */
    const val FAILED_LINE =
        "The saved key could not be written. It will be made again at the next start."

    /** How many times one write is tried before the failure is said. */
    const val ATTEMPTS = 2

    /**
     * Try [attempt] up to [ATTEMPTS] times. True when one attempt finished; false
     * after both failed, and then [log] has been given [FAILED_LINE] once.
     */
    fun write(attempt: () -> Unit, log: (String) -> Unit): Boolean {
        repeat(ATTEMPTS) {
            try {
                attempt()
                return true
            } catch (e: Exception) {
                // A keystore or disk refusal. The second attempt is the retry; the
                // reason is kept for the copy log so a real refusal can be read.
                StatusLog.detail("device key write failed: " + (e.message ?: e.javaClass.simpleName))
            }
        }
        log(FAILED_LINE)
        return false
    }
}
