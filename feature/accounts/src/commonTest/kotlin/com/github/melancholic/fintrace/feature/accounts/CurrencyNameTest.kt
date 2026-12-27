package com.github.melancholic.fintrace.feature.accounts

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CurrencyNameTest {
    private val all = currencyNames(listOf("CHF|Swiss Franc", "EUR|Euro", "USD|US Dollar"))

    @Test
    fun `those used here come first and are not listed again`() {
        val (here, others) = currencyChoices(all, listOf("USD", "EUR", "USD"))

        assertEquals(listOf("EUR", "USD"), here.map { it.code })
        assertEquals(listOf("CHF"), others.map { it.code })
    }

    @Test
    fun `a currency the list does not know is named by its code`() {
        val (here, _) = currencyChoices(all, listOf("XCG"))

        assertEquals(listOf(CurrencyName("XCG", "XCG")), here)
    }

    @Test
    fun `a search reads the code, the name and the sign`() {
        val dollar = all.last()

        assertTrue(dollar.matches("usd", "$"))
        assertTrue(dollar.matches(" doll ", "$"))
        assertTrue(dollar.matches("$", "$"))
        assertFalse(dollar.matches("franc", "$"))
    }
}
