package com.github.melancholic.fintrace.feature.statistics

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import com.github.melancholic.fintrace.core.domain.Amount
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus
import kotlin.test.Test
import kotlin.test.assertEquals

private fun units(value: Long) = Amount(value * 10_000)

class BalanceChartTest {
    // 100 wide an item; 100 is at the top, zero in the middle, -100 at the bottom.
    private fun runs(vararg amounts: Long?) = balanceRuns(
        amounts.map { it?.let(::units) },
        Plot(Rect(10f, 0f, 10f + 100f * amounts.size, 100f), axisOf(listOf(units(-100), units(100))), amounts.size),
    )

    private fun at(x: Int, y: Int) = Offset(x.toFloat(), y.toFloat())

    @Test
    fun `a balance holds across its item and steps at the next`() {
        assertEquals(listOf(listOf(at(10, 50), at(110, 50), at(110, 0), at(210, 0))), runs(0, 100))
    }

    @Test
    fun `one point is a line across the chart`() {
        assertEquals(listOf(listOf(at(10, 0), at(110, 0))), runs(100))
    }

    @Test
    fun `a point without an amount breaks the line`() {
        assertEquals(
            listOf(listOf(at(10, 0), at(110, 0)), listOf(at(210, 0), at(310, 0))),
            runs(100, null, 100),
        )
    }

    @Test
    fun `below zero is under the middle`() {
        assertEquals(listOf(listOf(at(10, 100), at(110, 100))), runs(-100))
    }

    @Test
    fun `nothing to draw without points or amounts`() {
        assertEquals(emptyList(), runs())
        assertEquals(emptyList(), runs(null, null))
    }

    private fun days(from: LocalDate, count: Int) = List(count) { from.plus(it, DateTimeUnit.DAY) }

    @Test
    fun `a month is named by every seventh day and its last`() {
        assertEquals(listOf(0, 7, 14, 21, 30), balanceLabelled(days(LocalDate(2027, 1, 1), 31), byMonth = false))
    }

    @Test
    fun `a running month keeps its first and last day`() {
        assertEquals(listOf(0, 2), balanceLabelled(days(LocalDate(2027, 2, 1), 3), byMonth = false))
        assertEquals(listOf(0), balanceLabelled(days(LocalDate(2027, 2, 1), 1), byMonth = false))
        assertEquals(emptyList(), balanceLabelled(emptyList(), byMonth = false))
    }

    @Test
    fun `days of several months are named where a month begins`() {
        assertEquals(listOf(0, 31, 59), balanceLabelled(days(LocalDate(2027, 1, 1), 70), byMonth = false))
    }

    private fun months(from: Int, count: Int) = List(count) { LocalDate(2026, from, 1).plus(it, DateTimeUnit.MONTH) }

    @Test
    fun `up to a year of months names each`() {
        assertEquals(List(12) { it }, balanceLabelled(months(3, 12), byMonth = true))
    }

    @Test
    fun `more than a year of months names each January`() {
        assertEquals(listOf(10, 22), balanceLabelled(months(3, 24), byMonth = true))
    }
}
