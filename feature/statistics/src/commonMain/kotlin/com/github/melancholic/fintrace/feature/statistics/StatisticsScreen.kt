package com.github.melancholic.fintrace.feature.statistics

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.github.melancholic.fintrace.core.domain.Period
import com.github.melancholic.fintrace.core.domain.StatisticsFilter
import com.github.melancholic.fintrace.core.ui.PageScaffold
import com.github.melancholic.fintrace.core.ui.formatDate
import com.github.melancholic.fintrace.core.ui.formatTime
import com.github.melancholic.fintrace.feature.statistics.resources.Res
import com.github.melancholic.fintrace.feature.statistics.resources.statistics_ago_day
import com.github.melancholic.fintrace.feature.statistics.resources.statistics_ago_days
import com.github.melancholic.fintrace.feature.statistics.resources.statistics_ago_hours
import com.github.melancholic.fintrace.feature.statistics.resources.statistics_ago_minutes
import com.github.melancholic.fintrace.feature.statistics.resources.statistics_ago_now
import com.github.melancholic.fintrace.feature.statistics.resources.statistics_as_of
import com.github.melancholic.fintrace.feature.statistics.resources.statistics_title
import com.github.melancholic.fintrace.feature.statistics.resources.statistics_without_pending
import com.github.melancholic.fintrace.feature.statistics.resources.statistics_without_rate
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel

// Where the cards lead; a card without one shows no link.
class StatisticsLinks(
    val categories: (() -> Unit)? = null,
    val months: (() -> Unit)? = null,
    val accounts: (() -> Unit)? = null,
    val habits: (() -> Unit)? = null,
)

// [pickOwner] outlives every statistics page: they share one period and filter.
@Composable
fun StatisticsScreen(pickOwner: ViewModelStoreOwner) {
    val picking = koinViewModel<StatisticsPickViewModel>(viewModelStoreOwner = pickOwner)
    val model = koinViewModel<StatisticsViewModel>()
    val pick by picking.state.collectAsStateWithLifecycle()
    LaunchedEffect(pick) { model.show(pick) }
    val state by model.state.collectAsStateWithLifecycle()
    StatisticsContent(state, StatisticsLinks(), picking::show, picking::choose, model::refresh)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StatisticsContent(
    state: StatisticsState?,
    links: StatisticsLinks,
    onPeriod: (Period) -> Unit,
    onFilter: (StatisticsFilter) -> Unit,
    onRefresh: () -> Unit,
) {
    PageScaffold(stringResource(Res.string.statistics_title)) { insets ->
        if (state == null) return@PageScaffold
        PullToRefreshBox(state.refreshing, onRefresh, Modifier.fillMaxSize().padding(insets)) {
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                    .padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                PickControls(state.pick, onPeriod, onFilter)
                Notes(state)
                val noRate = state.noRate
                if (noRate != null) {
                    NoRateCard(state.pick, noRate, onFilter)
                } else {
                    LeftOverCard(state)
                    BalanceCard(state)
                    CashFlowCard(state, links.months)
                    ExpensesCardView(state.expenses, links.categories)
                    AccountsCardView(state.accounts, state.pick.today, links.accounts)
                    WeekdaysCard(state.weekdays, links.habits)
                }
            }
        }
    }
}

// What holds for the whole page.
@Composable
private fun Notes(state: StatisticsState) {
    val age = state.age
    val withoutRate = state.withoutRate.takeIf { state.noRate == null }.orEmpty()
    if (age == null && !state.withoutPending && withoutRate.isEmpty()) return
    Column(Modifier.padding(horizontal = 4.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        val style = MaterialTheme.typography.bodySmall
        val soft = MaterialTheme.colorScheme.onSurfaceVariant
        if (age != null) {
            val at = if (age.at.date == state.pick.today) formatTime(age.at) else formatDate(age.at.date, state.pick.today)
            Text(stringResource(Res.string.statistics_as_of, at, ago(age)), color = soft, style = style)
        }
        if (state.withoutPending) {
            Text(stringResource(Res.string.statistics_without_pending), color = soft, style = style)
        }
        if (withoutRate.isNotEmpty()) {
            Text(
                stringResource(Res.string.statistics_without_rate, withoutRate.joinToString(" · ")),
                style = style,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

@Composable
private fun ago(age: Age): String = age.ago.toComponents { days, hours, minutes, _, _ ->
    when {
        days > 1 -> stringResource(Res.string.statistics_ago_days, days.toInt())
        days == 1L -> stringResource(Res.string.statistics_ago_day)
        hours > 0 -> stringResource(Res.string.statistics_ago_hours, hours)
        minutes > 0 -> stringResource(Res.string.statistics_ago_minutes, minutes)
        else -> stringResource(Res.string.statistics_ago_now)
    }
}
