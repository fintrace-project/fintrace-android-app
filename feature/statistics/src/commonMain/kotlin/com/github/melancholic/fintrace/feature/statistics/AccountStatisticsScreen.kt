package com.github.melancholic.fintrace.feature.statistics

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.github.melancholic.fintrace.core.domain.Period
import com.github.melancholic.fintrace.core.domain.StatisticsFilter
import com.github.melancholic.fintrace.core.domain.Stopped
import com.github.melancholic.fintrace.core.ui.PageScaffold
import com.github.melancholic.fintrace.core.ui.formatDate
import com.github.melancholic.fintrace.core.ui.formatRatio
import com.github.melancholic.fintrace.feature.statistics.resources.Res
import com.github.melancholic.fintrace.feature.statistics.resources.account_statistics_by_currency
import com.github.melancholic.fintrace.feature.statistics.resources.account_statistics_change_all_time
import com.github.melancholic.fintrace.feature.statistics.resources.account_statistics_change_since
import com.github.melancholic.fintrace.feature.statistics.resources.account_statistics_on
import com.github.melancholic.fintrace.feature.statistics.resources.account_statistics_rates
import com.github.melancholic.fintrace.feature.statistics.resources.account_statistics_title
import com.github.melancholic.fintrace.feature.statistics.resources.chart_no_rate
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel

private const val WHOLE = 10_000f

class AccountStatisticsActions(
    val back: () -> Unit,
    val period: (Period) -> Unit,
    val filter: (StatisticsFilter) -> Unit,
    val refresh: () -> Unit,
)

// [pickOwner] as StatisticsScreen's: the two share one period and filter.
@Composable
fun AccountStatisticsScreen(pickOwner: ViewModelStoreOwner, onBack: () -> Unit) {
    val picking = koinViewModel<StatisticsPickViewModel>(viewModelStoreOwner = pickOwner)
    val model = koinViewModel<AccountStatisticsViewModel>()
    val pick by picking.state.collectAsStateWithLifecycle()
    LaunchedEffect(pick) { model.show(pick) }
    val state by model.state.collectAsStateWithLifecycle()
    AccountStatisticsContent(state, AccountStatisticsActions(onBack, picking::show, picking::choose, model::refresh))
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AccountStatisticsContent(state: AccountStatisticsState?, actions: AccountStatisticsActions) {
    PageScaffold(stringResource(Res.string.account_statistics_title), onBack = actions.back) { insets ->
        if (state == null) return@PageScaffold
        PullToRefreshBox(state.refreshing, actions.refresh, Modifier.fillMaxSize().padding(insets)) {
            val instead = state.instead
            val nothing = state.noEntries
            when {
                instead != null -> InsteadPage(instead, state.pick, actions.period, actions.filter, actions.refresh)

                nothing != null -> UnderPickers(
                    state.pick,
                    actions.period,
                    actions.filter,
                    header = { AccountNotes(state) },
                ) { NothingPage(state.pick.period, nothing, it) }

                else -> Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                        .padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    PickControls(state.pick, actions.period, actions.filter)
                    AccountNotes(state)
                    BalancesCard(state)
                    ByCurrencyCard(state.currencies, state.stopped != null)
                }
            }
        }
    }
}

@Composable
private fun AccountNotes(state: AccountStatisticsState) {
    val lacks = state.accounts == null || state.currencies == null
    Notes(
        state.age,
        state.pick.today,
        state.withoutPending,
        state.withoutRate,
        // As the main page: the status line says "Offline" already.
        state.stopped?.takeIf { it != Stopped.Offline && lacks },
    )
}

@Composable
private fun BalancesCard(state: AccountStatisticsState) {
    val card = state.accounts
        ?: return Absent(stringResource(Res.string.account_statistics_title), 200.dp, state.stopped != null)
    val today = state.pick.today
    StatisticsCard(stringResource(Res.string.account_statistics_on, formatDate(card.asOf, today))) {
        if (card.rows.any { it.change != null }) {
            val period = state.pick.period
            Text(
                if (period is Period.Dated) {
                    stringResource(Res.string.account_statistics_change_since, formatDate(period.before, today))
                } else {
                    stringResource(Res.string.account_statistics_change_all_time)
                },
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        card.rows.forEach { AccountLine(it) }
    }
}

@Composable
private fun ByCurrencyCard(card: CurrencyCard?, ended: Boolean) {
    val title = stringResource(Res.string.account_statistics_by_currency)
    if (card == null) return Absent(title, 140.dp, ended)
    if (card.rows.isEmpty()) return
    val noRate = stringResource(Res.string.chart_no_rate)
    val shares = card.rows.map { row -> row.share?.let { formatRatio(it) } ?: noRate.takeIf { row.noRate } }
    val width = widest(shares.filterNotNull(), MaterialTheme.typography.bodySmall)
    StatisticsCard(title) {
        card.rows.forEachIndexed { index, row -> CurrencyLine(row, shares[index], width) }
        if (card.converted) {
            Text(
                stringResource(Res.string.account_statistics_rates),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

// [share] is the percentage, or why there is none.
@Composable
private fun CurrencyLine(
    row: CurrencyRow,
    share: String?,
    shareWidth: Dp
) {
    val currency = row.total.currency
    val words = listOfNotNull(currency, moneyWords(row.total.amount, currency), share).joinToString(", ")
    Column(
        Modifier.fillMaxWidth().padding(vertical = 4.dp).clearAndSetSemantics { contentDescription = words },
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(currency, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Figure(row.total.amount, currency, Color.Unspecified)
        }
        if (share != null) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (row.share != null) {
                    Bar(row.share.tenThousandths / WHOLE, MaterialTheme.colorScheme.primary, Modifier.weight(1f))
                } else {
                    Spacer(Modifier.weight(1f))
                }
                Text(
                    share,
                    Modifier.width(shareWidth),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                    textAlign = TextAlign.End,
                )
            }
        }
    }
}
