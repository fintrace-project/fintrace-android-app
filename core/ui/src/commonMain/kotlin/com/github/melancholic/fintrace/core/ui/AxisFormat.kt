package com.github.melancholic.fintrace.core.ui

import com.github.melancholic.fintrace.core.domain.Amount
import com.github.melancholic.fintrace.core.domain.Money
import kotlin.math.abs

private const val ONE = 10_000L
private const val SHORTEN_FROM = 10_000 * ONE
private val SUFFIXES = listOf("K", "M", "B", "T")

// For a chart's edge alone: no minor units when they are zero, and from 10,000 on counted in K, M, B or T.
fun formatAxisAmount(money: Money): String {
    val value = money.amount.tenThousandths
    val short = shortened(abs(value))
    val fraction = short.amount.tenThousandths % ONE
    val decimals = when {
        fraction == 0L -> 0..0
        short.suffix.isEmpty() -> 2..2
        else -> 0..2
    }
    val figure = formatCurrency(short.amount, money.currency, decimals)
    // After the number, wherever the phone puts the currency.
    val end = figure.indexOfLast { it.isDigit() } + 1
    val sign = if (value < 0 && short.amount.tenThousandths != 0L) "−" else ""
    return sign + figure.substring(0, end) + short.suffix + figure.substring(end)
}

internal data class ShortAmount(
    val amount: Amount,
    val suffix: String
)

internal fun shortened(magnitude: Long): ShortAmount {
    if (magnitude < SHORTEN_FROM) return ShortAmount(Amount(divided(magnitude, ONE / 100) * (ONE / 100)), "")
    var unit = 1_000 * ONE
    var index = 0
    var hundredths = divided(magnitude, unit / 100)
    while (hundredths >= 100_000 && index < SUFFIXES.lastIndex) {
        unit *= 1_000
        index++
        hundredths = divided(magnitude, unit / 100)
    }
    return ShortAmount(Amount(hundredths * (ONE / 100)), SUFFIXES[index])
}

// A half goes up, and nothing is added that could overflow.
private fun divided(value: Long, by: Long): Long = value / by + if (value % by * 2 >= by) 1 else 0
