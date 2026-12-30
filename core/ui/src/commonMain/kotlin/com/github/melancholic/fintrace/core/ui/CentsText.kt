package com.github.melancholic.fintrace.core.ui

import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.sp
import com.github.melancholic.fintrace.core.domain.Money

// For an average, which Core gives to four decimals: the platform's formatter rounds what is shown, the amount stays.
fun formatMoneyToCents(money: Money): String = signOf(money.amount, MoneySign.OWN) + formatCurrency(money.amount, money.currency, 2..2)

// As MoneyText, for an average.
@Composable
fun CentsText(
    money: Money,
    modifier: Modifier = Modifier,
    style: TextStyle = LocalTextStyle.current,
) {
    Text(
        formatMoneyToCents(money),
        modifier,
        style = style,
        maxLines = 1,
        softWrap = false,
        autoSize = TextAutoSize.StepBased(minFontSize = 8.sp, maxFontSize = style.fontSize, stepSize = 0.5.sp),
    )
}
