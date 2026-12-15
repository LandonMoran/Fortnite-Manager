package com.fortnitecloud.http

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class EpicJsonTest {

    @Test
    fun gson_reads_a_json_object_and_leaves_a_bad_body_as_null() {
        val objectValue = EpicJson.parseObject("""{"name":"Search chests","count":5}""")
        assertEquals("Search chests", EpicJson.stringField(objectValue!!, "name"))
        assertNull(EpicJson.parseObject("not json"))
    }

    @Test
    fun token_repair_returns_the_second_refusal_as_one_sentence() {
        var renewals = 0
        val failure = org.junit.jupiter.api.assertThrows<TokenRepair.StillRefused> {
            TokenRepair.once(
                statusOf = { 401 },
                renew = { renewals += 1; true },
                call = { throw IllegalStateException("401") },
            )
        }
        assertEquals(TokenRepair.REFUSED_AGAIN, failure.message)
        assertEquals(1, renewals)
    }
}
