package com.github.melancholic.fintrace.core.ui

import kotlinx.datetime.YearMonth
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.Test
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "en-rUS")
class MonthFormatTest {
    @Test
    fun `a month is written with its year, or short without one`() {
        assertEquals("January 2027", formatMonth(YearMonth(2027, 1)))
        assertEquals("Jan", formatShortMonth(YearMonth(2027, 1)))
    }
}
