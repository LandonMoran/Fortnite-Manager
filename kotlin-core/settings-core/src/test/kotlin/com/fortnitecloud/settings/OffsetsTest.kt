/**
 * Compares the Kotlin reader's byte offsets and read structure with the Python reader's.
 *
 * `kotlin-core/fixtures/generate_offsets.py` walks the same files with the real Python reader and
 * writes the walks to `src/test/resources/tables/`. These tests walk them with the Kotlin reader
 * and compare the text byte for byte: same order, same paths, same types, same offsets, same
 * lengths.
 *
 * A file from the game is the `ECFD` container, not a bare save, so one test wraps `built.sav` in a
 * container and checks the walk is unchanged.
 *
 * Every test here runs on the fixtures in the repository. The old real-file tests skipped
 * themselves when a private file was absent, so they proved nothing; they are gone.
 */
package com.fortnitecloud.settings

import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import java.io.ByteArrayOutputStream
import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.GZIPInputStream
import java.util.zip.Inflater
import kotlin.io.path.readBytes

class OffsetsTest {
    companion object {
        @JvmStatic
        @BeforeAll
        fun setUp() {
            SettingsCatalog.dataDirectory = findData()
        }

        /** The app's data folder, found from whichever folder the tests run in. */
        private fun findData(): Path {
            var folder: Path? = Path.of("").toAbsolutePath()
            while (folder != null) {
                val candidate = folder.resolve("app/src/main/assets/settings-data")
                if (Files.isDirectory(candidate)) return candidate
                folder = folder.parent
            }
            throw IllegalStateException("app/src/main/assets/settings-data not found")
        }
    }

    private fun text(name: String): String? =
        javaClass.getResourceAsStream("/tables/$name.gz")?.let {
            GZIPInputStream(it).reader(Charsets.UTF_8).readText()
        }

    private fun bytes(name: String): ByteArray = javaClass.getResourceAsStream("/tables/$name")!!.readBytes()

    /** The save inside a settings file: the bytes after the 16-byte header, inflated. */
    private fun inflate(data: ByteArray): ByteArray {
        val inflater = Inflater()
        inflater.setInput(data, 16, data.size - 16)
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(65536)
        while (!inflater.finished()) {
            val n = inflater.inflate(buffer)
            if (n == 0) break
            out.write(buffer, 0, n)
        }
        inflater.end()
        return out.toByteArray()
    }

    /** Wrap a bare save the way the game and cloud storage do: an ECFD header, then zlib. */
    private fun wrap(data: ByteArray): ByteArray {
        val header = java.nio.ByteBuffer.allocate(16).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        header.put(CLOUD_MAGIC).putInt(0xF619).putInt(1).putInt(data.size)
        val deflater = java.util.zip.Deflater(9)
        deflater.setInput(data)
        deflater.finish()
        val out = ByteArrayOutputStream()
        out.write(header.array())
        val buffer = ByteArray(65536)
        while (!deflater.finished()) {
            val n = deflater.deflate(buffer)
            out.write(buffer, 0, n)
        }
        deflater.end()
        return out.toByteArray()
    }

    private fun check(name: String, records: List<Any?>) {
        val expected = text(name) ?: throw AssertionError("missing fixture $name.gz")
        val actual = Tables.text(records)
        if (expected == actual) return
        val python = expected.split("\n")
        val kotlin = actual.split("\n")
        for (i in 0 until minOf(python.size, kotlin.size)) {
            if (python[i] != kotlin[i]) {
                throw AssertionError(
                    "$name line ${i + 1}\nPython: ${python[i].take(400)}\nKotlin: ${kotlin[i].take(400)}"
                )
            }
        }
        throw AssertionError("$name: ${python.size} lines from Python, ${kotlin.size} from Kotlin")
    }

    // The offset walk ----------------------------------------------------------------------------

    @Test
    fun builtOffsets() {
        val data = bytes("built.sav")
        OffsetWalk.check(data)
        check("offsets_built.json", OffsetWalk.records(data))
    }

    @Test
    fun emptyOffsets() {
        val data = bytes("empty.sav")
        OffsetWalk.check(data)
        check("offsets_empty.json", OffsetWalk.records(data))
    }

    /** A file that came from the game is a container: the walk must be the same inside one. */
    @Test
    fun containerPath() {
        val raw = bytes("built.sav")
        val bare = OffsetWalk.records(raw)
        val inside = inflate(wrap(raw))
        assertArrayEquals(raw, inside)
        OffsetWalk.check(inside)
        assertEquals(173, bare.size)
        assertEquals(Tables.text(bare), Tables.text(OffsetWalk.records(inside)))
        assertEquals(text("offsets_built.json"), Tables.text(OffsetWalk.records(inside)))
    }

    // Round trip ---------------------------------------------------------------------------------

    @Test
    fun roundTrip() {
        for (name in listOf("built.sav", "empty.sav")) {
            val data = bytes(name)
            assertArrayEquals(data, dumpSave(parseSave(data)), name)
        }
    }

    // Hidden settings ----------------------------------------------------------------------------

    private fun visibleIds(save: Save): List<String> {
        val view = SettingsView(save, save, controller = true)
        val ids = mutableListOf<String>()
        for (tab in view.schema()) {
            @Suppress("UNCHECKED_CAST")
            for (group in tab["groups"] as List<Map<String, Any?>>) {
                @Suppress("UNCHECKED_CAST")
                for (entry in group["settings"] as List<Map<String, Any?>>) ids.add(entry["id"] as String)
            }
        }
        return ids
    }

    private fun hiddenNames(save: Save): List<String> {
        val shown = visibleIds(save).filter { it.startsWith("record/") }.map { it.substringAfter("/") }.toSet()
        return SettingsCatalog.CURATED.map { it.property }.filter { it !in shown }
    }

    private fun hiddenRecords(data: ByteArray): List<Any?> {
        val save = parseFile(data).save
        val visible = visibleIds(save)
        val hidden = hiddenNames(save)
        return listOf(
            linkedMapOf("what" to "visible", "ids" to visible),
            linkedMapOf("what" to "hidden", "names" to hidden),
            linkedMapOf("what" to "hidden_present", "names" to hidden.filter { save.get(it) != null }),
            linkedMapOf("what" to "not_choices", "names" to SettingsCatalog.NOT_CHOICES.sorted()),
            linkedMapOf("what" to "not_shown", "message" to SettingsCatalog.NOT_SHOWN),
        )
    }

    @Test
    fun hiddenBuilt() {
        check("hidden_built.json", hiddenRecords(bytes("built.sav")))
    }

    @Test
    fun hiddenEmpty() {
        check("hidden_empty.json", hiddenRecords(bytes("empty.sav")))
    }

    /** A hidden setting is still a key in the file: the reader keeps it and the writer writes it back. */
    @Test
    fun hiddenKeysStayInTheFile() {
        val data = bytes("built.sav")
        val save = parseSave(data)
        val paths = OffsetWalk.entries(data).map { it.path }.toSet()
        for (name in hiddenNames(save)) {
            val prop = save.get(name) ?: continue
            assertNotNull(prop)
            assertTrue(name in paths, "hidden setting $name is missing from the walk")
        }
        assertArrayEquals(data, dumpSave(save))
    }
}
