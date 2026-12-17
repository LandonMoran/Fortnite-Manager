package com.fortnitecloudsync.data.token

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.fortnitecloudsync.data.SessionLog
import org.junit.After
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import javax.crypto.SecretKey
import javax.crypto.spec.SecretKeySpec

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class RealTokenStoreAudit12Test {

    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Before
    fun setUp() {
        SessionLog.clear()
        context.getSharedPreferences("epic-session", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("epic-device-key", Context.MODE_PRIVATE).edit().clear().commit()
    }

    @After
    fun tearDown() {
        SessionLog.clear()
        context.getSharedPreferences("epic-session", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("epic-device-key", Context.MODE_PRIVATE).edit().clear().commit()
    }

    @Test
    fun a_sign_out_during_legacy_migration_is_not_overwritten_by_the_old_value() {
        val prefs = context.getSharedPreferences("epic-session", Context.MODE_PRIVATE)
        val legacy = """{"accountId":"account-1","epicAccessToken":"access-1","epicRefreshToken":"refresh-1"}"""
        prefs.edit().putString("tokens", legacy).commit()

        val encryptStarted = CountDownLatch(1)
        val release = CountDownLatch(1)
        var firstKey = true
        val key = SecretKeySpec(ByteArray(32) { (it + 1).toByte() }, "AES")
        val store = SharedPreferencesTokenStore(context, {
            if (firstKey) {
                firstKey = false
                encryptStarted.countDown()
                release.await(2, TimeUnit.SECONDS)
            }
            key
        })

        val reader = Thread { store.read() }
        reader.start()
        assertTrue("the migration did not reach the encryption step", encryptStarted.await(2, TimeUnit.SECONDS))
        val writer = Thread { store.write(SavedTokens()) }
        writer.start()
        release.countDown()
        reader.join(2000)
        writer.join(2000)

        val after = store.read()
        assertNull("the old account came back after sign-out", after?.accountId)
        assertNull("the old refresh token came back after sign-out", after?.epicRefreshToken)
    }

    @Test
    fun the_device_key_clear_confirms_success() {
        val store = EncryptedDeviceKeyStore(context, {
            SecretKeySpec(ByteArray(32) { (it + 1).toByte() }, "AES")
        })
        store.write(DeviceKey("device-1", "account-1", "secret-1"))
        assertTrue("the clear must be confirmed", store.clear())
        assertNull(store.read())
    }
}
