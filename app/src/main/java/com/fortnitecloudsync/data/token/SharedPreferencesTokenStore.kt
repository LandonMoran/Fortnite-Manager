package com.fortnitecloudsync.data.token

import com.fortnitecloudsync.data.StatusLog
import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONObject
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * The real token store: app-private storage, encrypted before it is written.
 *
 * The AES key lives in the Android keystore and never leaves it, so the saved
 * tokens cannot be read from a copy of the app's files on another phone. Each
 * write makes a fresh random IV; the IV goes in front of the ciphertext. The
 * file keeps its old name (`epic-session`) and its old key, and a plaintext
 * value written by an earlier version is read once and re-written encrypted, so
 * an update does not sign him out.
 *
 * Never in the repository, never in a log, and never in a backup of the source
 * tree. This store is intentionally NOT part of the DataStore settings move.
 */
class SharedPreferencesTokenStore(
    context: Context,
    /**
     * A test key, so the store can be tested without the Android keystore. The
     * app passes nothing and uses the keystore key.
     */
    private val keyForTest: (() -> SecretKey)? = null,
) : TokenStore {

    private val prefs = context.applicationContext
        .getSharedPreferences("epic-session", Context.MODE_PRIVATE)

    override fun read(): SavedTokens? {
        // An old or damaged file can hold a value of another type. A read that
        // cannot answer is no saved sign-in, never a closed app.
        val stored = runCatching { prefs.getString(KEY, null) }.getOrElse { error ->
            StatusLog.detail("saved session read failed: " + (error.message ?: error.javaClass.simpleName))
            return null
        } ?: return null
        val text = decrypt(stored)
            ?: if (stored.trimStart().startsWith("{")) {
                // Legacy plaintext from an earlier version: read it once, then
                // write it back encrypted. The migration re-checks the stored
                // value under the token lock, so a sign-out or new sign-in that
                // landed after this read is never overwritten by the old value.
                migratePlaintext(stored) ?: return null
            } else {
                return null
            }
        return try {
            val json = JSONObject(text)
            SavedTokens(
                accountId = json.optString("accountId").takeIf { it.isNotBlank() },
                epicAccessToken = json.optString("epicAccessToken").takeIf { it.isNotBlank() },
                epicRefreshToken = json.optString("epicRefreshToken").takeIf { it.isNotBlank() },
                epicExpiresAtMs = json.optLong("epicExpiresAtMs", 0L),
                epicRefreshExpiresAtMs = json.optLong("epicRefreshExpiresAtMs", 0L),
                easAccessToken = json.optString("easAccessToken").takeIf { it.isNotBlank() },
                easRefreshToken = json.optString("easRefreshToken").takeIf { it.isNotBlank() },
                easExpiresAtMs = json.optLong("easExpiresAtMs", 0L),
                androidAccessToken = json.optString("androidAccessToken").takeIf { it.isNotBlank() },
                androidRefreshToken = json.optString("androidRefreshToken").takeIf { it.isNotBlank() },
                androidExpiresAtMs = json.optLong("androidExpiresAtMs", 0L),
                androidRefreshExpiresAtMs = json.optLong("androidRefreshExpiresAtMs", 0L),
                deviceKeyClearPending = json.optBoolean("deviceKeyClearPending", false)
            )
        } catch (e: Exception) {
            // No saved session is drawn; the reason is kept for the copy log.
            StatusLog.detail("saved session read failed: " + (e.message ?: e.javaClass.simpleName))
            null
        }
    }

    override fun write(tokens: SavedTokens) {
        synchronized(tokenStoreLock) {
            writeLocked(tokens)
        }
    }

    private fun writeLocked(tokens: SavedTokens) {
        val json = JSONObject()
            .put("accountId", tokens.accountId ?: "")
            .put("epicAccessToken", tokens.epicAccessToken ?: "")
            .put("epicRefreshToken", tokens.epicRefreshToken ?: "")
            .put("epicExpiresAtMs", tokens.epicExpiresAtMs)
            .put("epicRefreshExpiresAtMs", tokens.epicRefreshExpiresAtMs)
            .put("easAccessToken", tokens.easAccessToken ?: "")
            .put("easRefreshToken", tokens.easRefreshToken ?: "")
            .put("easExpiresAtMs", tokens.easExpiresAtMs)
            .put("androidAccessToken", tokens.androidAccessToken ?: "")
            .put("androidRefreshToken", tokens.androidRefreshToken ?: "")
            .put("androidExpiresAtMs", tokens.androidExpiresAtMs)
            .put("androidRefreshExpiresAtMs", tokens.androidRefreshExpiresAtMs)
            .put("deviceKeyClearPending", tokens.deviceKeyClearPending)
            .toString()
        writeEncrypted(json)
    }

    /**
     * Move one legacy plaintext value to encrypted storage, but only while it is
     * still the current value. A sign-out writes an encrypted empty value; the
     * old plaintext must never be written back over it.
     */
    private fun migratePlaintext(stored: String): String? {
        synchronized(tokenStoreLock) {
            val current = runCatching { prefs.getString(KEY, null) }.getOrNull()
            if (current != stored) {
                if (current == null) return null
                return decrypt(current)
                    ?: if (current.trimStart().startsWith("{")) current else null
            }
            runCatching { writeEncrypted(stored) }
            return stored
        }
    }

    private fun writeEncrypted(json: String) {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        val body = cipher.doFinal(json.toByteArray(Charsets.UTF_8))
        val bytes = cipher.iv + body
        val previous = runCatching { prefs.getString(KEY, null) }.getOrNull()
        val saved = prefs.edit()
            .putString(KEY, Base64.encodeToString(bytes, Base64.NO_WRAP))
            .commit()
        if (!saved) {
            // commit() changes the in-memory map even when the disk write fails.
            // Put the old value back so a failed write cannot look cleared in memory.
            val rollback = prefs.edit()
            if (previous == null) rollback.remove(KEY) else rollback.putString(KEY, previous)
            runCatching { rollback.commit() }
            throw java.io.IOException("the token store could not be written")
        }
    }

    private fun decrypt(stored: String): String? {
        return runCatching {
            val bytes = Base64.decode(stored, Base64.NO_WRAP)
            if (bytes.size <= IV_BYTES) return null
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(
                Cipher.DECRYPT_MODE,
                secretKey(),
                GCMParameterSpec(TAG_BITS, bytes.copyOfRange(0, IV_BYTES))
            )
            String(cipher.doFinal(bytes.copyOfRange(IV_BYTES, bytes.size)), Charsets.UTF_8)
        }.getOrNull()
    }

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
        const val KEY = "tokens"
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val ALIAS = "fortnite-manager-token-store"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val IV_BYTES = 12
        const val TAG_BITS = 128
    }
}
