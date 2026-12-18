package com.fortnitecloud.settings

import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import java.io.ByteArrayOutputStream

/** Audit 24 item 10: deeply nested type names and values fail with SettingsFileError. */
class Audit24SettingsDepthTest {

    private fun writeI32(out: ByteArrayOutputStream, value: Int) {
        for (i in 0 until 4) out.write((value ushr (8 * i)) and 0xFF)
    }

    private fun writeFString(out: ByteArrayOutputStream, text: String) {
        writeI32(out, text.length + 1)
        out.write(text.toByteArray(Charsets.ISO_8859_1))
        out.write(0)
    }

    @Test
    fun deeply_nested_type_parameters_throw_settings_file_error() {
        val out = ByteArrayOutputStream()
        val depth = 80
        repeat(depth) {
            writeFString(out, "StructProperty")
            writeI32(out, 1)
        }
        writeFString(out, "IntProperty")
        writeI32(out, 0)

        assertThrows(SettingsFileError::class.java) {
            readTypeName(Reader(out.toByteArray()))
        }
    }

    @Test
    fun deeply_nested_container_values_throw_settings_file_error() {
        var type = TypeName("IntProperty")
        val depth = 80
        repeat(depth) { type = TypeName("ArrayProperty", listOf(type)) }
        val out = ByteArrayOutputStream()
        repeat(depth) { writeI32(out, 1) }
        writeI32(out, 0)

        assertThrows(SettingsFileError::class.java) {
            readValue(Reader(out.toByteArray()), type, top = true)
        }
    }
}
