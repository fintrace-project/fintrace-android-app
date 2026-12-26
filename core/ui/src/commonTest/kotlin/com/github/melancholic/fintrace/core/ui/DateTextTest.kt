package com.github.melancholic.fintrace.core.ui

import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals

class DateTextTest {
    @Test
    fun `today and yesterday have names, across a month and a year too`() {
        val today = LocalDate(2027, 1, 1)

        assertEquals(NamedDay.TODAY, namedDay(today, today))
        assertEquals(NamedDay.YESTERDAY, namedDay(LocalDate(2026, 12, 31), today))
        assertEquals(null, namedDay(LocalDate(2026, 12, 30), today))
        assertEquals(null, namedDay(LocalDate(2027, 1, 2), today))
        assertEquals(NamedDay.YESTERDAY, namedDay(LocalDate(2027, 2, 28), LocalDate(2027, 3, 1)))
    }

    @Test
    fun `the year is said only when it is not this one`() {
        val today = LocalDate(2027, 1, 1)

        assertEquals("dMMM", skeletonFor(LocalDate(2027, 12, 31), today, "dMMM"))
        assertEquals("ydMMM", skeletonFor(LocalDate(2026, 12, 31), today, "dMMM"))
        assertEquals("ydMMM", skeletonFor(LocalDate(2028, 1, 1), today, "dMMM"))
    }
}
