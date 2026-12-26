package com.github.melancholic.fintrace.core.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.sp
import com.github.melancholic.fintrace.core.domain.Balance
import com.github.melancholic.fintrace.core.domain.Money
import com.github.melancholic.fintrace.core.ui.resources.Res
import com.github.melancholic.fintrace.core.ui.resources.balance_estimated
import com.github.melancholic.fintrace.core.ui.resources.balance_pending
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

@Composable
fun MoneyText(
    money: Money,
    modifier: Modifier = Modifier,
    sign: MoneySign = MoneySign.OWN,
    style: TextStyle = LocalTextStyle.current,
) {
    val color = when (sign) {
        MoneySign.PLUS -> FintraceTheme.colors.positive
        MoneySign.MINUS -> FintraceTheme.colors.negative
        MoneySign.OWN, MoneySign.ALWAYS -> Color.Unspecified
    }
    Figure(formatMoney(money, sign), modifier, color, style)
}

@Composable
fun BalanceText(
    balance: Balance,
    currency: String,
    modifier: Modifier = Modifier,
    style: TextStyle = LocalTextStyle.current,
    alignment: Alignment.Horizontal = Alignment.Start,
) {
    Column(modifier, horizontalAlignment = alignment) {
        Figure(balanceFigure(balance, currency), Modifier, Color.Unspecified, style)
        if (balance.waiting > 0) {
            Text(
                pluralStringResource(Res.plurals.balance_pending, balance.waiting, balance.waiting),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

// The line BalanceText draws, for a layout that has to know whether it fits.
@Composable
fun balanceFigure(balance: Balance, currency: String): String {
    val figure = formatMoney(Money(balance.amount, currency))
    return if (balance.estimated) stringResource(Res.string.balance_estimated, figure) else figure
}

// Smaller where it does not fit, never on two lines: a minus or the cents left on another line change the amount read.
@Composable
private fun Figure(
    text: String,
    modifier: Modifier,
    color: Color,
    style: TextStyle
) {
    Text(
        text,
        modifier,
        color = color,
        style = style,
        maxLines = 1,
        softWrap = false,
        autoSize = TextAutoSize.StepBased(minFontSize = 8.sp, maxFontSize = style.fontSize, stepSize = 0.5.sp),
    )
}
