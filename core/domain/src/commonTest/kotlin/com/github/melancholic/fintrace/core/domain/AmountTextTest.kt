package com.github.melancholic.fintrace.core.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class AmountTextTest {
    private fun type(text: String, signed: Boolean = false) =
        text.indices.fold(AmountText(signed = signed)) { field, i -> field.typed(field.text + text[i]) }

    @Test
    fun `an amount is read with either separator`() {
        mapOf(
            "12.5" to 125_000L,
            "12,5" to 125_000L,
            "0,0001" to 1L,
            "480" to 4_800_000L,
            "480." to 4_800_000L,
            ".5" to 5_000L,
            "007" to 70_000L,
            "0" to 0L,
            "999999999999.9999" to 9_999_999_999_999_999L,
        ).forEach { (text, expected) -> assertEquals(expected, type(text).amount?.tenThousandths, text) }
    }

    @Test
    fun `what is not an amount yet has none`() {
        listOf("", ".", ",").forEach { assertNull(AmountText(it).amount, it) }
        listOf("", "-", "-.").forEach { assertNull(AmountText(it, signed = true).amount, it) }
        assertNull(AmountText("abc").amount)
        assertNull(AmountText("-5").amount)
    }

    @Test
    fun `typing stops at 12 digits before the separator and 4 after`() {
        assertEquals("123456789012", type("1234567890123").text)
        assertEquals("123456789012.1234", type("123456789012.12345").text)
    }

    @Test
    fun `what could never become an amount changes nothing`() {
        val field = AmountText("12.5")

        listOf("12.5.", "12.5,", "12.5a", "12.5 ", "+12.5", "-12.5", "1 200", "12.5e3", "٣").forEach {
            assertEquals(field, field.typed(it), it)
        }
    }

    @Test
    fun `a minus is taken only at the start of a signed field`() {
        assertEquals("5", type("-5").text)
        assertEquals(-50_000L, type("-5", signed = true).amount?.tenThousandths)
        assertEquals("5", type("5-", signed = true).text)
        assertEquals("-", type("--", signed = true).text)
    }

    @Test
    fun `everything typed can be deleted`() {
        val field = AmountText.of(Amount(1_234_567_890_123_4567))

        val emptied = generateSequence(field) { if (it.text.isEmpty()) null else it.typed(it.text.dropLast(1)) }

        assertEquals("", emptied.take(field.text.length + 1).last().text)
    }

    @Test
    fun `an amount survives being put into a field`() {
        listOf(0L, 1L, 125_000L, 4_800_000L, 9_999_999_999_999_999L, Long.MAX_VALUE).forEach {
            assertEquals(Amount(it), AmountText.of(Amount(it)).amount)
            assertEquals(Amount(-it), AmountText.of(Amount(-it), signed = true).amount)
        }
        assertEquals("12.5", AmountText.of(Amount(125_000)).text)
        assertEquals("-0.05", AmountText.of(Amount(-500), signed = true).text)
        assertEquals("480", AmountText.of(Amount(4_800_000)).text)
    }

    @Test
    fun `a negative amount has no place in a field without a sign`() {
        assertFailsWith<IllegalArgumentException> { AmountText.of(Amount(-1)) }
    }
}
