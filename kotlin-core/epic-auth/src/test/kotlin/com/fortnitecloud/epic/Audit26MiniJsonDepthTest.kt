package com.fortnitecloud.epic

import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

/** Audit 26 item 4: deeply nested JSON fails normally instead of overflowing the stack. */
class Audit26MiniJsonDepthTest {

    @Test
    fun deeply_nested_text_returns_no_value() {
        val deep = "[".repeat(5000) + "]".repeat(5000)
        assertNull(MiniJson.rawDecode(deep, 0))
    }

    @Test
    fun ordinary_nesting_is_still_read() {
        assertNotNull(MiniJson.rawDecode("""{"a":[1,2]}""", 0))
    }
}
