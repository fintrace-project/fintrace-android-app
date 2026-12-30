package com.github.melancholic.fintrace.core.ui

import com.github.melancholic.fintrace.core.domain.Amount
import com.github.melancholic.fintrace.core.domain.AmountText
import com.github.melancholic.fintrace.core.domain.Money
import kotlin.math.abs

enum class MoneySign {
    // The amount's: a minus below zero.
    OWN,

    // The amount's, with a plus too: a difference.
    ALWAYS,

    // The kind's, for a magnitude.
    PLUS,
    MINUS,
}

fun formatMoney(money: Money, sign: MoneySign = MoneySign.OWN): String = signOf(money.amount, sign) +
    if (money.currency.isEmpty()) plain(money.amount) else formatMagnitude(money.amount, money.currency)

// For a sum inside a sentence: a word joiner keeps the minus on the figure's line.
fun formatMoneyInText(money: Money, sign: MoneySign = MoneySign.OWN): String = formatMoney(money, sign).replace("−", "−\u2060")

// Of a currency the phone does not know: the number alone.
private fun plain(amount: Amount) = AmountText.of(Amount(abs(amount.tenThousandths))).text.replace('.', decimalSeparator())

internal fun signOf(amount: Amount, sign: MoneySign): String = when (sign) {
    MoneySign.PLUS -> "+"
    MoneySign.MINUS -> "−"
    MoneySign.OWN -> if (amount.tenThousandths < 0) "−" else ""
    MoneySign.ALWAYS -> if (amount.tenThousandths > 0) "+" else signOf(amount, MoneySign.OWN)
}

// Two to four decimals.
internal fun formatMagnitude(amount: Amount, currency: String): String = formatCurrency(amount, currency, 2..4)

// By the platform's own formatter in the phone's language, without a sign.
internal expect fun formatCurrency(
    amount: Amount,
    currency: String,
    decimals: IntRange
): String

// Core's rate as it came, up to six decimals, in the phone's way of writing numbers.
internal expect fun formatRate(rate: String): String

// The mark the phone writes before the decimals: what a typed figure is shown with.
fun decimalSeparator(): Char = if (',' in formatRate("1.5")) ',' else '.'

// The currency's sign in the phone's language, its code where it has none.
expect fun currencySymbol(currency: String): String
