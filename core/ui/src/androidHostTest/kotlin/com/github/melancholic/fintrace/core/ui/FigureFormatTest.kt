package com.github.melancholic.fintrace.core.ui

import com.github.melancholic.fintrace.core.domain.Amount
import com.github.melancholic.fintrace.core.domain.Money
import com.github.melancholic.fintrace.core.domain.Ratio
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.Test
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "en-rUS")
class FigureFormatTest {
    private fun axis(tenThousandths: Long, currency: String = "EUR") = formatAxisAmount(Money(Amount(tenThousandths), currency))

    @Test
    fun `an axis amount has no minor units unless it needs them`() {
        assertEquals(listOf("€0", "€2,000", "−€500", "€2.50"), listOf(0L, 20_000_000, -5_000_000, 25_000).map { axis(it) })
        assertEquals("€0", axis(-10))
    }

    @Test
    fun `a long amount is short on the axis`() {
        assertEquals("€25K", axis(250_000_000))
        assertEquals("−€1.5M", axis(-15_000_000_000))
        assertEquals("€1T", axis(9_999_999_999_999_900))
    }

    @Test
    fun `a currency without minor units is written without them`() {
        assertEquals("¥2,000", axis(20_000_000, "JPY"))
        assertEquals("¥150K", axis(1_500_000_000, "JPY"))
    }

    @Test
    fun `a percentage is the phone's`() {
        assertEquals("22%", formatRatio(Ratio(2150)))
        assertEquals("−<1%", formatRatio(Ratio(-5)))
    }

    @Test
    @Config(qualifiers = "de-rDE")
    fun `another language places the signs its own way`() {
        assertEquals("2.000\u00a0€", axis(20_000_000))
        assertEquals("−1,5M\u00a0€", axis(-15_000_000_000))
        assertEquals("22\u00a0%", formatRatio(Ratio(2150)))
        assertEquals("<1\u00a0%", formatRatio(Ratio(40)))
    }
}
