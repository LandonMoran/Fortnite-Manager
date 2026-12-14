package com.fortnitecloudsync.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Style rows used to read the channel and the tag exactly as Epic sent them, so a
 * code such as `style_01` was read out. They now use the same word tidy as the
 * rest of the locker.
 */
class StyleWordTest {

    @Test
    fun a_raw_style_code_is_read_as_words() {
        assertEquals("Style 01", styleWord("style_01"))
        assertEquals("Material", styleWord("Material"))
        assertEquals("Gold", styleWord(" gold "))
    }

    @Test
    fun a_style_row_never_reads_an_underscore() {
        val sentence = styleSentence("style_01", "green_style", false)
        assertFalse("an underscore is read out", sentence.contains("_"))
        assertEquals("Style 01: Green style, off", sentence)
    }

    @Test
    fun a_style_row_still_says_whether_it_is_on() {
        assertEquals("Style: Off, on", styleSentence("Style", "Off", true))
    }

    @Test
    fun a_row_with_no_channel_still_says_something_true() {
        val sentence = styleSentence("", "", false)
        assertTrue("the row is silent", sentence.isNotBlank())
        assertFalse("the row starts with a colon", sentence.startsWith(":"))
    }
}
