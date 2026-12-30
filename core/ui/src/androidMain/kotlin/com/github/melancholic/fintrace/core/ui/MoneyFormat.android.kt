package com.github.melancholic.fintrace.core.ui

import android.icu.text.NumberFormat
import android.icu.util.Currency
import com.github.melancholic.fintrace.core.domain.Amount
import java.math.BigDecimal

internal actual fun formatCurrency(
    amount: Amount,
    currency: String,
    decimals: IntRange
): String = with(NumberFormat.getCurrencyInstance(appLocale())) {
    // First: it resets the decimals to the currency's own.
    this.currency = Currency.getInstance(currency)
    minimumFractionDigits = decimals.first
    maximumFractionDigits = decimals.last
    format(BigDecimal.valueOf(amount.tenThousandths, 4).abs())
}

internal actual fun formatPercent(whole: Long): String = NumberFormat.getPercentInstance(appLocale()).format(BigDecimal.valueOf(whole, 2))

internal actual fun formatRate(rate: String): String = with(NumberFormat.getNumberInstance(appLocale())) {
    maximumFractionDigits = 6
    format(BigDecimal(rate))
}

actual fun currencySymbol(currency: String): String = Currency.getInstance(currency).getSymbol(appLocale())
