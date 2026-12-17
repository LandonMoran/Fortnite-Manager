package com.fortnitecloud.epic

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.io.ByteArrayOutputStream
import java.util.zip.Deflater
import java.util.zip.DeflaterOutputStream
import java.util.zip.GZIPOutputStream

/** A reply with a broken compressed body fails; it never becomes raw binary text. */
class RawResponseDecodeTest {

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

    private fun response(encoding: String, body: ByteArray): ByteArray {
        val head = "HTTP/1.1 200 OK\r\n" +
            "Content-Type: application/json\r\n" +
            "Content-Encoding: $encoding\r\n" +
            "Content-Length: ${body.size}\r\n" +
            "Connection: close\r\n\r\n"
        return head.toByteArray(Charsets.ISO_8859_1) + body
    }

    @Test
    fun compressed_bodies_are_decoded() {
        val text = """{"access_token":"token"}"""
        val bytes = text.toByteArray(Charsets.UTF_8)
        for ((encoding, body) in listOf(
            "gzip" to gzip(bytes),
            "deflate" to deflate(bytes, raw = false),
            "deflate" to deflate(bytes, raw = true),
        )) {
            val decoded = RawResponse(200, listOf("Content-Encoding" to encoding), body)
            assertEquals(text, decoded.text())
        }
    }

    @Test
    fun a_corrupt_compressed_body_throws_instead_of_returning_raw_bytes() {
        val corrupt = "not compressed data".toByteArray(Charsets.UTF_8)
        for (encoding in listOf("gzip", "deflate")) {
            val error = assertThrows<EpicNetworkError> {
                RawResponse(200, listOf("Content-Encoding" to encoding), corrupt)
            }
            assertTrue(error.message.orEmpty().contains("decompressed"), error.message)
        }
    }

    @Test
    fun a_corrupt_sign_in_reply_is_reported_as_a_failed_request() {
        val corrupt = response("gzip", "not compressed data".toByteArray(Charsets.UTF_8))
        val stub = RawStubServer(listOf(corrupt))
        try {
            val (success, message) = EpicGamesAuth(baseUrl = "http://127.0.0.1:${stub.port}")
                .exchangeCodeLogin("code")
            assertFalse(success)
            assertTrue(message.startsWith("The sign-in request failed:"), message)
            assertTrue(message.contains("decompressed"), message)
        } finally {
            stub.stop()
        }
    }
}
