package com.github.melancholic.fintrace.core.domain

import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PeriodTest {
    private val today = LocalDate(2027, 2, 3)

    @Test
    fun `a past month and a past year are asked for whole`() {
        assertEquals(Bounds(LocalDate(2027, 1, 1), LocalDate(2027, 1, 31)), month(2027, 1).bounds(today))
        assertEquals(Bounds(LocalDate(2026, 1, 1), LocalDate(2026, 12, 31)), Period.Year(2026).bounds(today))
    }

    @Test
    fun `a running month and a running year end today`() {
        assertEquals(Bounds(LocalDate(2027, 2, 1), today), month(2027, 2).bounds(today))
        assertEquals(Bounds(LocalDate(2027, 1, 1), today), Period.Year(2027).bounds(today))
    }

    @Test
    fun `the first and the last day of a month are in it`() {
        val first = LocalDate(2027, 2, 1)
        val last = LocalDate(2027, 2, 28)

        assertEquals(Bounds(first, first), month(2027, 2).bounds(first))
        assertEquals(Bounds(first, last), month(2027, 2).bounds(last))
    }

    @Test
    fun `February has 29 days in a leap year alone`() {
        assertEquals(LocalDate(2028, 2, 29), month(2028, 2).last)
        assertEquals(LocalDate(2027, 2, 28), month(2027, 2).last)
        assertEquals(LocalDate(2100, 2, 28), month(2100, 2).last)
    }

    @Test
    fun `all time starts where Core says and ends today`() = assertEquals(Bounds(null, today), Period.AllTime.bounds(today))

    @Test
    fun `a period not begun has no bounds`() {
        assertNull(month(2027, 3).bounds(today))
        assertNull(Period.Year(2028).bounds(today))
        assertNull(month(2027, 3).sixMonths(today))
    }

    @Test
    fun `a running period keeps its own last day`() {
        assertEquals(LocalDate(2027, 2, 28), month(2027, 2).last)
        assertEquals(LocalDate(2027, 12, 31), Period.Year(2027).last)
    }

    @Test
    fun `a change is measured from the day before`() {
        assertEquals(LocalDate(2026, 12, 31), month(2027, 1).before)
        assertEquals(LocalDate(2028, 2, 29), month(2028, 3).before)
        assertEquals(LocalDate(2025, 12, 31), Period.Year(2026).before)
    }

    @Test
    fun `a month steps over a year's end both ways`() {
        assertEquals(month(2026, 12), month(2027, 1).previous())
        assertEquals(month(2027, 1), month(2026, 12).next(today))
        assertEquals(Period.Year(2026), Period.Year(2027).previous())
        assertEquals(Period.Year(2027), Period.Year(2026).next(today))
    }

    @Test
    fun `there is no step past the running period`() {
        assertNull(month(2027, 2).next(today))
        assertNull(Period.Year(2027).next(today))
    }

    @Test
    fun `a period begins to be a step on its first day`() {
        assertNull(month(2027, 1).next(LocalDate(2027, 1, 31)))
        assertEquals(month(2027, 2), month(2027, 1).next(LocalDate(2027, 2, 1)))
    }

    @Test
    fun `six months end with the month picked, over a year's end`() {
        assertEquals(Bounds(LocalDate(2026, 8, 1), LocalDate(2027, 1, 31)), month(2027, 1).sixMonths(today))
        assertEquals(Bounds(LocalDate(2026, 9, 1), today), month(2027, 2).sixMonths(today))
    }

    @Test
    fun `six months end with a past year's December, and with the current month otherwise`() {
        assertEquals(Bounds(LocalDate(2026, 7, 1), LocalDate(2026, 12, 31)), Period.Year(2026).sixMonths(today))
        assertEquals(Bounds(LocalDate(2026, 9, 1), today), Period.Year(2027).sixMonths(today))
        assertEquals(Bounds(LocalDate(2026, 9, 1), today), Period.AllTime.sixMonths(today))
    }

    private fun month(year: Int, month: Int) = Period.Month(YearMonth(year, month))
}
