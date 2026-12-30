package com.github.melancholic.fintrace.feature.statistics

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.github.melancholic.fintrace.core.domain.Amount
import com.github.melancholic.fintrace.core.domain.BalanceHistory
import com.github.melancholic.fintrace.core.domain.CashFlow
import com.github.melancholic.fintrace.core.domain.Money
import com.github.melancholic.fintrace.core.domain.Period
import com.github.melancholic.fintrace.core.domain.Ratio
import com.github.melancholic.fintrace.core.domain.StatisticsFilter
import com.github.melancholic.fintrace.core.ui.ActionButton
import com.github.melancholic.fintrace.core.ui.FintraceTheme
import com.github.melancholic.fintrace.core.ui.MoneySign
import com.github.melancholic.fintrace.core.ui.MoneyText
import com.github.melancholic.fintrace.core.ui.dayHeading
import com.github.melancholic.fintrace.core.ui.formatDate
import com.github.melancholic.fintrace.core.ui.formatMoney
import com.github.melancholic.fintrace.core.ui.formatMonth
import com.github.melancholic.fintrace.core.ui.formatRatio
import com.github.melancholic.fintrace.feature.statistics.resources.Res
import com.github.melancholic.fintrace.feature.statistics.resources.balance
import com.github.melancholic.fintrace.feature.statistics.resources.balance_ratio_since
import com.github.melancholic.fintrace.feature.statistics.resources.balance_show_closing
import com.github.melancholic.fintrace.feature.statistics.resources.balance_since
import com.github.melancholic.fintrace.feature.statistics.resources.cash_flow
import com.github.melancholic.fintrace.feature.statistics.resources.cash_flow_by_month
import com.github.melancholic.fintrace.feature.statistics.resources.cash_flow_picked
import com.github.melancholic.fintrace.feature.statistics.resources.chart_no_rate
import com.github.melancholic.fintrace.feature.statistics.resources.expenses
import com.github.melancholic.fintrace.feature.statistics.resources.income
import com.github.melancholic.fintrace.feature.statistics.resources.left_over
import com.github.melancholic.fintrace.feature.statistics.resources.left_over_of_income
import com.github.melancholic.fintrace.feature.statistics.resources.no_rate_show
import com.github.melancholic.fintrace.feature.statistics.resources.no_rate_text
import com.github.melancholic.fintrace.feature.statistics.resources.no_rate_title
import com.github.melancholic.fintrace.feature.statistics.resources.not_held_card
import com.github.melancholic.fintrace.feature.statistics.resources.statistics_loading
import com.github.melancholic.fintrace.feature.statistics.resources.transfers_counted
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlinx.datetime.yearMonth
import org.jetbrains.compose.resources.stringResource

internal const val PLACEHOLDER = "placeholder"

@Composable
internal fun StatisticsCard(
    title: String? = null,
    link: String? = null,
    onLink: (() -> Unit)? = null,
    linkLabel: String? = null, // what a screen reader says the link does, where its text is not enough
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.extraLarge) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (title != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(title, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleMedium)
                    if (link != null && onLink != null) {
                        val labelled = linkLabel?.let { Modifier.semantics { onClick(it, action = null) } } ?: Modifier
                        TextButton(
                            onLink,
                            labelled.heightIn(min = 48.dp).widthIn(min = 48.dp),
                            contentPadding = PaddingValues(start = 8.dp),
                        ) { Text(link) }
                    }
                }
            }
            content()
        }
    }
}

