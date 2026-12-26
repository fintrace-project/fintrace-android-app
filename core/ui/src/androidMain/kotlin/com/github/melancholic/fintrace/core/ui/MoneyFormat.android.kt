package com.github.melancholic.fintrace.core.ui

import android.icu.text.NumberFormat
import android.icu.util.Currency
import com.github.melancholic.fintrace.core.domain.Amount
import java.math.BigDecimal

internal actual fun formatMagnitude(amount: Amount, currency: String): String = with(NumberFormat.getCurrencyInstance()) {
    // First: it resets the decimals to the currency's own.
    this.currency = Currency.getInstance(currency)
    minimumFractionDigits = 2
    maximumFractionDigits = 4
    format(BigDecimal.valueOf(amount.tenThousandths, 4).abs())
}

internal actual fun formatRate(rate: String): String = with(NumberFormat.getNumberInstance()) {
    maximumFractionDigits = 6
    format(BigDecimal(rate))
}

actual fun currencySymbol(currency: String): String = Currency.getInstance(currency).symbol
