package com.github.melancholic.fintrace.core.ui

import com.github.melancholic.fintrace.core.domain.Amount
import platform.Foundation.NSDecimalNumber
import platform.Foundation.NSNumberFormatter
import platform.Foundation.NSNumberFormatterCurrencyStyle
import platform.Foundation.NSNumberFormatterDecimalStyle

internal actual fun formatMagnitude(amount: Amount, currency: String): String {
    val value = amount.tenThousandths
    val formatter = NSNumberFormatter().apply {
        numberStyle = NSNumberFormatterCurrencyStyle
        currencyCode = currency
        minimumFractionDigits = 2u
        maximumFractionDigits = 4u
    }
    val magnitude = if (value < 0) 0uL - value.toULong() else value.toULong()
    val decimal = NSDecimalNumber.decimalNumberWithMantissa(magnitude, exponent = -4, isNegative = false)
    return formatter.stringFromNumber(decimal).orEmpty()
}

internal actual fun formatRate(rate: String): String {
    val formatter = NSNumberFormatter().apply {
        numberStyle = NSNumberFormatterDecimalStyle
        maximumFractionDigits = 6u
    }
    return formatter.stringFromNumber(NSDecimalNumber.decimalNumberWithString(rate)).orEmpty()
}

actual fun currencySymbol(currency: String): String = NSNumberFormatter().apply {
    numberStyle = NSNumberFormatterCurrencyStyle
    currencyCode = currency
}.currencySymbol
