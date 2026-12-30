package com.github.melancholic.fintrace.feature.statistics

import com.github.melancholic.fintrace.core.domain.Amount
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

private const val ONE = 10_000L

class ChartAxisTest {
    private fun units(vararg units: Long) = units.map { Amount(it * ONE) }

    private fun steps(vararg units: Long) = axisOf(units(*units)).steps

    @Test
    fun `the steps are round and reach the largest amount`() {
        assertEquals(units(0, 2_000, 4_000), steps(150, 3_900, 4_000))
        assertEquals(units(0, 1_000, 2_000, 3_000), steps(2_950))
        assertEquals(units(0, 2_000, 4_000, 6_000), steps(4_001))
    }

    @Test
    fun `a flat range still starts at zero`() {
        assertEquals(units(0, 500, 1_000), steps(700, 700))
    }

    @Test
    fun `amounts all below zero hang from it`() {
        assertEquals(units(-4_000, -2_000, 0), steps(-150, -4_000))
    }

    @Test
    fun `zero is a step between debts and savings`() {
        assertEquals(units(-1_000, 0, 1_000, 2_000), steps(-300, 1_200))
        assertEquals(units(-2_000, 0, 2_000, 4_000), steps(-1, 4_000))
    }

    @Test
    fun `nothing but zeros has an axis to stand on`() {
        assertEquals(units(0, 1), steps(0, 0))
        assertEquals(units(0, 1), steps())
    }

    @Test
    fun `a step is never less than a whole unit`() {
        assertEquals(units(0, 1), axisOf(listOf(Amount(1))).steps)
        assertEquals(units(-1, 0), axisOf(listOf(Amount(-3_000))).steps)
    }

    @Test
    fun `an amount of twelve digits has round steps too`() {
        assertEquals(units(0, 500_000_000_000, 1_000_000_000_000), axisOf(listOf(Amount(9_999_999_999_999_999))).steps)
    }

    @Test
    fun `a step past what a Long holds is left out and the axis ends at the amount`() {
        val five = Amount(5_000_000_000_000_000_000)
        val minusFive = Amount(-five.tenThousandths)
        val zero = Amount(0)
        val most = Amount(Long.MAX_VALUE)
        val least = Amount(Long.MIN_VALUE)
        assertEquals(Axis(zero, most, listOf(zero, five)), axisOf(listOf(most)))
        assertEquals(Axis(least, zero, listOf(minusFive, zero)), axisOf(listOf(least)))
        assertEquals(Axis(least, most, listOf(minusFive, zero, five)), axisOf(listOf(least, most)))
    }

    @Test
    fun `every range has two to four even steps with zero among them`() {
        val sizes = generateSequence(1L) { it * 3 }.takeWhile { it < Long.MAX_VALUE / 3 }.toList()
        for (low in sizes.map { -it } + 0L) {
            for (high in sizes + 0L) {
                val axis = axisOf(listOf(Amount(low), Amount(high)))
                val steps = axis.steps.map { it.tenThousandths }
                val range = "$low..$high: $steps"
                assertTrue(steps.size in 2..4, range)
                assertTrue(0L in steps, range)
                assertEquals(1, steps.zipWithNext { a, b -> b - a }.toSet().size, range)
                assertTrue(axis.low.tenThousandths <= low && axis.high.tenThousandths >= high, range)
            }
        }
    }

    @Test
    fun `a position is the share of the way up`() {
        val (low, high) = units(-1_000, 3_000)
        assertEquals(0f, position(low, low, high))
        assertEquals(0.25f, position(Amount(0), low, high))
        assertEquals(1f, position(high, low, high))
    }

    @Test
    fun `a position in a range of nothing is its foot`() {
        assertEquals(0f, position(Amount(5), Amount(5), Amount(5)))
    }

    @Test
    fun `a position does not overflow`() {
        val least = Amount(Long.MIN_VALUE)
        val most = Amount(Long.MAX_VALUE)
        assertTrue(abs(position(Amount(0), least, most) - 0.5f) < 0.001f)
        assertEquals(1f, position(most, least, most))
    }
}
