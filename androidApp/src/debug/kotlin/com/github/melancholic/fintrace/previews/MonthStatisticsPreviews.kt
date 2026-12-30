package com.github.melancholic.fintrace.previews

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.PreviewFontScale
import androidx.compose.ui.tooling.preview.PreviewLightDark
import com.github.melancholic.fintrace.core.domain.Period
import com.github.melancholic.fintrace.core.domain.StatisticsFilter
import com.github.melancholic.fintrace.core.fakes.Scenario
import com.github.melancholic.fintrace.feature.statistics.MonthStatisticsActions
import com.github.melancholic.fintrace.feature.statistics.MonthStatisticsContent
import com.github.melancholic.fintrace.feature.statistics.StatisticsPick
import com.github.melancholic.fintrace.feature.statistics.listedPeriod
import com.github.melancholic.fintrace.feature.statistics.monthStatisticsState
import kotlinx.coroutines.flow.first
import kotlinx.datetime.YearMonth

@PreviewLightDark
@Composable
private fun AllTime() = Months(Period.AllTime)

@PreviewFontScale
@Composable
private fun PickedMonth() = Months(Period.Month(YearMonth(2026, 11)))

@Composable
private fun Months(period: Period) = Preview(
    Scenario.STATISTICS,
    read = { workspace ->
        val filter = StatisticsFilter()
        val accounts = ledger.accounts(workspace).first().filterNot { it.pending }
        val currency = ledger.openWorkspace().first()!!.defaultCurrency
        val pick = StatisticsPick(workspace, period, filter, clock.today.value, accounts, currency)
        monthStatisticsState(
            pick,
            statistics.cashFlow(workspace, listedPeriod(period), filter).first(),
            statistics.cashFlow(workspace, Period.AllTime, filter).first(),
            ledger.accounts(workspace).first(),
        )
    },
    page = { MonthStatisticsContent(it, MonthStatisticsActions({}, {}, {}, {}, {})) },
)
