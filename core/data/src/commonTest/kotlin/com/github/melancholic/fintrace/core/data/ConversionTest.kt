package com.github.melancholic.fintrace.core.data

import com.github.melancholic.fintrace.core.api.CoreJson
import com.github.melancholic.fintrace.core.api.contract.PagedListResponseWorkspaceFeedItemDTO
import com.github.melancholic.fintrace.core.api.contract.WorkspaceFeedItemDTO
import kotlinx.serialization.SerializationException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

private fun operation(
    amount: String,
    kind: String = "EXPENSE",
    at: String = "2027-02-03T01:30:00+05:00"
) = """{"cursor":"c","id":"o1","accountId":"a1","currency":"EUR","categoryId":"k1","kind":"$kind","amount":$amount,
        "occurredAt":"$at","recordedAt":"2027-02-03T10:00:00Z","type":"OPERATION"}"""

private fun item(json: String): WorkspaceFeedItemDTO = CoreJson
    .decodeFromString<PagedListResponseWorkspaceFeedItemDTO>("""{"items":[$json],"page":{}}""")
    .items
    .single()

class ConversionTest {
    @Test
    fun `an expense is stored negative and an income positive, to the fourth decimal`() {
        assertEquals(-1_234_567_890_123_456_789, item(operation("123456789012345.6789")).rows("w1").single().amount)
        assertEquals(1, item(operation("0.0001", kind = "INCOME")).rows("w1").single().amount)
    }

    @Test
    fun `the day is the date at the entry's own offset`() {
        val row = item(operation("1")).rows("w1").single()

        // 20:30 of the 2nd in UTC.
        assertEquals("2027-02-03", row.local_day)
        assertEquals(18_000, row.offset_seconds)
        assertEquals(1_801_600_200_000_000, row.occurred_at)
    }

    @Test
    fun `a transfer is two rows under its transfer id`() {
        val transfer = """{"cursor":"c","id":"t1","occurredAt":"2027-02-03T10:00:00+02:00",
            "recordedAt":"2027-02-03T10:00:00Z","type":"TRANSFER","rate":1.045000,
            "source":{"operationId":"o2","accountId":"a1","currency":"EUR","amount":100},
            "target":{"operationId":"o3","accountId":"a2","currency":"USD","amount":104.5}}"""

        val (source, target) = item(transfer).rows("w1")

        assertEquals(listOf("t1", "t1"), listOf(source.id, target.id))
        assertEquals("SOURCE" to -1_000_000L, source.side to source.amount)
        assertEquals("TARGET" to 1_045_000L, target.side to target.amount)
        assertEquals("1.045000", source.rate)
        assertEquals(null, source.category_id)
    }

    @Test
    fun `an operation of a transfer's kind cannot be read`() {
        assertFailsWith<SerializationException> { item(operation("1", kind = "TRANSFER")).rows("w1") }
    }
}
