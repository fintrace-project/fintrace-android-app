package com.github.melancholic.fintrace.feature.statistics

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.github.melancholic.fintrace.core.domain.Amount
import com.github.melancholic.fintrace.core.domain.Money
import com.github.melancholic.fintrace.core.domain.WeekdayAverages
import com.github.melancholic.fintrace.core.ui.CentsText
import com.github.melancholic.fintrace.core.ui.EntityIcon
import com.github.melancholic.fintrace.core.ui.FigureRow
import com.github.melancholic.fintrace.core.ui.FintraceTheme
import com.github.melancholic.fintrace.core.ui.MoneySign
import com.github.melancholic.fintrace.core.ui.MoneyText
import com.github.melancholic.fintrace.core.ui.accentOf
import com.github.melancholic.fintrace.core.ui.formatDate
import com.github.melancholic.fintrace.core.ui.formatMoneyToCents
import com.github.melancholic.fintrace.core.ui.formatRatio
import com.github.melancholic.fintrace.core.ui.formatShortWeekday
import com.github.melancholic.fintrace.core.ui.formatWeekday
import com.github.melancholic.fintrace.feature.statistics.resources.Res
import com.github.melancholic.fintrace.feature.statistics.resources.account_change
import com.github.melancholic.fintrace.feature.statistics.resources.accounts_on
import com.github.melancholic.fintrace.feature.statistics.resources.by_weekday
import com.github.melancholic.fintrace.feature.statistics.resources.chart_no_rate
import com.github.melancholic.fintrace.feature.statistics.resources.habits
import com.github.melancholic.fintrace.feature.statistics.resources.pick_account_archived
import com.github.melancholic.fintrace.feature.statistics.resources.pick_accounts
import com.github.melancholic.fintrace.feature.statistics.resources.see_all
import com.github.melancholic.fintrace.feature.statistics.resources.see_all_accounts
import com.github.melancholic.fintrace.feature.statistics.resources.see_all_expenses
import com.github.melancholic.fintrace.feature.statistics.resources.top_expenses
import com.github.melancholic.fintrace.feature.statistics.resources.top_expenses_none
import com.github.melancholic.fintrace.feature.statistics.resources.weekday_above
import com.github.melancholic.fintrace.feature.statistics.resources.weekday_most
import com.github.melancholic.fintrace.feature.statistics.resources.weekday_no_days
import com.github.melancholic.fintrace.feature.statistics.resources.weekday_no_days_mark
import kotlinx.datetime.LocalDate
import org.jetbrains.compose.resources.stringResource

private const val QUIET = 0.45f
private const val WHOLE = 10_000f
private val ICON = 36.dp
private val GAP = 12.dp

// A bar narrower than this says nothing: it goes under the figure.
private val NARROWEST_BAR = 64.dp

@Composable
internal fun Bar(
    share: Float,
    color: Color,
    modifier: Modifier = Modifier
) {
    Box(modifier.height(8.dp).background(MaterialTheme.colorScheme.outlineVariant, CircleShape)) {
        Box(Modifier.fillMaxWidth(share.coerceIn(0f, 1f)).fillMaxHeight().background(color, CircleShape))
    }
}

