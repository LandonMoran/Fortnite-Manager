package com.fortnitecloudsync.data

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Audit 26 item 6: a present JSON null is not read as the string "null". */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class Audit26AppBackendJsonTest {

    @Test
    fun present_null_fields_are_not_turned_into_text() {
        val file = parseCloudFile(
            JSONObject(
                """{"uniqueFilename":"fake-file.sav","hash":null,"lastModified":null,"length":12}"""
            )
        )
        assertEquals("fake-file.sav", file!!.uniqueFilename)
        assertNull(file.hash)
        assertNull(file.lastModified)
    }

    @Test
    fun a_null_unique_filename_is_not_a_file_named_null() {
        val file = parseCloudFile(
            JSONObject("""{"uniqueFilename":null,"length":1}""")
        )
        assertNull(file)
    }

    @Test
    fun a_null_last_modified_falls_through_to_the_next_name() {
        val file = parseCloudFile(
            JSONObject("""{"uniqueFilename":"fake-file.sav","lastModified":null,"uploaded":"2026-01-01"}""")
        )
        assertEquals("2026-01-01", file!!.lastModified)
    }
}
