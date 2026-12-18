package com.fortnitecloudsync.data

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.zip.Deflater
import java.util.zip.DeflaterOutputStream
import java.util.zip.GZIPOutputStream
import org.junit.Assert.assertTrue
import org.junit.Test

/** Audit 26 item 3: reply reads and decompression are capped at 16 MiB. */
class Audit26ModeSwitchLimitTest {

    private fun bombBytes(): ByteArray = ByteArray(MAX_REPLY_BYTES + 1)

    private fun gzip(bytes: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        GZIPOutputStream(out).use { it.write(bytes) }
        return out.toByteArray()
    }

    private fun deflate(bytes: ByteArray, raw: Boolean): ByteArray {
        val out = ByteArrayOutputStream()
        val deflater = Deflater(Deflater.DEFAULT_COMPRESSION, raw)
        try {
            DeflaterOutputStream(out, deflater).use { it.write(bytes) }
        } finally {
            deflater.end()
        }
        return out.toByteArray()
    }

    private fun assertTooLarge(encoding: String, body: ByteArray) {
        try {
            decodeBody(body, encoding)
            throw AssertionError("an oversized $encoding reply was accepted")
        } catch (error: IOException) {
            assertTrue(error.message, error.message.orEmpty().contains("too large"))
        }
    }

    @Test
    fun a_gzip_bomb_is_stopped_at_the_cap() {
        assertTooLarge("gzip", gzip(bombBytes()))
    }

    @Test
    fun a_zlib_deflate_bomb_is_stopped_at_the_cap() {
        assertTooLarge("deflate", deflate(bombBytes(), raw = false))
    }

    @Test
    fun a_raw_deflate_bomb_is_stopped_at_the_cap() {
        assertTooLarge("deflate", deflate(bombBytes(), raw = true))
    }
}
