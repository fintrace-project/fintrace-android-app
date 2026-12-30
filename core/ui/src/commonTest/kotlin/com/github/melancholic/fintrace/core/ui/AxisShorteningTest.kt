package com.github.melancholic.fintrace.core.ui

import com.github.melancholic.fintrace.core.domain.Amount
import kotlin.test.Test
import kotlin.test.assertEquals

class AxisShorteningTest {
    // Whole units and hundredths, as ten-thousandths.
    private fun short(units: Long, hundredths: Long = 0) = shortened(units * 10_000 + hundredths * 100)

    private fun of(
        units: Long,
        suffix: String,
        hundredths: Long = 0
    ) = ShortAmount(Amount(units * 10_000 + hundredths * 100), suffix)

    @Test
    fun `below ten thousand the figure is whole, to the hundredth`() {
        assertEquals(of(0, ""), short(0))
        assertEquals(of(9_999, ""), short(9_999))
        assertEquals(of(2, "", 35), shortened(23_450))
    }

    @Test
    fun `from ten thousand it is counted in thousands and more`() {
        assertEquals(of(10, "K"), short(10_000))
        assertEquals(of(12, "M", 35), short(12_345_678))
        assertEquals(of(250, "B"), short(250_000_000_000))
    }

    @Test
    fun `a figure rounding up to a thousand takes the next letter`() {
        assertEquals(of(1, "M"), short(999_999))
        assertEquals(of(1, "T"), short(999_999_999_999, 99))
    }

    @Test
    fun `the largest amount does not overflow`() {
        assertEquals(of(922, "T", 34), shortened(Long.MAX_VALUE))
    }
}
