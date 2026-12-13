package com.fortnitecloud.settings

import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.nio.file.Files
import java.nio.file.Path

/**
 * A settings file that stops partway through its property list.
 *
 * Before 1.0.45 a file like this was refused as a whole, so he saw nothing and lost the
 * settings that were fine. Now every setting before the bad one is kept, the file still cannot
 * be written, and the editor says which setting stopped the read.
 */
class PartialRecoveryTest {

    private val root: Path = Path.of(requireNotNull(javaClass.getResource("/fixtures")).toURI())
    private val whole: ByteArray = Files.readAllBytes(root.resolve("whole/input.sav"))

    /**
     * The property list of the save, with no cloud wrapper. The fixture is stored compressed,
     * so a cut of the file bytes would break the compression and fail as a whole file; only a
     * cut of the list itself can stop partway, which is the case under test.
     */
    private val listBytes: ByteArray by lazy {
        if (whole.size >= 4 && String(whole, 0, 4, Charsets.ISO_8859_1) == "ECFD") {
            val inflater = java.util.zip.Inflater()
            inflater.setInput(whole.copyOfRange(16, whole.size))
            val out = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            while (!inflater.finished()) {
                val read = inflater.inflate(buffer)
                if (read == 0) break
                out.write(buffer, 0, read)
            }
            inflater.end()
            out.toByteArray()
        } else {
            whole
        }
    }

    /**
     * The list with its end removed, a byte at a time, until the read stops inside a property.
     * The cut is found once and reused, so every test reads the same fixture.
     */
    private val cut: ByteArray by lazy {
        // The terminator sits before the tail, so cutting bytes off the end never breaks the
        // list. The cut must land inside a property, so walk forward from the header instead.
        val all = parseFile(whole).save.props.size
        var cut = 16
        while (cut < listBytes.size) {
            val candidate = listBytes.copyOf(cut)
            val recovered = try {
                parseFileRecovering(candidate)
            } catch (error: Exception) {
                null
            }
            if (recovered != null &&
                !recovered.recovered.complete &&
                recovered.recovered.kept > 0 &&
                recovered.recovered.kept < all
            ) {
                return@lazy candidate
            }
            cut += 1
        }
        error("no part of this fixture stops inside its setting list")
    }

    private fun cutShort(): ByteArray = cut

    private fun keys(save: Save): List<String> = walk(save.props).map { it.first }.toList()

    @Test
    fun `a file that stops partway keeps every setting before the bad one`() {
        val all = parseFile(whole)
        val recovered = parseFileRecovering(cutShort())
        assertNotNull(recovered.recovered.stoppedAtByte, "the read must report where it stopped")
        assertTrue(recovered.recovered.kept > 0, "no setting was kept")
        assertTrue(
            recovered.recovered.kept < all.save.props.size,
            "the cut file kept the whole list, so the fixture is not cut short"
        )
    }

    @Test
    fun `every kept setting has the same key and the same offset as in the whole file`() {
        val all = parseFile(whole)
        val recovered = parseFileRecovering(cutShort())
        val kept = recovered.recovered.kept
        assertEquals(
            all.save.props.take(kept).map { it.name.text },
            recovered.file.save.props.map { it.name.text },
            "a kept setting changed its name or its place"
        )
        assertEquals(
            keys(all.save).take(keys(recovered.file.save).size),
            keys(recovered.file.save),
            "a kept setting changed its path"
        )
    }

    @Test
    fun `the editor says which setting stopped the read`() {
        val lines = mutableListOf<String>()
        val loaded = loadSettings(cutShort()) { lines += it }
        assertTrue(loaded.partial, "a stopped file must be marked partial")
        assertEquals(1, lines.size, "one sentence, not a list")
        val sentence = lines.single()
        assertEquals(stoppedAtSentence(loaded.file!!.save.props.size + 1), sentence)
        assertTrue(sentence.endsWith("."), "the sentence needs a full stop")
        assertFalse(sentence.contains("0x"), "a byte code is not spoken")
        assertNotNull(loaded.stoppedAtByte)
    }

    @Test
    fun `a partial file gives its own bytes back and is never written`() {
        val data = cutShort()
        val loaded = loadSettings(data)
        assertArrayEquals(data, loaded.toBytes(), "the bytes on disk must not change")
        val refused = assertThrows(SettingsFileError::class.java) { loaded.buildBytes() }
        assertEquals(LoadedSettings.CANNOT_SAVE, refused.message)
    }

    @Test
    fun `a whole file is still complete and still round trips`() {
        val lines = mutableListOf<String>()
        val loaded = loadSettings(whole) { lines += it }
        assertTrue(loaded.readable)
        assertFalse(loaded.partial)
        assertNull(loaded.stoppedAtByte)
        assertTrue(lines.isEmpty(), "a good file says nothing")
        assertArrayEquals(whole, loaded.buildBytes())
    }

    @Test
    fun `a wrapper that is cut short is still refused as a whole`() {
        val wrapped = SettingsFile(parseFile(whole).save, 0xF619L to CLOUD_VERSION).toBytes()
        val cut = wrapped.copyOfRange(0, wrapped.size - 20)
        val lines = mutableListOf<String>()
        val loaded = loadSettings(cut) { lines += it }
        assertEquals(null, loaded.file)
        assertEquals(1, lines.size)
    }

    @Test
    fun `a file that is not a save at all still fails as a whole`() {
        val junk = ByteArray(64) { 7 }
        val loaded = loadSettings(junk)
        assertEquals(null, loaded.file)
        assertTrue(loaded.problems.isNotEmpty())
    }
}
