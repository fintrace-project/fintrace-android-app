package com.github.melancholic.fintrace.core.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class StatisticsFilterTest {
    private val card = AccountId("card")
    private val cash = AccountId("cash")

    @Test
    fun `the order accounts were picked in does not matter`() {
        val filter = StatisticsFilter(setOf(card, cash), "EUR")

        assertEquals(filter, StatisticsFilter(setOf(cash, card), "EUR"))
        assertEquals(filter.hashCode(), StatisticsFilter(setOf(cash, card), "EUR").hashCode())
    }

    @Test
    fun `other accounts or another currency are another filter`() {
        val filter = StatisticsFilter(setOf(card), "EUR")

        assertNotEquals(filter, StatisticsFilter(setOf(card, cash), "EUR"))
        assertNotEquals(filter, StatisticsFilter(setOf(card), "USD"))
    }

    @Test
    fun `transfers count for exactly one account picked`() {
        assertFalse(StatisticsFilter().countsTransfers)
        assertTrue(StatisticsFilter(setOf(card)).countsTransfers)
        assertFalse(StatisticsFilter(setOf(card, cash)).countsTransfers)
    }
}
