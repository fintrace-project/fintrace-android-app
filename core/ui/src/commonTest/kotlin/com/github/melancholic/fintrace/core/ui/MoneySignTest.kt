package com.github.melancholic.fintrace.core.ui

import com.github.melancholic.fintrace.core.domain.Amount
import kotlin.test.Test
import kotlin.test.assertEquals

class MoneySignTest {
    private fun signs(sign: MoneySign) = listOf(-1L, 0L, 1L).map { signOf(Amount(it), sign) }

    @Test
    fun `a sign is the amount's own or the kind's`() {
        assertEquals(listOf("−", "", ""), signs(MoneySign.OWN))
        assertEquals(listOf("−", "", "+"), signs(MoneySign.ALWAYS))
        assertEquals("+", signOf(Amount(1), MoneySign.PLUS))
        assertEquals("−", signOf(Amount(1), MoneySign.MINUS))
    }
}
