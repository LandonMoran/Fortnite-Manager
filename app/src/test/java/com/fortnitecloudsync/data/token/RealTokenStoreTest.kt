package com.fortnitecloudsync.data.token

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import javax.crypto.spec.SecretKeySpec

/**
 * The real stores, not a memory stand-in.
 *
 * The private-storage store is read and written through its own file, and the
 * device key goes through the same encryption the app uses. The Android keystore
 * is replaced with a plain AES key, because the platform keystore does not exist
 * on the JVM.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class RealTokenStoreTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()

    private fun tokens() = SavedTokens(
        accountId = "account-1",
        epicAccessToken = "access-1",
        epicRefreshToken = "refresh-1",
        epicExpiresAtMs = 1_000L,
        epicRefreshExpiresAtMs = 2_000L,
        easAccessToken = "eas-1",
        easRefreshToken = "eas-refresh-1",
        easExpiresAtMs = 3_000L,
        androidAccessToken = "android-1",
        androidRefreshToken = "android-refresh-1",
        androidExpiresAtMs = 4_000L,
        androidRefreshExpiresAtMs = 5_000L
    )

    @Test
    fun the_private_storage_store_reads_back_every_field() {
        val store = SharedPreferencesTokenStore(context, { testKey() })
        store.write(tokens())
        assertEquals(tokens(), store.read())

        // The saved bytes never hold a token in plain text.
        val saved = context.getSharedPreferences("epic-session", Context.MODE_PRIVATE)
            .getString("tokens", null)
        assertFalse(saved.isNullOrBlank())
        assertFalse("a token was written in plain text", saved!!.contains("access-1"))
    }

    @Test
    fun a_broken_saved_value_reads_as_no_sign_in() {
        context.getSharedPreferences("epic-session", Context.MODE_PRIVATE)
            .edit().putString("tokens", "not json").commit()
        assertNull(SharedPreferencesTokenStore(context, { testKey() }).read())
    }

    @Test
    fun the_device_key_is_encrypted_and_reads_back() {
        val store = EncryptedDeviceKeyStore(context, { testKey() })
        val key = DeviceKey("device-1", "account-1", "secret-1")
        store.write(key)
        assertEquals(key, store.read())

        // The saved bytes never hold the secret in plain text.
        val saved = context.getSharedPreferences("epic-device-key", Context.MODE_PRIVATE)
            .getString("device-key", null)
        assertFalse(saved.isNullOrBlank())
        assertFalse("the secret was written in plain text", saved!!.contains("secret-1"))

        store.clear()
        assertNull(store.read())
    }

    @Test
    fun a_tampered_device_key_reads_as_no_key() {
        val store = EncryptedDeviceKeyStore(context, { testKey() })
        store.write(DeviceKey("device-1", "account-1", "secret-1"))
        context.getSharedPreferences("epic-device-key", Context.MODE_PRIVATE)
            .edit().putString("device-key", "AAAA").commit()
        assertNull(store.read())
    }

    private fun testKey() = SecretKeySpec(ByteArray(32) { (it + 1).toByte() }, "AES")
}
