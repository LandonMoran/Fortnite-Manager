package com.fortnitecloud.cloudsync

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Audit 27 item 9: deeply nested JSON fails normally instead of overflowing the stack. */
class Audit27JsonDepthTest {

    @Test
    fun deeply_nested_json_is_refused() {
        val deep = "[".repeat(5000) + "]".repeat(5000)
        val error = assertThrows(CloudRequestException::class.java) {
            JsonValue.parse(deep)
        }
        assertTrue(error.message.orEmpty().contains("deep"), error.message)
    }

    @Test
    fun ordinary_nesting_is_still_read() {
        val map = JsonValue.parse("""{"a":[1,2]}""") as Map<*, *>
        val list = map["a"] as List<*>
        assertEquals(2, list.size)
        assertEquals("1", list[0].toString())
        assertEquals("2", list[1].toString())
    }
}
