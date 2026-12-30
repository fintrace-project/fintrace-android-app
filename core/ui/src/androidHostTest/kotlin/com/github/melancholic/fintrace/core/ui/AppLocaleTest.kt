package com.github.melancholic.fintrace.core.ui

import com.github.melancholic.fintrace.core.domain.Amount
import com.github.melancholic.fintrace.core.domain.Money
import com.github.melancholic.fintrace.core.domain.Ratio
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.YearMonth
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.Test
import kotlin.test.assertEquals

// A Russian phone: every word and mark the app writes is still English.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "ru-rRU")
class AppLocaleTest {
    private val day = LocalDate(2027, 2, 3)
    private val evening = LocalDateTime(2027, 2, 3, 17, 5)

    @Test
    fun `dates, months and weekdays are English`() {
        assertEquals("3 Feb", formatDate(day, day))
        assertEquals("3 Feb 2027", formatDate(day, LocalDate(2028, 1, 1)))
        assertEquals("May 2027", formatMonth(YearMonth(2027, 5)))
        assertEquals("May", formatShortMonth(YearMonth(2027, 5)))
        // British English's own short form.
        assertEquals("Sept", formatShortMonth(YearMonth(2027, 9)))
        assertEquals("Wednesday 3 February", formatUtc(1_801_612_800, "EEEEdMMMM"))
    }

    @Test
    fun `the clock is the phone's, its words are not`() {
        assertEquals("17:05", formatTime(evening))
    }

    @Test
    @Config(qualifiers = "en-rUS")
    fun `a phone on a twelve hour clock keeps it`() {
        assertEquals("5:05\u202fpm", formatTime(evening))
        assertEquals("12:05\u202fam", formatTime(LocalDateTime(2027, 2, 3, 0, 5)))
        assertEquals("12:05\u202fpm", formatTime(LocalDateTime(2027, 2, 3, 12, 5)))
    }

    @Test
    fun `amounts, percentages and rates are written the English way`() {
        assertEquals("−€1,234,567.50", formatMoney(Money(Amount(-12_345_675_000), "EUR")))
        assertEquals("€25K", formatAxisAmount(Money(Amount(250_000_000), "EUR")))
        assertEquals("22%", formatRatio(Ratio(2150)))
        assertEquals("1,234.5", formatRate("1234.5"))
        assertEquals('.', decimalSeparator())
        assertEquals("€", currencySymbol("EUR"))
    }

    // German numbers under English words would read "22 %" and "1,5" beside "€1.50".
    @Test
    @Config(qualifiers = "de-rDE")
    fun `the region brings none of its separators`() {
        assertEquals("€2,000", formatAxisAmount(Money(Amount(20_000_000), "EUR")))
        assertEquals("22%", formatRatio(Ratio(2150)))
        assertEquals('.', decimalSeparator())
    }
}
