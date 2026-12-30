package com.github.melancholic.fintrace.feature.statistics

import com.github.melancholic.fintrace.core.domain.Amount
import kotlin.math.abs
import kotlin.math.sign

private const val ONE = 10_000L
private const val LARGEST_POWER = 1_000_000_000_000_000_000L
private const val MOST_INTERVALS = 3

// [low] and [high] are the outer steps, or the amount itself where a step past it would not fit a Long.
internal data class Axis(
    val low: Amount,
    val high: Amount,
    val steps: List<Amount>
)

// Two to four steps of 1, 2 or 5 and zeros, in whole units, zero always among them.
internal fun axisOf(amounts: List<Amount>): Axis {
    val values = amounts.map { it.tenThousandths }
    val low = minOf(values.minOrNull() ?: 0, 0)
    val high = maxOf(values.maxOrNull() ?: 0, 0).let { if (it == low) ONE else it }
    val sizes = generateSequence(ONE) { if (it < LARGEST_POWER) it * 10 else null }.flatMap { listOf(it, it * 2, it * 5) }
    val size = sizes.firstOrNull { outward(high, it) - outward(low, it) <= MOST_INTERVALS } ?: sizes.last()
    val steps = (outward(low, size)..outward(high, size)).filter { abs(it) <= Long.MAX_VALUE / size }.map { it * size }
    return Axis(Amount(minOf(low, steps.first())), Amount(maxOf(high, steps.last())), steps.map(::Amount))
}

// How many steps of [size] reach [value], going away from zero.
private fun outward(value: Long, size: Long): Long = value / size + (value % size).sign

// How far up from [low] to [high] an amount is drawn: 0 to 1. The one place money becomes a float, for a pixel only.
internal fun position(
    value: Amount,
    low: Amount,
    high: Amount
): Float {
    if (high <= low) return 0f
    // Each apart: their difference may not fit a Long.
    val foot = low.tenThousandths.toFloat()
    return (value.tenThousandths.toFloat() - foot) / (high.tenThousandths.toFloat() - foot)
}
