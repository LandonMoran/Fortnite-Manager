package com.fortnitecloudsync.data.token

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.fortnitecloudsync.data.StatusLog
import org.json.JSONObject
import java.io.IOException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * The device key, encrypted before it is written.
 *
 * The AES key lives in the Android keystore and never leaves it, so the saved
 * bytes cannot be read on another phone or from a copy of the app's files. Each
 * write makes a fresh random IV; the IV goes in front of the ciphertext. Any
 * failure to read means no key, so the app falls back to the saved refresh token
 * instead of guessing.
 */
class EncryptedDeviceKeyStore(
    context: Context,
    /**
     * A test key, so the store can be tested without the Android keystore. The
     * app passes nothing and uses the keystore key.
     */
    private val keyForTest: (() -> SecretKey)? = null
) : DeviceKeyStore {

    private val prefs = context.applicationContext
        .getSharedPreferences("epic-device-key", Context.MODE_PRIVATE)

    override fun read(): DeviceKey? {
        // An old or damaged file can hold a value of another type. A read that
        // cannot answer is no key, never a closed app.
        val stored = runCatching { prefs.getString(KEY, null) }.getOrElse { error ->
            StatusLog.detail("device key read failed: " + (error.message ?: error.javaClass.simpleName))
            return null
        } ?: return null
        return try {
            val bytes = Base64.decode(stored, Base64.NO_WRAP)
            if (bytes.size <= IV_BYTES) return null
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(
                Cipher.DECRYPT_MODE,
                secretKey(),
                GCMParameterSpec(TAG_BITS, bytes.copyOfRange(0, IV_BYTES))
            )
            val plain = cipher.doFinal(bytes.copyOfRange(IV_BYTES, bytes.size))
            val json = JSONObject(String(plain, Charsets.UTF_8))
            val deviceId = json.optString("deviceId")
            val accountId = json.optString("accountId")
            val secret = json.optString("secret")
            if (deviceId.isBlank() || accountId.isBlank() || secret.isBlank()) return null
            DeviceKey(deviceId, accountId, secret)
        } catch (e: Exception) {
            // The key is unreadable, so the app signs in again. The reason is kept
            // for the copy log: a keystore refusal and a bad file read alike.
            StatusLog.detail("device key read failed: " + (e.message ?: e.javaClass.simpleName))
            null
        }
    }

    /**
     * Save the key, encrypted.
     *
     * A refused keystore or a full disk must never close the app, so the write
     * goes through [KeyWriteGuard]: two attempts, one plain sentence, and no
     * throw. A failed write leaves a marker, and the next start makes a fresh key
     * with the next sign-in read (the app already mints a key whenever none is
     * stored). The secret is only ever written encrypted, never in plain text.
     */
    override fun write(key: DeviceKey) {
        val written = KeyWriteGuard.write(
            attempt = {
                val previous = runCatching { prefs.getString(KEY, null) }.getOrNull()
                val previousPending = runCatching { prefs.getBoolean(PENDING, false) }
                    .getOrDefault(false)
                val cipher = Cipher.getInstance(TRANSFORMATION)
                cipher.init(Cipher.ENCRYPT_MODE, secretKey())
                val body = cipher.doFinal(encryptedJson(key).toByteArray(Charsets.UTF_8))
                val bytes = cipher.iv + body
                val saved = prefs.edit()
                    .putString(KEY, Base64.encodeToString(bytes, Base64.NO_WRAP))
                    .remove(PENDING)
                    .commit()
                // An async write hides a full disk, so this one waits for the answer.
                if (!saved) {
                    // commit() changes the in-memory map even when the disk write
                    // fails. Put the old values back so a failed write cannot be
                    // read as a key that is not on the disk.
                    val rollback = prefs.edit()
                    if (previous == null) rollback.remove(KEY) else rollback.putString(KEY, previous)
                    if (previousPending) rollback.putBoolean(PENDING, true) else rollback.remove(PENDING)
                    runCatching { rollback.commit() }
                    throw IOException("the key was not written to the disk")
                }
            },
            log = StatusLog::add
        )
        lastWriteFailed = !written
        if (!written) prefs.edit().putBoolean(PENDING, true).apply()
    }

    /**
     * True when the last write did not reach the disk. The caller says the key
     * could not be made, rather than saving a key the phone does not hold.
     */
    var lastWriteFailed: Boolean = false
        private set

    /** True when the last write failed, so the next start makes the key again. */
    fun pendingWrite(): Boolean = runCatching { prefs.getBoolean(PENDING, false) }
        .getOrElse { error ->
            StatusLog.detail("device key marker read failed: " + (error.message ?: error.javaClass.simpleName))
            false
        }

    override fun clear(): Boolean {
        val previous = runCatching { prefs.getString(KEY, null) }.getOrNull()
        val previousPending = runCatching { prefs.getBoolean(PENDING, false) }.getOrDefault(false)
        val cleared = prefs.edit().remove(KEY).remove(PENDING).commit()
        if (!cleared) {
            // commit() changes the in-memory map even when the disk write fails.
            // Put the old values back so a failed clear cannot look cleared.
            val rollback = prefs.edit()
            if (previous == null) rollback.remove(KEY) else rollback.putString(KEY, previous)
            if (previousPending) rollback.putBoolean(PENDING, true) else rollback.remove(PENDING)
            runCatching { rollback.commit() }
            StatusLog.detail("device key clear failed: the key store could not be written")
        }
        return cleared
    }

    /** The encrypted body's text: the three values, never written anywhere else. */
    private fun encryptedJson(key: DeviceKey): String = JSONObject()
        .put("deviceId", key.deviceId)
        .put("accountId", key.accountId)
        .put("secret", key.secret)
        .toString()

    private fun secretKey(): SecretKey = keyForTest?.invoke() ?: androidSecretKey()

    private fun androidSecretKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (keyStore.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(
                ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return generator.generateKey()
    }

    private companion object {
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val ALIAS = "fortnite-manager-device-key"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val IV_BYTES = 12
        const val TAG_BITS = 128
        const val KEY = "device-key"

        /** Set only when a write failed. Cleared by the next good write. */
        const val PENDING = "device-key-pending"
    }
}
