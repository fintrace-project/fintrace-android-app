package com.github.melancholic.fintrace.core.ui

import com.github.melancholic.fintrace.core.domain.Amount
import platform.Foundation.NSDecimalNumber
import platform.Foundation.NSNumberFormatter
import platform.Foundation.NSNumberFormatterCurrencyStyle
import platform.Foundation.NSNumberFormatterDecimalStyle
import platform.Foundation.NSNumberFormatterPercentStyle

internal actual fun formatCurrency(
    amount: Amount,
    currency: String,
    decimals: IntRange
): String {
    val value = amount.tenThousandths
    val formatter = NSNumberFormatter().apply {
        locale = appLocale()
        numberStyle = NSNumberFormatterCurrencyStyle
        currencyCode = currency
        minimumFractionDigits = decimals.first.toULong()
        maximumFractionDigits = decimals.last.toULong()
    }
    val magnitude = if (value < 0) 0uL - value.toULong() else value.toULong()
    val decimal = NSDecimalNumber.decimalNumberWithMantissa(magnitude, exponent = -4, isNegative = false)
    return formatter.stringFromNumber(decimal).orEmpty()
}

internal actual fun formatPercent(whole: Long): String {
    val formatter = NSNumberFormatter().apply {
        locale = appLocale()
        numberStyle = NSNumberFormatterPercentStyle
    }
    // Only ever a magnitude: the minus is written by the caller.
    val decimal = NSDecimalNumber.decimalNumberWithMantissa(whole.toULong(), exponent = -2, isNegative = false)
    return formatter.stringFromNumber(decimal).orEmpty()
}

internal actual fun formatRate(rate: String): String {
    val formatter = NSNumberFormatter().apply {
        locale = appLocale()
        numberStyle = NSNumberFormatterDecimalStyle
        maximumFractionDigits = 6u
    }
    return formatter.stringFromNumber(NSDecimalNumber.decimalNumberWithString(rate)).orEmpty()
}

actual fun currencySymbol(currency: String): String = NSNumberFormatter().apply {
    locale = appLocale()
    numberStyle = NSNumberFormatterCurrencyStyle
    currencyCode = currency
}.currencySymbol