// A card without its answer: on its way, or, once a refresh has ended without it, not on the phone.
@Composable
internal fun Absent(
    title: String,
    height: Dp,
    ended: Boolean
) {
    if (ended) {
        StatisticsCard(title) {
            Text(stringResource(Res.string.not_held_card), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        return
    }
    val loading = stringResource(Res.string.statistics_loading, title)
    Surface(
        Modifier.fillMaxWidth().height(height).testTag(PLACEHOLDER).semantics { contentDescription = loading },
        shape = MaterialTheme.shapes.extraLarge,
    ) {}
}

@Composable
internal fun signColor(amount: Amount?): Color = when {
    amount == null || amount.tenThousandths == 0L -> Color.Unspecified
    amount.tenThousandths > 0 -> FintraceTheme.colors.positive
    else -> FintraceTheme.colors.negative
}

// An amount there may be no rate for, which is not zero.
@Composable
internal fun moneyWords(
    amount: Amount?,
    currency: String,
    sign: MoneySign = MoneySign.OWN
): String = amount?.let { formatMoney(Money(it, currency), sign) } ?: stringResource(Res.string.chart_no_rate)

@Composable
internal fun Figure(
    amount: Amount?,
    currency: String,
    color: Color,
    modifier: Modifier = Modifier,
    sign: MoneySign = MoneySign.OWN,
    large: Boolean = false,
) {
    val type = MaterialTheme.typography
    val style = (if (large) type.displayLarge else type.titleMedium).copy(color = color)
    if (amount == null) {
        Text(stringResource(Res.string.chart_no_rate), modifier, style = style)
    } else {
        MoneyText(Money(amount, currency), modifier, sign, style)
    }
}

@Composable
private fun Labelled(
    label: String,
    amount: Amount?,
    currency: String,
    color: Color
) {
    val words = "$label, ${moneyWords(amount, currency)}"
    Column(Modifier.clearAndSetSemantics { contentDescription = words }) {
        Text(label, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        Figure(amount, currency, color)
    }
}

@Composable
private fun IncomeAndExpenses(
    income: Amount?,
    expenses: Amount?,
    currency: String
) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(32.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Labelled(stringResource(Res.string.income), income, currency, FintraceTheme.colors.positive)
        Labelled(stringResource(Res.string.expenses), expenses, currency, FintraceTheme.colors.negative)
    }
}

@Composable
internal fun LeftOverCard(state: StatisticsState) {
    val flow = state.cashFlow
        ?: return Absent(stringResource(Res.string.left_over), 170.dp, state.stopped != null)
    val total = flow.total
    val label = stringResource(Res.string.left_over)
    // Without income there is no ratio, and a negative one would not be a share of it.
    val share = total.netRatio?.takeIf { it >= Ratio(0) }
        ?.let { stringResource(Res.string.left_over_of_income, formatRatio(it)) }
    val words = listOfNotNull(label, moneyWords(total.net, flow.currency), share).joinToString(", ")
    StatisticsCard {
        Column(Modifier.clearAndSetSemantics { contentDescription = words }) {
            Text(label, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            Figure(total.net, flow.currency, signColor(total.net), large = true)
            share?.let {
                Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            }
        }
        IncomeAndExpenses(total.income, total.expenses, flow.currency)
        if (state.pick.filter.countsTransfers) TransfersCounted()
    }
}

// With one account picked, money moved to or from it is income or an expense.
@Composable
internal fun TransfersCounted(modifier: Modifier = Modifier) {
    Text(
        stringResource(Res.string.transfers_counted),
        modifier,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.bodySmall,
    )
}

@Composable
internal fun BalanceCard(state: StatisticsState) {
    val history = state.balance
        ?: return Absent(stringResource(Res.string.balance), 300.dp, state.stopped != null)
    val period = state.pick.period
    val byMonth = period is Period.AllTime
    var picked by rememberSaveable(period, state.pick.filter) { mutableStateOf<String?>(null) }
    val point = picked?.let(LocalDate::parse)?.let { day -> history.points.find { it.start == day } }
    StatisticsCard(stringResource(Res.string.balance)) {
        // The closing figures keep their space under a picked day's: the chart must not move under the finger.
        Box {
            val hidden = if (point == null) Modifier else Modifier.alpha(0f).clearAndSetSemantics {}
            // Over all time `from` is the first month's first day, not the day the change is measured from.
            val since = (period as? Period.Dated)?.let { formatDate(it.before, state.pick.today) }
                ?: formatMonth(history.from.yearMonth)
            Closing(history, since, hidden)
            if (point != null) PickedPoint(point, history.currency, byMonth, state.pick.today)
        }
        BalanceChart(history, byMonth, state.pick.today, point?.start, onPick = { picked = it.toString() })
        if (point != null) {
            TextButton({ picked = null }, Modifier.heightIn(min = 48.dp), contentPadding = PaddingValues(0.dp)) {
                Text(stringResource(Res.string.balance_show_closing))
            }
        }
    }
}

@Composable
private fun PickedPoint(
    point: BalanceHistory.Point,
    currency: String,
    byMonth: Boolean,
    today: LocalDate
) {
    val date = if (byMonth) formatMonth(point.start.yearMonth) else dayHeading(point.start, today)
    Column(Modifier.semantics(mergeDescendants = true) {}) {
        Text(date, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        Figure(point.balance, currency, Color.Unspecified, large = true)
    }
}

@Composable
private fun Closing(
    history: BalanceHistory,
    since: String,
    modifier: Modifier
) {
    val closing = moneyWords(history.closing, history.currency)
    val change = history.change
    val tail = history.changeRatio
        ?.let { stringResource(Res.string.balance_ratio_since, formatRatio(it), since) }
        ?: stringResource(Res.string.balance_since, since)
    val words = if (change == null) {
        closing
    } else {
        "$closing, ${moneyWords(change, history.currency, MoneySign.ALWAYS)} $tail"
    }
    Column(modifier.clearAndSetSemantics { contentDescription = words }) {
        Figure(history.closing, history.currency, Color.Unspecified, large = true)
        if (change != null) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                MoneyText(
                    Money(change, history.currency),
                    sign = MoneySign.ALWAYS,
                    style = MaterialTheme.typography.bodySmall.copy(color = signColor(change), fontWeight = FontWeight.Bold),
                )
                Text(tail, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
internal fun CashFlowCard(
    state: StatisticsState,
    onByMonth: (() -> Unit)?,
    sayTransfers: Boolean = false, // where no card above says it
) {
    val flow = state.sixMonths
        ?: return Absent(stringResource(Res.string.cash_flow), 330.dp, state.stopped != null)
    val period = state.pick.period
    var picked by rememberSaveable(period, state.pick.filter) { mutableStateOf<String?>(null) }
    // The period's month, and of a year or all time the latest.
    val month = flow.months.find { it.month == picked?.let(YearMonth::parse) }
        ?: flow.months.find { it.month == (period as? Period.Month)?.month }
        ?: flow.months.lastOrNull()
    StatisticsCard(stringResource(Res.string.cash_flow), stringResource(Res.string.cash_flow_by_month), onByMonth) {
        if (month != null) PickedMonth(month, flow.currency)
        CashFlowChart(flow, month?.month, onPick = { picked = it.toString() })
        Legend()
        if (sayTransfers) TransfersCounted()
    }
}

@Composable
private fun PickedMonth(month: CashFlow.Month, currency: String) {
    val flows = month.flows
    val name = formatMonth(month.month)
    val words = stringResource(
        Res.string.cash_flow_picked,
        name,
        moneyWords(flows.net, currency, MoneySign.ALWAYS),
        moneyWords(flows.income, currency),
        moneyWords(flows.expenses, currency),
    )
    Column(
        Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = words },
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(name, Modifier.align(Alignment.CenterVertically), style = MaterialTheme.typography.bodyMedium)
            Figure(flows.net, currency, signColor(flows.net), sign = MoneySign.ALWAYS)
        }
        IncomeAndExpenses(flows.income, flows.expenses, currency)
    }
}

// The chart's own elements name income and expenses to a screen reader.
@Composable
private fun Legend() {
    FlowRow(Modifier.clearAndSetSemantics {}, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Key(FintraceTheme.colors.positive, stringResource(Res.string.income))
        Key(FintraceTheme.colors.negative, stringResource(Res.string.expenses))
    }
}

@Composable
private fun Key(color: Color, name: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(10.dp).background(color, CircleShape))
        Text(name, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
internal fun NoRateCard(
    pick: StatisticsPick,
    currencies: List<String>,
    onFilter: (StatisticsFilter) -> Unit
) {
    StatisticsCard(stringResource(Res.string.no_rate_title)) {
        Text(stringResource(Res.string.no_rate_text), color = MaterialTheme.colorScheme.onSurfaceVariant)
        currencies.forEach { currency ->
            val accounts = pick.accounts.filter { it.currency == currency }.mapTo(mutableSetOf()) { it.id }
            ActionButton(
                stringResource(Res.string.no_rate_show, currency),
                { onFilter(pick.filter.copy(accounts = accounts)) },
                Modifier.fillMaxWidth(),
            )
        }
    }
}
