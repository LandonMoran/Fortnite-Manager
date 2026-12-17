package com.fortnitecloudsync.eosparties

import org.junit.Assert.assertEquals
import org.junit.Test

private const val AUDIT21_ME = "abcdefabcdefabcdefabcdefabcdefab"

private fun fakeId(index: Int): String = String.format("%032x", index + 1)

/** Audit 21 item 11: one failed name batch must not stop later batches. */
class Audit21FriendsBatchTest {

    private class Step(val response: PartyResponse? = null, val error: Boolean = false)

    private class Script(private val steps: MutableList<Step>) : PartyTransport {
        val requests = mutableListOf<PartyRequest>()

        override fun send(request: PartyRequest): PartyResponse {
            requests.add(request)
            val step = if (steps.isEmpty()) Step(PartyResponse(500, "{}")) else steps.removeAt(0)
            if (step.error) throw java.io.IOException("connection reset")
            return step.response!!
        }
    }

    private fun summary(count: Int): String {
        val rows = (0 until count).joinToString(",") {
            """{"accountId":"${fakeId(it)}","groups":["FRIEND"]}"""
        }
        return """{"friends":[$rows]}"""
    }

    private fun accountRow(id: String, name: String): String =
        """[{"id":"$id","displayName":"$name"}]"""

    private fun reader(transport: PartyTransport): Friends = Friends(
        transport = transport,
        accessToken = { "test-token" },
        accountId = AUDIT21_ME,
        newCorrelationId = { "test-correlation" }
    )

    private fun checkLaterBatchReads(transport: Script) {
        val list = reader(transport).all()
        assertEquals(21, list.size)
        assertEquals("Last", list.first { it.accountId == fakeId(20) }.displayName)
        assertEquals("read both batches", 3, transport.requests.size)
        assertEquals(true, transport.requests[2].url.contains("accountId=${fakeId(20)}"))
    }

    @Test
    fun a_transport_error_in_the_first_batch_still_reads_the_next_batch() {
        val transport = Script(
            mutableListOf(
                Step(PartyResponse(200, summary(21))),
                Step(error = true),
                Step(PartyResponse(200, accountRow(fakeId(20), "Last")))
            )
        )
        checkLaterBatchReads(transport)
    }

    @Test
    fun a_non_success_in_the_first_batch_still_reads_the_next_batch() {
        val transport = Script(
            mutableListOf(
                Step(PartyResponse(200, summary(21))),
                Step(PartyResponse(500, "{}")),
                Step(PartyResponse(200, accountRow(fakeId(20), "Last")))
            )
        )
        checkLaterBatchReads(transport)
    }

    @Test
    fun a_non_list_body_in_the_first_batch_still_reads_the_next_batch() {
        val transport = Script(
            mutableListOf(
                Step(PartyResponse(200, summary(21))),
                Step(PartyResponse(200, """{"error":"no"}""")),
                Step(PartyResponse(200, accountRow(fakeId(20), "Last")))
            )
        )
        checkLaterBatchReads(transport)
    }
}
