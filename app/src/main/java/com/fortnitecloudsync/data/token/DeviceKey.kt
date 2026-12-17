package com.fortnitecloudsync.data.token

/**
 * The device key Epic mints for this phone: the device id, the account it belongs
 * to, and the secret. Its own name is `deviceAuth`.
 *
 * With these three values the app gets a fresh Epic login token without a
 * browser and without the saved refresh token. The secret is the part that must
 * never be logged, spoken or committed.
 */
data class DeviceKey(
    val deviceId: String,
    val accountId: String,
    val secret: String
)

/**
 * Where the device key lives. The app encrypts it with a key from the Android
 * keystore; tests keep it in memory.
 */
interface DeviceKeyStore {
    fun read(): DeviceKey?

    fun write(key: DeviceKey)

    /** Remove the key. True only when the store confirmed the clear. */
    fun clear(): Boolean
}

/** A store in memory, for tests and for a first launch. */
class MemoryDeviceKeyStore(initial: DeviceKey? = null) : DeviceKeyStore {
    private var key: DeviceKey? = initial

    override fun read(): DeviceKey? = key

    override fun write(key: DeviceKey) {
        this.key = key
    }

    override fun clear(): Boolean {
        key = null
        return true
    }
}
