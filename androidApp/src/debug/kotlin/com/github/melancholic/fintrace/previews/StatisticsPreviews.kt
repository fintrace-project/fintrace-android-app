package com.github.melancholic.fintrace.previews

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.PreviewFontScale
import androidx.compose.ui.tooling.preview.PreviewLightDark
import com.github.melancholic.fintrace.core.domain.Kind
import com.github.melancholic.fintrace.core.domain.Period
import com.github.melancholic.fintrace.core.domain.StatisticsFilter
import com.github.melancholic.fintrace.core.fakes.Scenario
import com.github.melancholic.fintrace.feature.statistics.HeldAnswers
import com.github.melancholic.fintrace.feature.statistics.StatisticsContent
import com.github.melancholic.fintrace.feature.statistics.StatisticsLinks
import com.github.melancholic.fintrace.feature.statistics.StatisticsPick
import com.github.melancholic.fintrace.feature.statistics.statisticsState
import kotlinx.coroutines.flow.first
import kotlinx.datetime.YearMonth

@PreviewLightDark
@Composable
private fun Page() = Statistics(Scenario.STATISTICS)

@PreviewFontScale
@Composable
private fun OlderCore() = Statistics(Scenario.STATISTICS_OLDER_CORE)

@PreviewLightDark
@Composable
private fun NoRate() = Statistics(Scenario.STATISTICS, StatisticsFilter(currency = "GEL"))

// January 2027, the mocks' month.
@Composable
private fun Statistics(scenario: Scenario, filter: StatisticsFilter = StatisticsFilter()) = Preview(
    scenario,
    read = { workspace ->
        val period = Period.Month(YearMonth(2027, 1))
        val accounts = ledger.accounts(workspace).first()
        val currency = ledger.openWorkspace().first()!!.defaultCurrency
        statisticsState(
            StatisticsPick(workspace, period, filter, clock.today.value, accounts.filterNot { it.pending }, currency),
            HeldAnswers(
                statistics.cashFlow(workspace, period, filter).first(),
                statistics.sixMonths(workspace, period, filter).first(),
                statistics.balance(workspace, period, filter).first(),
                statistics.categories(workspace, period, Kind.EXPENSE, filter).first(),
                statistics.accounts(workspace, period, filter).first(),
                statistics.weekdays(workspace, period, filter).first(),
            ),
            ledger.categories(workspace).first(),
            accounts,
        )
    },
    page = { StatisticsContent(it, StatisticsLinks(), onPeriod = {}, onFilter = {}, onRefresh = {}) },
)
