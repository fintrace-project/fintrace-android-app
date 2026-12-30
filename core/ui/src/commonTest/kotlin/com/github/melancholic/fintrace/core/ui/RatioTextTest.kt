package com.github.melancholic.fintrace.core.ui

import com.github.melancholic.fintrace.core.domain.Ratio
import kotlin.test.Test
import kotlin.test.assertEquals

class RatioTextTest {
    private fun texts(vararg ratios: Long) = ratios.map { value -> ratioText(Ratio(value)) { "$it%" } }

    @Test
    fun `a ratio is a whole percentage, a half going away from zero`() {
        assertEquals(listOf("21%", "22%", "22%"), texts(2149, 2150, 2249))
        assertEquals(listOf("1%", "99%", "100%"), texts(100, 9949, 9950))
    }

    @Test
    fun `a share too small for a whole percent is not zero`() {
        assertEquals(listOf("0%", "<1%", "<1%"), texts(0, 1, 99))
    }

    @Test
    fun `a negative ratio has the app's minus, and one over the whole stays as it is`() {
        assertEquals(listOf("−21%", "−22%", "−<1%"), texts(-2149, -2150, -40))
        assertEquals(listOf("215%", "−1250%"), texts(21_500, -125_000))
    }
}
