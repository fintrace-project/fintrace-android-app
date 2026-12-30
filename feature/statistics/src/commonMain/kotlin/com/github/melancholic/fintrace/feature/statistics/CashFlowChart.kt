package com.github.melancholic.fintrace.feature.statistics

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.unit.dp
import com.github.melancholic.fintrace.core.domain.Amount
import com.github.melancholic.fintrace.core.domain.CashFlow
import com.github.melancholic.fintrace.core.domain.Flows
import com.github.melancholic.fintrace.core.domain.Money
import com.github.melancholic.fintrace.core.ui.FintraceTheme
import com.github.melancholic.fintrace.core.ui.MoneySign
import com.github.melancholic.fintrace.core.ui.formatMoney
import com.github.melancholic.fintrace.core.ui.formatMonth
import com.github.melancholic.fintrace.core.ui.formatShortMonth
import com.github.melancholic.fintrace.feature.statistics.resources.Res
import com.github.melancholic.fintrace.feature.statistics.resources.cash_flow_spoken
import com.github.melancholic.fintrace.feature.statistics.resources.chart_no_rate
import kotlinx.datetime.YearMonth
import org.jetbrains.compose.resources.stringResource

private const val COLUMN_SHARE = 0.35f
private const val SPACE_SHARE = 0.1f
private const val QUIET = 0.45f

internal data class Column(
    val month: Int,
    val income: Boolean,
    val bounds: Rect
)

// Income left of the month's middle and expenses right, both magnitudes. Nothing for an amount that is null or zero.
internal fun cashFlowColumns(
    months: List<Flows>,
    plot: Plot,
    widest: Float,
    space: Float
): List<Column> {
    val width = minOf(widest, plot.itemWidth * COLUMN_SHARE)
    val between = minOf(space, plot.itemWidth * SPACE_SHARE)
    val zero = plot.y(Amount(0))
    return months.flatMapIndexed { month, flows ->
        val middle = plot.centre(month)

        fun column(amount: Amount?, income: Boolean): Column? {
            if (amount == null || amount.tenThousandths == 0L) return null
            val left = if (income) middle - between / 2 - width else middle + between / 2
            return Column(month, income, Rect(left, plot.y(amount), left + width, zero))
        }
        listOfNotNull(column(flows.income, income = true), column(flows.expenses, income = false))
    }
}

@Composable
internal fun CashFlowChart(
    cashFlow: CashFlow,
    picked: YearMonth?,
    onPick: (YearMonth) -> Unit,
    modifier: Modifier = Modifier,
) {
    val months = cashFlow.months
    val flows = months.map { it.flows }
    val axis = remember(flows) { axisOf(flows.flatMap { listOfNotNull(it.income, it.expenses) }) }
    val item = months.indexOfFirst { it.month == picked }.takeIf { it >= 0 }
    val labels = months.mapIndexed { at, month -> ItemLabel(at, formatShortMonth(month.month)) }

    val noRate = stringResource(Res.string.chart_no_rate)
    fun figure(amount: Amount?, sign: MoneySign = MoneySign.OWN) = amount?.let { formatMoney(Money(it, cashFlow.currency), sign) } ?: noRate
    val spoken = months.map { (month, flows) ->
        stringResource(
            Res.string.cash_flow_spoken,
            formatMonth(month),
            figure(flows.income),
            figure(flows.expenses),
            figure(flows.net, MoneySign.ALWAYS),
        )
    }

    val colors = FintraceTheme.colors
    ChartFrame(
        axis = axis,
        currency = cashFlow.currency,
        items = months.size,
        labels = labels,
        selected = item?.let { labels[it] },
        onSelect = { onPick(months[it].month) },
        reading = Reading.Elements { spoken[it] },
        modifier = modifier,
    ) { plot ->
        cashFlowColumns(flows, plot, widest = 15.dp.toPx(), space = 2.dp.toPx()).forEach {
            drawRoundRect(
                color = if (it.income) colors.positive else colors.negative,
                topLeft = it.bounds.topLeft,
                size = it.bounds.size,
                cornerRadius = CornerRadius(3.dp.toPx()),
                alpha = if (item == null || it.month == item) 1f else QUIET,
            )
        }
    }
}
