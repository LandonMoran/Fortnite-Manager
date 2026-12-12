package com.fortnitecloudsync.data.token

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
 * The device key, encrypted before it is written.
 *
 * The AES key lives in the Android keystore and never leaves it, so the saved
 * bytes cannot be read on another phone or from a copy of the app's files. Each
 * write makes a fresh random IV; the IV goes in front of the ciphertext. Any
 * failure to read means no key, so the app falls back to the saved refresh token
 * instead of guessing.
 */
class EncryptedDeviceKeyStore(context: Context) : DeviceKeyStore {

    private val prefs = context.applicationContext
        .getSharedPreferences("epic-device-key", Context.MODE_PRIVATE)

    override fun read(): DeviceKey? {
        val stored = prefs.getString(KEY, null) ?: return null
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
            null
        }
    }

    override fun write(key: DeviceKey) {
        val json = JSONObject()
            .put("deviceId", key.deviceId)
            .put("accountId", key.accountId)
            .put("secret", key.secret)
            .toString()
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        val body = cipher.doFinal(json.toByteArray(Charsets.UTF_8))
        val bytes = cipher.iv + body
        prefs.edit().putString(KEY, Base64.encodeToString(bytes, Base64.NO_WRAP)).apply()
    }

    override fun clear() {
        prefs.edit().remove(KEY).apply()
    }

    private fun secretKey(): SecretKey {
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
    }
}
