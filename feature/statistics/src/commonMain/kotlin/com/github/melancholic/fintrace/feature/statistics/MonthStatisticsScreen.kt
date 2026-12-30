package com.github.melancholic.fintrace.feature.statistics

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.github.melancholic.fintrace.core.domain.Amount
import com.github.melancholic.fintrace.core.domain.Flows
import com.github.melancholic.fintrace.core.domain.Money
import com.github.melancholic.fintrace.core.domain.Period
import com.github.melancholic.fintrace.core.domain.StatisticsFilter
import com.github.melancholic.fintrace.core.ui.FintraceIcons
import com.github.melancholic.fintrace.core.ui.MoneySign
import com.github.melancholic.fintrace.core.ui.MoneyText
import com.github.melancholic.fintrace.core.ui.PageScaffold
import com.github.melancholic.fintrace.core.ui.formatMonth
import com.github.melancholic.fintrace.core.ui.formatRatio
import com.github.melancholic.fintrace.core.ui.formatShortMonth
import com.github.melancholic.fintrace.feature.statistics.resources.Res
import com.github.melancholic.fintrace.feature.statistics.resources.chart_no_rate
import com.github.melancholic.fintrace.feature.statistics.resources.month_statistics_kept
import com.github.melancholic.fintrace.feature.statistics.resources.month_statistics_no_entries
import com.github.melancholic.fintrace.feature.statistics.resources.month_statistics_overspent
import com.github.melancholic.fintrace.feature.statistics.resources.month_statistics_show
import com.github.melancholic.fintrace.feature.statistics.resources.month_statistics_so_far
import com.github.melancholic.fintrace.feature.statistics.resources.month_statistics_spoken
import com.github.melancholic.fintrace.feature.statistics.resources.month_statistics_spoken_empty
import com.github.melancholic.fintrace.feature.statistics.resources.month_statistics_spoken_running
import com.github.melancholic.fintrace.feature.statistics.resources.month_statistics_title
import com.github.melancholic.fintrace.feature.statistics.resources.month_statistics_year
import kotlinx.datetime.YearMonth
import kotlinx.datetime.yearMonth
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel

private val CHECK = 18.dp

class MonthStatisticsActions(
    val back: () -> Unit,
    val month: (YearMonth) -> Unit,
    val period: (Period) -> Unit,
    val filter: (StatisticsFilter) -> Unit,
    val refresh: () -> Unit,
)

