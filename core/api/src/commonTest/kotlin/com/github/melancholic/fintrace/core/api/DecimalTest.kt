package com.github.melancholic.fintrace.core.api

import com.github.melancholic.fintrace.core.api.contract.ConvertedCurrencyResponse
import com.github.melancholic.fintrace.core.api.contract.CreateBalanceAnchorRequest
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.encodeToJsonElement
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull

class DecimalTest {
    @Test
    fun `amounts convert to ten-thousandths exactly`() {
        val cases = mapOf(
            "0" to 0L,
            "-0.0" to 0L,
            "-12.5" to -125_000L,
            "0.0001" to 1L,
            "480.0000" to 4_800_000L,
            "1.500000000" to 15_000L,
            "12345678901.2345" to 123_456_789_012_345L,
            "90071992547409.9301" to 900_719_925_474_099_301L,
            "1E+3" to 10_000_000L,
            "25e-4" to 25L,
            "0E-10" to 0L,
            "922337203685477.5807" to Long.MAX_VALUE,
            "-922337203685477.5808" to Long.MIN_VALUE,
        )

        cases.forEach { (literal, expected) ->
            assertEquals(expected, Decimal(literal).toTenThousandths(), literal)
        }
    }

    @Test
    fun `an amount that does not fit fails instead of wrapping or rounding`() {
        listOf(
            "922337203685477.5808",
            "-922337203685477.5809",
            "999999999999999.9999",
            "1e30",
            "1e99999999999999999999",
            "0.00001",
            "1.23456",
            "1e-5",
        ).forEach { literal ->
            assertFailsWith<ArithmeticException>(literal) { Decimal(literal).toTenThousandths() }
        }
    }

    @Test
    fun `ten-thousandths are written without a fraction they do not need`() {
        val cases = mapOf(
            0L to "0",
            1L to "0.0001",
            -125_000L to "-12.5",
            4_800_000L to "480",
            Long.MAX_VALUE to "922337203685477.5807",
            Long.MIN_VALUE to "-922337203685477.5808",
        )

        cases.forEach { (value, expected) ->
            assertEquals(expected, Decimal.ofTenThousandths(value).toString())
        }
    }

    @Test
    fun `only a JSON number is a decimal`() {
        listOf("", "1.", ".5", "+1", "01", "NaN", "Infinity", "1,5", "1}").forEach { literal ->
            assertFailsWith<IllegalArgumentException>(literal) { Decimal(literal) }
        }
    }

    @Test
    fun `a refused value is not in the message`() {
        val notNumber = assertFailsWith<IllegalArgumentException> { Decimal("777secret") }
        val tooLong = assertFailsWith<ArithmeticException> { Decimal("777.77777").toTenThousandths() }
        val noOffset = assertFailsWith<IllegalArgumentException> { OffsetTimestamp.parse("2026-12-24T10:15:30") }

        generateSequence<Throwable>(noOffset) { it.cause }
            .plus(notNumber)
            .plus(tooLong)
            .forEach { assertFalse("777" in it.toString() || "2026" in it.toString(), it.toString()) }
    }

    @Test
    fun `the digits of a number survive reading and writing`() {
        val json = """{"currency":"EUR","total":90071992547409.9301,"rate":0.12345678901234567890123,"share":null}"""

        val read = CoreJson.decodeFromString<ConvertedCurrencyResponse>(json)

        assertEquals("90071992547409.9301", read.total.toString())
        assertEquals("0.12345678901234567890123", read.rate.toString())
        assertNull(read.share)
        assertEquals(
            """{"currency":"EUR","total":90071992547409.9301,"rate":0.12345678901234567890123}""",
            CoreJson.encodeToString(read),
        )
    }

    @Test
    fun `a number is written as a number through the tree encoder too`() {
        val request = CreateBalanceAnchorRequest(Decimal("-90071992547409.9301"))

        assertEquals("""{"value":-90071992547409.9301}""", CoreJson.encodeToJsonElement(request).toString())
    }

    @Test
    fun `a quoted number is refused`() {
        assertFailsWith<SerializationException> {
            CoreJson.decodeFromString<CreateBalanceAnchorRequest>("""{"value":"12.5"}""")
        }
    }
}
