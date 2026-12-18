package com.fortnitecloud.settings

import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import java.io.ByteArrayOutputStream
import java.util.zip.Deflater

class Audit23SettingsInflateTest {

    private fun deflate(bytes: ByteArray): ByteArray {
        val deflater = Deflater(9)
        try {
            deflater.setInput(bytes)
            deflater.finish()
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            while (!deflater.finished()) {
                val n = deflater.deflate(buffer)
                out.write(buffer, 0, n)
            }
            return out.toByteArray()
        } finally {
            deflater.end()
        }
    }

    private fun u32(out: ByteArrayOutputStream, value: Long) {
        for (i in 0 until 4) out.write(((value ushr (8 * i)) and 0xFF).toInt())
    }

    private fun wrapped(declaredSize: Long, inflated: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(CLOUD_MAGIC)
        u32(out, 0xF619L)
        u32(out, CLOUD_VERSION)
        u32(out, declaredSize)
        out.write(deflate(inflated))
        return out.toByteArray()
    }

    @Test
    fun a_small_corrupt_file_cannot_expand_past_its_declared_size() {
        val data = wrapped(declaredSize = 64, inflated = ByteArray(2 * 1024 * 1024))

        assertThrows(SettingsFileError::class.java) { parseFile(data) }
        assertThrows(SettingsFileError::class.java) { parseFileRecovering(data) }
    }

    @Test
    fun a_declared_size_over_the_cap_is_refused_before_inflate() {
        val data = wrapped(declaredSize = MAX_INFLATED_SIZE + 1, inflated = ByteArray(16))

        assertThrows(SettingsFileError::class.java) { parseFile(data) }
        assertThrows(SettingsFileError::class.java) { parseFileRecovering(data) }
    }
}
