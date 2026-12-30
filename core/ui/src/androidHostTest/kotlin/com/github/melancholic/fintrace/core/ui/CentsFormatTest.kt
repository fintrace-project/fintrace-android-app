package com.github.melancholic.fintrace.core.ui

import com.github.melancholic.fintrace.core.domain.Amount
import com.github.melancholic.fintrace.core.domain.Money
import kotlinx.datetime.DayOfWeek
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.Test
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "en-rUS")
class CentsFormatTest {
    @Test
    fun `four decimals are written as two`() {
        assertEquals("€22.83", formatMoneyToCents(Money(Amount(228_333), "EUR")))
        assertEquals("€22.84", formatMoneyToCents(Money(Amount(228_367), "EUR")))
        assertEquals("€45.00", formatMoneyToCents(Money(Amount(450_000), "EUR")))
        assertEquals("−€1.50", formatMoneyToCents(Money(Amount(-15_000), "EUR")))
    }

    @Test
    fun `a weekday is written in full, or short`() {
        assertEquals("Monday", formatWeekday(DayOfWeek.MONDAY))
        assertEquals("Sun", formatShortWeekday(DayOfWeek.SUNDAY))
    }
}
