package com.github.melancholic.fintrace.feature.statistics

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.max
import com.github.melancholic.fintrace.core.domain.Amount
import com.github.melancholic.fintrace.core.ui.FintraceTheme
import com.github.melancholic.fintrace.core.ui.dayHeading
import com.github.melancholic.fintrace.core.ui.formatMonth
import com.github.melancholic.fintrace.core.ui.formatShortMonth
import com.github.melancholic.fintrace.core.ui.formatShortWeekday
import com.github.melancholic.fintrace.feature.statistics.resources.Res
import com.github.melancholic.fintrace.feature.statistics.resources.chart_no_rate
import com.github.melancholic.fintrace.feature.statistics.resources.habits_day
import com.github.melancholic.fintrace.feature.statistics.resources.habits_day_not_come
import com.github.melancholic.fintrace.feature.statistics.resources.habits_day_not_held
import com.github.melancholic.fintrace.feature.statistics.resources.habits_legend
import com.github.melancholic.fintrace.feature.statistics.resources.habits_less
import com.github.melancholic.fintrace.feature.statistics.resources.habits_month
import com.github.melancholic.fintrace.feature.statistics.resources.habits_more
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.yearMonth
import org.jetbrains.compose.resources.stringResource
import kotlin.math.floor

private const val WEEK = 7
private const val LONGEST_MONTH = 31
private val FINGER = 48.dp
private val ROW = 28.dp
private val CORNER = 6.dp

private val DayState.known: Boolean get() = this is DayState.Spent || this == DayState.NoRate

// How a day is filled and outlined, in both grids and the legend.
private class DayColors(
    val fills: List<Color>, // of levels 1 to 4
    val empty: Color, // the outline of a day with nothing spent
    val noRate: Color,
    val picked: Color,
)

@Composable
private fun dayColors(): DayColors {
    val scheme = MaterialTheme.colorScheme
    val negative = FintraceTheme.colors.negative
    return DayColors(
        (1..4).map { shade(it, negative, scheme.surface) },
        empty = scheme.outlineVariant,
        noRate = scheme.outline,
        picked = scheme.onSurface,
    )
}

// A day not come or not held has no box of its own.
private fun DrawScope.drawDay(
    state: DayState,
    colors: DayColors,
    at: Offset,
    size: Size,
    picked: Boolean = false,
) {
    val corner = CornerRadius(minOf(CORNER.toPx(), size.width / 4))
    val line = Stroke(1.dp.toPx())
    when {
        state is DayState.Spent && state.level > 0 -> drawRoundRect(colors.fills[state.level - 1], at, size, corner)

        state is DayState.Spent -> drawRoundRect(colors.empty, at, size, corner, line)

        state == DayState.NoRate -> {
            drawRoundRect(colors.noRate, at, size, corner, line)
            drawLine(colors.noRate, Offset(at.x, at.y + size.height), Offset(at.x + size.width, at.y), line.width)
        }
    }
    if (picked) drawRoundRect(colors.picked, at, size, corner, Stroke(2.5.dp.toPx()))
}

// The date and what was spent on it, or why that is not known.
@Composable
private fun dayWords(
    day: SpendingDay,
    currency: String,
    today: LocalDate
): String {
    val date = dayHeading(day.date, today)
    return when (val state = day.state) {
        is DayState.Spent -> stringResource(Res.string.habits_day, date, moneyWords(state.amount, currency))
        DayState.NoRate -> stringResource(Res.string.habits_day, date, stringResource(Res.string.chart_no_rate))
        DayState.NotCome -> stringResource(Res.string.habits_day_not_come, date)
        DayState.NotHeld -> stringResource(Res.string.habits_day_not_held, date)
    }
}

