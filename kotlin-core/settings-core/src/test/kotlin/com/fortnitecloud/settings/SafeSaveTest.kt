package com.fortnitecloud.settings

import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.nio.file.Files
import java.nio.file.Path

/**
 * The safe path around the settings file.
 *
 * The fixtures are made up, and the expected upload request is written by
 * `kotlin-core/fixtures/generate_settings_upload.py`, which runs Python's own `quote` and the
 * same two headers the app used to send.
 */
class SafeSaveTest {

    private val root: Path = Path.of(requireNotNull(javaClass.getResource("/fixtures")).toURI())
    private val upload: Path =
        Path.of(requireNotNull(javaClass.getResource("/settings-upload")).toURI())

    private fun fixture(name: String, file: String): ByteArray =
        Files.readAllBytes(root.resolve(name).resolve(file))

    // The request ---------------------------------------------------------------------------

    @Test
    fun `the upload request is the Python request, byte for byte`() {
        val request = SettingsUploadRequest.of(
            accountId = "0123456789abcdef0123456789abcdef",
            uniqueFilename = "ClientSettings.Sav",
            token = "bearer-token-for-a-test",
            body = byteArrayOf(
                0x45, 0x43, 0x46, 0x44, 0x00, 0xF6.toByte(), 0x19, 0x01,
                0x00, 0x00, 0x00, 0xFF.toByte(), 0x7F, 0x00
            )
        )
        val expected = Files.readAllBytes(upload.resolve("expected_request.bin"))
        assertArrayEquals(expected, request.render().toByteArray(Charsets.ISO_8859_1))
    }

    @Test
    fun `the method, the url and the two headers are the Python ones`() {
        val request = SettingsUploadRequest.of(
            accountId = "0123456789abcdef0123456789abcdef",
            uniqueFilename = "ClientSettings.Sav",
            token = "bearer-token-for-a-test",
            body = ByteArray(0)
        )
        assertEquals("PUT", request.method)
        assertEquals(
            "https://fortnite-public-service-prod11.ol.epicgames.com" +
                "/fortnite/api/cloudstorage/user/0123456789abcdef0123456789abcdef" +
                "/ClientSettings.Sav",
            request.url
        )
        assertEquals(
            listOf(
                "Authorization" to "bearer bearer-token-for-a-test",
                "Content-Type" to "application/octet-stream"
            ),
            request.headers
        )
    }

    @Test
    fun `a file name is encoded as Python encodes it`() {
        val expected = Files.readAllLines(upload.resolve("expected_filename_encoded.txt"))
        assertEquals(expected[0], SettingsUploadRequest.percentEncode("ClientSettings.Sav"))
        assertEquals(expected[1], SettingsUploadRequest.percentEncode("a b:c/d.sav"))
    }

    // Reading -------------------------------------------------------------------------------

    @Test
    fun `a read never throws and says one line per problem`() {
        val lines = mutableListOf<String>()
        val junk = ByteArray(200) { (it * 7).toByte() }
        val loaded = loadSettings(junk) { lines.add(it) }
        assertFalse(loaded.readable)
        assertEquals(1, loaded.problems.size)
        assertEquals(1, lines.size)
        assertTrue(lines[0].endsWith("."), "the line is a full sentence: ${lines[0]}")
        assertArrayEquals(junk, loaded.toBytes(), "an unread file gives its own bytes back")
    }

    @Test
    fun `an unreadable file is never written as a partial file`() {
        val junk = ByteArray(64) { 0x5A }
        val loaded = loadSettings(junk) {}
        val error = assertThrows(SettingsFileError::class.java) { loaded.buildBytes() }
        assertEquals(LoadedSettings.CANNOT_SAVE, error.message)
    }

    @Test
    fun `an empty file says so instead of throwing`() {
        val lines = mutableListOf<String>()
        val loaded = loadSettings(ByteArray(0)) { lines.add(it) }
        assertFalse(loaded.readable)
        assertEquals(1, lines.size)
        assertTrue(assertThrows(SettingsFileError::class.java) { loaded.buildBytes() }.message!!.isNotBlank())
    }

    // Writing -------------------------------------------------------------------------------

    @Test
    fun `a whole settings file comes back with exactly the same bytes`() {
        val input = fixture("whole", "input.sav")
        val loaded = loadSettings(input) { error("a whole file must not report a problem: $it") }
        assertTrue(loaded.readable, "the whole fixture is readable")
        assertArrayEquals(input, loaded.buildBytes())
    }

    @Test
    fun `a key the screen does not show is kept, so a save cannot drop it`() {
        val input = fixture("unknown_key", "input.sav")
        val loaded = loadSettings(input) { error("an unknown key is kept, not reported: $it") }
        assertTrue(loaded.readable)
        // The walk holds every leaf, including the key the catalogue has no name for.
        val paths = walk(loaded.file!!.save.props).map { it.first }.toList()
        assertTrue(paths.any { it.contains("Unknown") }, "the unknown key is in the walk: $paths")
        assertArrayEquals(input, loaded.buildBytes())
    }

    @Test
    fun `a read and a save keep every offset, so a second read is the same`() {
        val input = fixture("whole", "input.sav")
        val first = loadSettings(input) { error("a whole file must not report a problem: $it") }
        val written = first.buildBytes()
        val second = parseFile(written)
        // Same length, same bytes, and the same walked settings in the same order: nothing
        // moved and nothing was re-packed.
        assertEquals(input.size, written.size)
        assertArrayEquals(input, written)
        assertEquals(
            Describe.walkText(first.file!!.save),
            Describe.walkText(second.save)
        )
        assertEquals(
            Files.readAllLines(root.resolve("whole").resolve("expected_walk.txt")),
            Describe.walkText(second.save).lines().dropLastWhile { it.isEmpty() }
        )
    }

    @Test
    fun `a cloud wrapper of a version this app does not know is refused`() {
        val plain = parseFile(fixture("unknown_key", "input.sav"))
        val future = SettingsFile(plain.save, 0xF619L to 2L)
        val error = assertThrows(SettingsFileError::class.java) { future.buildBytes() }
        assertTrue(
            error.message!!.contains("version this app does not know"),
            "the sentence says what is wrong: ${error.message}"
        )
        assertEquals(CLOUD_VERSION, 1L)
        assertNotNull(plain.save)
    }
}