// [pickOwner] as StatisticsScreen's: the two share one period and filter.
@Composable
fun MonthStatisticsScreen(pickOwner: ViewModelStoreOwner, onBack: () -> Unit) {
    val picking = koinViewModel<StatisticsPickViewModel>(viewModelStoreOwner = pickOwner)
    val model = koinViewModel<MonthStatisticsViewModel>()
    val pick by picking.state.collectAsStateWithLifecycle()
    LaunchedEffect(pick) { model.show(pick) }
    val state by model.state.collectAsStateWithLifecycle()
    val month: (YearMonth) -> Unit = {
        picking.show(Period.Month(it))
        onBack()
    }
    MonthStatisticsContent(state, MonthStatisticsActions(onBack, month, picking::show, picking::choose, model::refresh))
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MonthStatisticsContent(state: MonthStatisticsState?, actions: MonthStatisticsActions) {
    PageScaffold(stringResource(Res.string.month_statistics_title), onBack = actions.back) { insets ->
        if (state == null) return@PageScaffold
        PullToRefreshBox(state.refreshing, actions.refresh, Modifier.fillMaxSize().padding(insets)) {
            val instead = state.instead
            val nothing = state.noEntries
            when {
                instead != null ->
                    InsteadPage(instead, state.pick, actions.period, actions.filter, actions.refresh, missing = state.listed)

                nothing != null -> UnderPickers(state.pick, actions.period, actions.filter, header = { Words(state) }) {
                    NothingPage(state.listed, nothing, it)
                }

                else -> Months(state, actions)
            }
        }
    }
}

// What stands between the pickers and the figures.
@Composable
private fun Words(state: MonthStatisticsState) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        val listed = state.listed
        // The picker shows the month: say what is listed under it.
        if (state.pick.period is Period.Month && listed is Period.Year) {
            Text(
                stringResource(Res.string.month_statistics_year, listed.year.toString()),
                Modifier.padding(horizontal = 4.dp),
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        Notes(state.age, state.pick.today, state.withoutPending, state.withoutRate.takeIf { state.noRate == null }.orEmpty())
        if (state.pick.filter.countsTransfers) TransfersCounted(Modifier.padding(horizontal = 4.dp))
    }
}

@Composable
private fun Months(state: MonthStatisticsState, actions: MonthStatisticsActions) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 16.dp)) {
        item {
            Column(Modifier.padding(bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                PickControls(state.pick, actions.period, actions.filter)
                Words(state)
            }
        }
        val figures = state.figures
        val noRate = state.noRate
        when {
            noRate != null -> item { NoRateCard(state.pick, noRate, actions.filter) }

            figures == null -> item { Absent(stringResource(Res.string.month_statistics_title), 330.dp, ended = false) }

            else -> itemsIndexed(figures.rows, key = { _, row -> row.month.toString() }) { index, row ->
                val year = row.month.year
                CardPart(first = index == 0, last = index == figures.rows.lastIndex) {
                    val newYear = index == 0 || figures.rows[index - 1].month.year != year
                    if (index > 0) HorizontalDivider()
                    if (newYear) {
                        Text(
                            year.toString(),
                            Modifier.padding(top = 10.dp).semantics { heading() },
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                    MonthLine(
                        row,
                        figures.currency,
                        picked = (state.pick.period as? Period.Month)?.month == row.month,
                        running = state.pick.today.yearMonth == row.month,
                        actions.month,
                    )
                }
            }
        }
    }
}

// A slice of one card, so that a long list stays lazy.
@Composable
private fun CardPart(
    first: Boolean,
    last: Boolean,
    content: @Composable () -> Unit
) {
    var shape = MaterialTheme.shapes.extraLarge
    val square = CornerSize(0.dp)
    if (!first) shape = shape.copy(topStart = square, topEnd = square)
    if (!last) shape = shape.copy(bottomStart = square, bottomEnd = square)
    Surface(Modifier.fillMaxWidth(), shape = shape) {
        Column(Modifier.padding(start = 16.dp, end = 16.dp, top = if (first) 6.dp else 0.dp, bottom = if (last) 6.dp else 0.dp)) {
            content()
        }
    }
}

@Composable
private fun MonthLine(
    row: MonthRow,
    currency: String,
    picked: Boolean,
    running: Boolean,
    onMonth: (YearMonth) -> Unit,
) {
    val words = spoken(row, currency, running)
    val show = stringResource(Res.string.month_statistics_show)
    Column(
        Modifier.fillMaxWidth()
            .semantics { selected = picked }
            .clickable(onClickLabel = show, role = Role.Button) { onMonth(row.month) }
            .heightIn(min = 48.dp)
            .padding(vertical = 10.dp)
            .clearAndSetSemantics { contentDescription = words },
        verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
    ) {
        val flows = row.flows
        FlowRow(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(Modifier.padding(end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                // A mark besides the colour: the picked month.
                if (picked) {
                    Icon(painterResource(FintraceIcons.check), contentDescription = null, Modifier.padding(end = 4.dp).size(CHECK))
                }
                Text(formatShortMonth(row.month), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                if (running) {
                    Text(
                        stringResource(Res.string.month_statistics_so_far),
                        Modifier.padding(start = 6.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
            if (flows == null) {
                Text(
                    stringResource(Res.string.month_statistics_no_entries),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium,
                )
            } else {
                Figure(flows.net, currency, signColor(flows.net), sign = MoneySign.ALWAYS)
            }
        }
        if (flows != null) Sides(flows, currency)
    }
}

@Composable
private fun Sides(flows: Flows, currency: String) {
    FlowRow(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        itemVerticalAlignment = Alignment.Bottom,
    ) {
        // No mark between the two: their signs part them, and nothing is left hanging when they wrap.
        FlowRow(Modifier.padding(end = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Side(flows.income, currency, MoneySign.PLUS)
            Side(flows.expenses, currency, MoneySign.MINUS)
        }
        kept(flows)?.let {
            Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun Side(
    amount: Amount?,
    currency: String,
    sign: MoneySign
) {
    val style = MaterialTheme.typography.bodySmall
    if (amount == null) {
        Text(stringResource(Res.string.chart_no_rate), style = style)
    } else {
        MoneyText(Money(amount, currency), sign = sign, style = style)
    }
}

// Overspending is read from the sign of Core's net; the share is Core's alone.
@Composable
private fun kept(flows: Flows): String? {
    val net = flows.net ?: return null
    if (net < Amount(0)) return stringResource(Res.string.month_statistics_overspent)
    return flows.netRatio?.let { stringResource(Res.string.month_statistics_kept, formatRatio(it)) }
}

@Composable
private fun spoken(
    row: MonthRow,
    currency: String,
    running: Boolean
): String {
    val month = formatMonth(row.month)
    val name = if (running) stringResource(Res.string.month_statistics_spoken_running, month) else month
    val flows = row.flows ?: return stringResource(Res.string.month_statistics_spoken_empty, name)
    val words = stringResource(
        Res.string.month_statistics_spoken,
        name,
        moneyWords(flows.net, currency, MoneySign.ALWAYS),
        moneyWords(flows.income, currency),
        moneyWords(flows.expenses, currency),
    )
    return listOfNotNull(words, kept(flows)).joinToString(", ")
}