// A calendar from Monday.
@Composable
internal fun MonthGrid(
    spending: Spending,
    picked: LocalDate?,
    today: LocalDate,
    onPick: (LocalDate) -> Unit
) {
    val colors = dayColors()
    val soft = MaterialTheme.colorScheme.onSurfaceVariant
    val before = spending.days.firstOrNull()?.date?.dayOfWeek?.ordinal ?: 0
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.clearAndSetSemantics {}) {
            DayOfWeek.entries.forEach {
                Text(
                    formatShortWeekday(it).take(1),
                    Modifier.weight(1f),
                    color = soft,
                    style = MaterialTheme.typography.bodySmall,
                    textAlign = TextAlign.Center,
                )
            }
        }
        (List<SpendingDay?>(before) { null } + spending.days).chunked(WEEK).forEach { week ->
            Row {
                week.forEach { day ->
                    if (day == null) {
                        Spacer(Modifier.weight(1f))
                    } else {
                        DayCell(day, spending.currency, day.date == picked, today, colors, Modifier.weight(1f)) {
                            onPick(day.date)
                        }
                    }
                }
                repeat(WEEK - week.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun DayCell(
    day: SpendingDay,
    currency: String,
    picked: Boolean,
    today: LocalDate,
    colors: DayColors,
    modifier: Modifier,
    onPick: () -> Unit,
) {
    val words = dayWords(day, currency, today)
    val state = day.state
    val reading = if (state.known) {
        Modifier.clickable(role = Role.Button, onClick = onPick).semantics {
            contentDescription = words
            selected = picked
        }
    } else {
        Modifier.clearAndSetSemantics { contentDescription = words }
    }
    val scheme = MaterialTheme.colorScheme
    val number = when {
        state is DayState.Spent && state.level == colors.fills.size -> scheme.onPrimary
        state.known -> scheme.onSurface
        else -> scheme.onSurfaceVariant
    }
    Box(modifier.heightIn(min = FINGER).then(reading), contentAlignment = Alignment.Center) {
        Canvas(Modifier.matchParentSize()) {
            val gap = 2.dp.toPx()
            drawDay(state, colors, Offset(gap, gap), Size(size.width - gap * 2, size.height - gap * 2), picked)
        }
        Text(
            day.date.day.toString(),
            Modifier.padding(vertical = 4.dp).clearAndSetSemantics {},
            color = number,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = if (picked) FontWeight.Bold else null,
            maxLines = 1,
            softWrap = false,
        )
    }
}

// A row a month, a column a day, drawn on one canvas; each row over it takes the finger and the screen reader.
@Composable
internal fun YearGrid(
    spending: Spending,
    picked: LocalDate?,
    today: LocalDate,
    onPick: (LocalDate) -> Unit
) {
    val months = remember(spending) { spending.days.groupBy { it.date.month }.values.toList() }
    val colors = dayColors()
    val soft = MaterialTheme.colorScheme.onSurfaceVariant
    val style = MaterialTheme.typography.bodySmall.copy(color = soft)
    val measurer = rememberTextMeasurer()
    val labels = months.map { measurer.measure(formatShortMonth(it.first().date.yearMonth), style, maxLines = 1) }
    val density = LocalDensity.current
    val labelWidth = with(density) { labels.maxOf { it.size.width } + 6.dp.toPx() }
    val rowHeight = with(density) { max(ROW, labels.maxOf { it.size.height }.toDp() + 4.dp) }

    Box(Modifier.fillMaxWidth().height(rowHeight * months.size)) {
        Canvas(Modifier.matchParentSize()) {
            val row = rowHeight.toPx()
            val cell = (size.width - labelWidth) / LONGEST_MONTH
            val gap = 1.dp.toPx()
            val height = row - 6.dp.toPx()
            months.forEachIndexed { index, days ->
                val top = row * index
                drawText(labels[index], topLeft = Offset(0f, top + (row - labels[index].size.height) / 2))
                days.forEachIndexed { column, day ->
                    val at = Offset(labelWidth + cell * column + gap / 2, top + (row - height) / 2)
                    if (day.state.known) {
                        drawDay(day.state, colors, at, Size(cell - gap, height), day.date == picked)
                    } else {
                        drawCircle(colors.noRate, 1.dp.toPx(), Offset(at.x + (cell - gap) / 2, top + row / 2))
                    }
                }
            }
        }
        Column {
            months.forEach { days ->
                MonthRow(days, spending.currency, picked, today, labelWidth, Modifier.fillMaxWidth().height(rowHeight), onPick)
            }
        }
    }
}

@Composable
private fun MonthRow(
    days: List<SpendingDay>,
    currency: String,
    picked: LocalDate?,
    today: LocalDate,
    labelWidth: Float,
    modifier: Modifier,
    onPick: (LocalDate) -> Unit,
) {
    // The known days lead: an answer goes from the first of January to the day it was fetched.
    val known = days.count { it.state.known }
    val at = days.indexOfFirst { it.date == picked }.takeIf { it >= 0 }
    val month = formatMonth(days.first().date.yearMonth)
    if (known == 0) {
        val words = dayWords(days.first(), currency, today)
        Box(modifier.semantics { contentDescription = words })
        return
    }
    val reading = Reading.Adjustable(
        stringResource(Res.string.habits_month, month),
        dayWords(days[at ?: (known - 1)], currency, today),
    )
    val select: (Int) -> Unit = { onPick(days[it].date) }
    Box(
        modifier
            .pickedByTouch(known, select) { x, size ->
                floor((x - labelWidth) / ((size.width - labelWidth) / LONGEST_MONTH)).toInt().coerceIn(0, known - 1)
            }
            .adjustable(reading, known, at, select),
    )
}

@Composable
internal fun SpendingLegend(spending: Spending) {
    val colors = dayColors()
    val words = stringResource(Res.string.habits_legend)
    val soft = MaterialTheme.colorScheme.onSurfaceVariant
    val style = MaterialTheme.typography.bodySmall

    @Composable
    fun Swatch(state: DayState) {
        Canvas(Modifier.size(12.dp)) { drawDay(state, colors, Offset.Zero, size) }
    }

    FlowRow(
        Modifier.clearAndSetSemantics { contentDescription = words },
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(Res.string.habits_less), color = soft, style = style)
            (1..4).forEach { Swatch(DayState.Spent(Amount(0), it)) }
            Text(stringResource(Res.string.habits_more), color = soft, style = style)
        }
        if (spending.days.any { it.state == DayState.NoRate }) {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                Swatch(DayState.NoRate)
                Text(stringResource(Res.string.chart_no_rate), color = soft, style = style)
            }
        }
    }
}
