package com.github.melancholic.fintrace.core.ui

import com.github.melancholic.fintrace.core.domain.Amount
import com.github.melancholic.fintrace.core.domain.DailySpending
import com.github.melancholic.fintrace.core.domain.Fetched
import com.github.melancholic.fintrace.core.domain.Money
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

class FeedSpendingTest {
    private val pulled = Instant.parse("2027-02-03T08:00:00Z")
    private val first = LocalDate(2027, 2, 1)
    private val second = LocalDate(2027, 2, 2)

    private fun eur(units: Long) = Money(Amount(units * 10_000), "EUR")

    private fun usd(units: Long) = Money(Amount(units * 10_000), "USD")

    private fun answer(vararg days: DailySpending.Day, at: Instant = pulled) = Fetched(DailySpending("EUR", emptyList(), days.toList()), at)

    private fun spent(day: LocalDate, units: Long) = DailySpending.Day(day, eur(units).amount)

    @Test
    fun `each day has its figure, and one with nothing spent has none`() {
        val answers = listOf(answer(spent(first, 20), spent(second, 0)), null)

        assertEquals(mapOf(first to listOf(eur(20))), spentByDay(answers, emptySet(), pulled))
    }

    @Test
    fun `a day changed here has none`() {
        val answers = listOf(answer(spent(first, 20), spent(second, 30)))

        assertEquals(mapOf(second to listOf(eur(30))), spentByDay(answers, setOf(first), pulled))
    }

    @Test
    fun `an answer older than the last pull gives none`() {
        val old = answer(spent(first, 20), at = pulled - 1.seconds)

        assertEquals(emptyMap(), spentByDay(listOf(old), emptySet(), pulled))
    }

    @Test
    fun `where a rate is missing each currency stands apart`() {
        val answers = listOf(
            answer(
                DailySpending.Day(first, eur(20).amount, apart = listOf(eur(20), usd(5))),
                DailySpending.Day(second, null, apart = listOf(usd(7))),
            ),
        )

        assertEquals(mapOf(first to listOf(eur(20), usd(5)), second to listOf(usd(7))), spentByDay(answers, emptySet(), pulled))
    }
}