@Composable
private fun Name(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        fontWeight = FontWeight.SemiBold,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
internal fun widest(texts: List<String>, style: TextStyle): Dp {
    val measurer = rememberTextMeasurer()
    val pixels = texts.maxOfOrNull { measurer.measure(it, style, softWrap = false, maxLines = 1).size.width } ?: 0
    // A pixel more, so that rounding does not shrink the widest.
    return with(LocalDensity.current) { (pixels + 1).toDp() }
}

// The percentages' column: as wide in every row, so that the bars' tracks are too.
@Composable
internal fun shareWidth(rows: List<ExpenseRow>): Dp =
    widest(rows.mapNotNull { row -> row.ratio?.let { formatRatio(it) } }, MaterialTheme.typography.bodySmall)

@Composable
internal fun ExpensesCardView(
    card: ExpensesCard?,
    ended: Boolean,
    onAll: (() -> Unit)?
) {
    if (card == null) return Absent(stringResource(Res.string.top_expenses), 220.dp, ended)
    StatisticsCard(
        stringResource(Res.string.top_expenses),
        stringResource(Res.string.see_all),
        onAll,
        stringResource(Res.string.see_all_expenses),
    ) {
        if (card.empty) {
            Text(stringResource(Res.string.top_expenses_none), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        val shareWidth = shareWidth(card.rows)
        card.rows.forEach { ExpenseLine(it, card.currency, shareWidth) }
    }
}

@Composable
internal fun ExpenseLine(
    row: ExpenseRow,
    currency: String,
    shareWidth: Dp,
    label: String = row.name
) {
    val share = row.ratio?.let { formatRatio(it) }
    val words = listOfNotNull(label, moneyWords(row.amount, currency), share).joinToString(", ")
    val accent = accentOf(row.id.value)
    Column(
        Modifier.clearAndSetSemantics { contentDescription = words },
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        FigureRow(
            icon = { EntityIcon(row.id.value, row.name, row.icon, size = ICON) },
            text = { Name(label) },
            figure = { Figure(row.amount, currency, Color.Unspecified) },
            gap = GAP,
        )
        if (row.ratio != null) {
            Row(
                Modifier.padding(start = ICON + GAP),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Bar(
                    row.ratio.tenThousandths / WHOLE,
                    if (FintraceTheme.colors.dark) accent.dark.strong else accent.light.strong,
                    Modifier.weight(1f),
                )
                Text(
                    share.orEmpty(),
                    Modifier.width(shareWidth),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                    textAlign = TextAlign.End,
                )
            }
        }
    }
}

@Composable
internal fun AccountsCardView(
    card: AccountsCard?,
    today: LocalDate,
    ended: Boolean,
    onAll: (() -> Unit)?
) {
    if (card == null) return Absent(stringResource(Res.string.pick_accounts), 200.dp, ended)
    val title = stringResource(Res.string.accounts_on, formatDate(card.asOf, today))
    StatisticsCard(title, stringResource(Res.string.see_all), onAll, stringResource(Res.string.see_all_accounts)) {
        card.rows.forEach { AccountLine(it) }
    }
}

@Composable
internal fun AccountLine(row: AccountRow) {
    val currency = row.balance.currency
    val name = if (row.archived) stringResource(Res.string.pick_account_archived, row.name) else row.name
    val change = row.change?.let { stringResource(Res.string.account_change, moneyWords(it, currency, MoneySign.ALWAYS)) }
    val words = listOfNotNull(name, moneyWords(row.balance.amount, currency), change).joinToString(", ")
    FigureRow(
        icon = { EntityIcon(row.id.value, row.name, row.icon) },
        text = { Name(name) },
        figure = {
            Column(horizontalAlignment = Alignment.End) {
                Figure(row.balance.amount, currency, Color.Unspecified)
                row.change?.let {
                    MoneyText(
                        Money(it, currency),
                        sign = MoneySign.ALWAYS,
                        style = MaterialTheme.typography.bodySmall.copy(color = signColor(it)),
                    )
                }
            }
        },
        modifier = Modifier.padding(vertical = 4.dp).clearAndSetSemantics { contentDescription = words },
        gap = GAP,
        keepAtEdge = true,
    )
}

@Composable
internal fun WeekdaysCard(
    averages: WeekdayAverages?,
    ended: Boolean,
    onHabits: (() -> Unit)?
) {
    if (averages == null) return Absent(stringResource(Res.string.by_weekday), 340.dp, ended)
    // A weekday the period has not had yet has no average.
    val had = averages.weekdays.filter { it.days > 0 }
    val most = had.mapNotNull { it.average }.maxOrNull()?.takeIf { it > Amount(0) }
    val top = had.singleOrNull { most != null && it.average == most }
    StatisticsCard(stringResource(Res.string.by_weekday), stringResource(Res.string.habits), onHabits) {
        top?.let { Text(stringResource(Res.string.weekday_most, formatWeekday(it.weekday))) }
        WeekdayBars(averages, most)
    }
}

@Composable
internal fun WeekdayBars(averages: WeekdayAverages, most: Amount?) {
    val style = MaterialTheme.typography.bodySmall
    val strong = style.copy(fontWeight = FontWeight.SemiBold)
    val noDays = stringResource(Res.string.weekday_no_days_mark)
    val noRate = stringResource(Res.string.chart_no_rate)
    val names = averages.weekdays.map { formatShortWeekday(it.weekday) }
    val figures = averages.weekdays.map { day ->
        when {
            day.days == 0 -> noDays
            else -> day.average?.let { formatMoneyToCents(Money(it, averages.currency)) } ?: noRate
        }
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val nameWidth = widest(names, strong)
        val figureWidth = widest(figures, strong)
        val beside = maxWidth - nameWidth - figureWidth - GAP * 2 >= NARROWEST_BAR
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            averages.weekdays.forEachIndexed { index, day ->
                val average = day.average.takeIf { day.days > 0 }
                val above = average != null && averages.perDay != null && average > averages.perDay!!
                val spoken = listOfNotNull(
                    formatWeekday(day.weekday),
                    when {
                        day.days == 0 -> stringResource(Res.string.weekday_no_days)
                        else -> figures[index]
                    },
                    stringResource(Res.string.weekday_above).takeIf { above },
                ).joinToString(", ")
                val share = if (average != null && most != null) position(average, Amount(0), most) else 0f
                // All alike where there is no average day to compare with.
                val color = MaterialTheme.colorScheme.primary
                    .copy(alpha = if (above || averages.perDay == null) 1f else QUIET)
                val figure: @Composable () -> Unit = {
                    if (average == null) {
                        Text(figures[index], style = style, textAlign = TextAlign.End)
                    } else {
                        CentsText(Money(average, averages.currency), style = style)
                    }
                }
                val row = Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = spoken }
                if (beside) {
                    Row(row, horizontalArrangement = Arrangement.spacedBy(GAP), verticalAlignment = Alignment.CenterVertically) {
                        Text(names[index], Modifier.width(nameWidth), style = style)
                        Bar(share, color, Modifier.weight(1f))
                        Box(Modifier.width(figureWidth), contentAlignment = Alignment.CenterEnd) { figure() }
                    }
                } else {
                    Column(row, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(GAP)) {
                            Text(names[index], Modifier.weight(1f), style = style)
                            figure()
                        }
                        Bar(share, color, Modifier.fillMaxWidth())
                    }
                }
            }
        }
    }
}
