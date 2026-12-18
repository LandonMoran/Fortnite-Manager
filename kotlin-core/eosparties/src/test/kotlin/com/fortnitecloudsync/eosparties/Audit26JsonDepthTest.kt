package com.fortnitecloudsync.eosparties

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** Audit 26 item 4: deeply nested JSON fails normally instead of overflowing the stack. */
class Audit26JsonDepthTest {

    @Test
    fun deeply_nested_text_throws_a_json_error() {
        val deep = "[".repeat(5000) + "]".repeat(5000)
        try {
            Json.parse(deep)
            fail("deeply nested JSON was accepted")
        } catch (error: Json.JsonError) {
            assertTrue(error.message, error.message.orEmpty().contains("deep"))
        }
    }

    @Test
    fun ordinary_nesting_is_still_read() {
        val value = Json.parse("""{"a":[1,2]}""") as Map<*, *>
        assertEquals(listOf(1L, 2L), value["a"])
    }
}
