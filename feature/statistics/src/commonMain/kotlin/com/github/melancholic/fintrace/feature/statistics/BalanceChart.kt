package com.github.melancholic.fintrace.feature.statistics

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import com.github.melancholic.fintrace.core.domain.Amount
import com.github.melancholic.fintrace.core.domain.BalanceHistory
import com.github.melancholic.fintrace.core.domain.Money
import com.github.melancholic.fintrace.core.ui.formatDate
import com.github.melancholic.fintrace.core.ui.formatMoney
import com.github.melancholic.fintrace.core.ui.formatMonth
import com.github.melancholic.fintrace.core.ui.formatShortMonth
import com.github.melancholic.fintrace.feature.statistics.resources.Res
import com.github.melancholic.fintrace.feature.statistics.resources.balance_at
import com.github.melancholic.fintrace.feature.statistics.resources.balance_by_day
import com.github.melancholic.fintrace.feature.statistics.resources.balance_by_month
import com.github.melancholic.fintrace.feature.statistics.resources.chart_no_rate
import kotlinx.datetime.LocalDate
import kotlinx.datetime.yearMonth
import org.jetbrains.compose.resources.stringResource

private const val WEEK = 7

// The last day's label has its neighbours to itself: one closer than this would crowd it.
private const val CLEAR_OF_LAST = 4
private const val MONTHS_IN_A_YEAR = 12

// A step line for each stretch of points that have an amount: a balance holds across its item's whole share.
internal fun balanceRuns(amounts: List<Amount?>, plot: Plot): List<List<Offset>> {
    val runs = mutableListOf<List<Offset>>()
    var run = mutableListOf<Offset>()
    amounts.forEachIndexed { item, amount ->
        if (amount == null) {
            if (run.isNotEmpty()) runs += run
            run = mutableListOf()
        } else {
            val left = plot.centre(item) - plot.itemWidth / 2
            val y = plot.y(amount)
            run += Offset(left, y)
            run += Offset(left + plot.itemWidth, y)
        }
    }
    if (run.isNotEmpty()) runs += run
    return runs
}

// The points that are named under the chart, where there is room.
internal fun balanceLabelled(starts: List<LocalDate>, byMonth: Boolean): List<Int> {
    val items = starts.indices
    return when {
        starts.isEmpty() -> emptyList()

        // Month names alone repeat after a year, so then the years are told apart.
        byMonth -> items.filter { starts.size <= MONTHS_IN_A_YEAR || starts[it].month.ordinal == 0 }

        starts.first().yearMonth != starts.last().yearMonth -> items.filter { starts[it].day == 1 }

        else -> items.filter { it == 0 || it == items.last || (it % WEEK == 0 && items.last - it >= CLEAR_OF_LAST) }
    }
}

@Composable
internal fun BalanceChart(
    history: BalanceHistory,
    byMonth: Boolean,
    today: LocalDate,
    picked: LocalDate?,
    onPick: (LocalDate) -> Unit,
    modifier: Modifier = Modifier,
) {
    val starts = history.points.map { it.start }
    val amounts = history.points.map { it.balance }
    val axis = remember(amounts) { axisOf(amounts.filterNotNull()) }
    val item = picked?.let { starts.indexOf(it) }?.takeIf { it >= 0 }
    val manyYears = starts.size > MONTHS_IN_A_YEAR
    val severalMonths = starts.isNotEmpty() && starts.first().yearMonth != starts.last().yearMonth

    fun label(at: Int, picked: Boolean): String {
        val start = starts[at]
        return when {
            byMonth && manyYears -> if (picked) formatMonth(start.yearMonth) else start.year.toString()
            byMonth -> formatShortMonth(start.yearMonth)
            !severalMonths -> start.day.toString()
            picked -> formatDate(start, today)
            else -> formatShortMonth(start.yearMonth)
        }
    }
    val labels = balanceLabelled(starts, byMonth).map { ItemLabel(it, label(it, picked = false)) }
    val selected = item?.let { ItemLabel(it, label(it, picked = true)) }

    val colors = MaterialTheme.colorScheme
    ChartFrame(
        axis = axis,
        currency = history.currency,
        items = starts.size,
        labels = labels,
        selected = selected,
        onSelect = { onPick(starts[it]) },
        reading = Reading.Adjustable(
            stringResource(if (byMonth) Res.string.balance_by_month else Res.string.balance_by_day),
            spoken(history, item ?: starts.lastIndex, byMonth, today),
        ),
        modifier = modifier,
    ) { plot ->
        drawBalance(balanceRuns(amounts, plot), plot.y(Amount(0)), colors.primary)
        if (item != null) {
            val x = plot.centre(item)
            drawLine(colors.outline, Offset(x, plot.area.top), Offset(x, plot.area.bottom), 1.5.dp.toPx())
            amounts[item]?.let {
                val at = Offset(x, plot.y(it))
                drawCircle(colors.primary, 6.dp.toPx(), at)
                drawCircle(colors.surface, 6.dp.toPx(), at, style = Stroke(2.5.dp.toPx()))
            }
        }
    }
}

@Composable
private fun spoken(
    history: BalanceHistory,
    item: Int,
    byMonth: Boolean,
    today: LocalDate
): String {
    val point = history.points.getOrNull(item) ?: return ""
    val date = if (byMonth) formatMonth(point.start.yearMonth) else formatDate(point.start, today)
    val amount = point.balance?.let { formatMoney(Money(it, history.currency)) } ?: stringResource(Res.string.chart_no_rate)
    return stringResource(Res.string.balance_at, date, amount)
}

private fun DrawScope.drawBalance(
    runs: List<List<Offset>>,
    zero: Float,
    color: Color
) = runs.forEach { run ->
    val line = Path().apply {
        moveTo(run.first().x, run.first().y)
        run.drop(1).forEach { lineTo(it.x, it.y) }
    }
    val area = Path().apply {
        addPath(line)
        lineTo(run.last().x, zero)
        lineTo(run.first().x, zero)
        close()
    }
    drawPath(area, color.copy(alpha = 0.12f))
    drawPath(line, color, style = Stroke(2.5.dp.toPx()))
}
