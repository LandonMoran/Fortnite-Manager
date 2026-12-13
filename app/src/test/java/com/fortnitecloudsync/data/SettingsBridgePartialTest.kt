package com.fortnitecloudsync.data

import com.fortnitecloudsync.data.bridge.SettingsBridge
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * A settings file that stops partway must still show the settings before the stop,
 * say in full words where it stopped, and refuse to save. A save of a partial file
 * would drop every setting after the stop.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class SettingsBridgePartialTest {

    private val whole = File("../kotlin-core/settings-core/src/test/resources/fixtures/whole/input.sav")

    /**
     * The property list of a real save, without its cloud wrapper, cut partway through.
     * A cut wrapper legitimately fails as a whole; only the list may stop early.
     */
    private fun cutInsideTheList(): ByteArray {
        val bytes = whole.readBytes()
        val raw = if (bytes.size >= 4 && String(bytes, 0, 4, Charsets.ISO_8859_1) == "ECFD") {
            val inflater = java.util.zip.Inflater()
            inflater.setInput(bytes.copyOfRange(16, bytes.size))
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
            bytes
        }
        // Cut a little at a time until the list itself stops. A deep cut breaks the header or the
        // tail, which is a whole-file failure by design, so only the list may stop early.
        var cut = raw.size - 4
        while (cut > 8) {
            val candidate = raw.copyOf(cut)
            val recovered = try {
                com.fortnitecloud.settings.parseFileRecovering(candidate)
            } catch (error: Exception) {
                null
            }
            if (recovered != null && !recovered.recovered.complete) return candidate
            cut -= 1
        }
        throw AssertionError("no part of this fixture stops inside its setting list")
    }

    private fun open(bytes: ByteArray): JSONObject {
        SettingsBridge.configure(File("src/main/assets/settings-data"))
        return JSONObject(SettingsBridge.openSettings(bytes))
    }

    @Test
    fun the_refusal_sentence_is_one_full_sentence() {
        val line = SettingsEditorWords.PARTIAL_SAVE_REFUSED
        assertTrue("not one sentence", line.endsWith(".") && line.indexOf(". ") == line.lastIndexOf(". "))
        assertFalse("a code is read out", line.contains("HTTP") || line.contains("0x"))
        assertTrue("the refusal does not say nothing was saved", line.contains("Nothing was saved"))
    }

    @Test
    fun a_whole_file_opens_as_a_whole_file() {
        val json = open(whole.readBytes())
        assertTrue("a whole file did not open: ${json.optString("error")}", json.optBoolean("ok"))
        assertFalse("a whole file was called partial", json.optBoolean("partial", true))
        assertEquals("", json.optString("stopped"))
    }

    @Test
    fun a_file_that_stops_partway_keeps_the_settings_before_it_and_says_where() {
        val json = open(cutInsideTheList())
        assertTrue("a partial file did not open: ${json.optString("error")}", json.optBoolean("ok"))
        assertTrue("the stopped file was not marked partial", json.optBoolean("partial"))
        val kept = json.optInt("kept")
        assertTrue("no setting was kept before the stop", kept > 0)
        assertEquals(
            "The file stopped at setting ${kept + 1}, so the settings before it are kept and the rest are not shown.",
            json.optString("stopped")
        )
        assertTrue("the status does not say it stopped", json.optString("status").contains("stopped at setting"))
        assertTrue("the status does not refuse a save", json.optString("status").contains("cannot be saved here"))
        assertTrue("the settings before the stop are not listed", json.getJSONArray("tabs").length() > 0)
    }

    @Test
    fun a_partial_file_cannot_be_saved() {
        assertTrue("a partial file did not open", open(cutInsideTheList()).optBoolean("ok"))
        val refused = try {
            SettingsBridge.buildFile()
            throw AssertionError("a partial file was built")
        } catch (error: IllegalStateException) {
            error
        }
        assertNotNull(refused.message)
        assertEquals(SettingsEditorWords.PARTIAL_SAVE_REFUSED, refused.message)
    }

    @Test
    fun junk_bytes_answer_a_sentence_and_never_throw() {
        val json = open(byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8))
        assertFalse("junk was accepted as a settings file", json.optBoolean("ok", true))
        val error = json.optString("error")
        assertTrue("the error is not one full sentence", error.trim().endsWith("."))
        assertTrue("the error does not say the file could not be read", error.contains("could not be read"))
        assertFalse("the error reads a code out", error.contains("0x"))
    }
}
