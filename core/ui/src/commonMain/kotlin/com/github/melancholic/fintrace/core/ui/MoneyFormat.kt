package com.github.melancholic.fintrace.core.ui

import com.github.melancholic.fintrace.core.domain.Amount
import com.github.melancholic.fintrace.core.domain.Money

enum class MoneySign {
    // The amount's: a minus below zero.
    OWN,

    // The amount's, with a plus too: a difference.
    ALWAYS,

    // The kind's, for a magnitude.
    PLUS,
    MINUS,
}

fun formatMoney(money: Money, sign: MoneySign = MoneySign.OWN): String =
    signOf(money.amount, sign) + formatMagnitude(money.amount, money.currency)

internal fun signOf(amount: Amount, sign: MoneySign): String = when (sign) {
    MoneySign.PLUS -> "+"
    MoneySign.MINUS -> "−"
    MoneySign.OWN -> if (amount.tenThousandths < 0) "−" else ""
    MoneySign.ALWAYS -> if (amount.tenThousandths > 0) "+" else signOf(amount, MoneySign.OWN)
}

// By the platform's own formatter in the phone's language, without a sign, two to four decimals.
internal expect fun formatMagnitude(amount: Amount, currency: String): String

// Core's rate as it came, up to six decimals, in the phone's way of writing numbers.
internal expect fun formatRate(rate: String): String

// The mark the phone writes before the decimals: what a typed figure is shown with.
fun decimalSeparator(): Char = if (',' in formatRate("1.5")) ',' else '.'

// The currency's sign in the phone's language, its code where it has none.
expect fun currencySymbol(currency: String): String
