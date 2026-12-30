package com.github.melancholic.fintrace.previews

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.PreviewFontScale
import androidx.compose.ui.tooling.preview.PreviewLightDark
import com.github.melancholic.fintrace.core.domain.Period
import com.github.melancholic.fintrace.core.domain.StatisticsFilter
import com.github.melancholic.fintrace.core.fakes.Scenario
import com.github.melancholic.fintrace.feature.statistics.HabitsActions
import com.github.melancholic.fintrace.feature.statistics.HabitsAnswers
import com.github.melancholic.fintrace.feature.statistics.HabitsContent
import com.github.melancholic.fintrace.feature.statistics.StatisticsPick
import com.github.melancholic.fintrace.feature.statistics.habitsState
import kotlinx.coroutines.flow.first
import kotlinx.datetime.YearMonth

private val JANUARY = Period.Month(YearMonth(2027, 1))

@PreviewLightDark
@Composable
private fun Month() = Habits(Scenario.STATISTICS, JANUARY)

@PreviewFontScale
@Composable
private fun OlderCore() = Habits(Scenario.STATISTICS_OLDER_CORE, JANUARY)

@PreviewLightDark
@Composable
private fun Year() = Habits(Scenario.STATISTICS, Period.Year(2026))

@PreviewLightDark
@Composable
private fun AllTime() = Habits(Scenario.STATISTICS, Period.AllTime)

@PreviewLightDark
@Composable
private fun NotHeld() = Habits(Scenario.STATISTICS_OFFLINE, Period.Month(YearMonth(2027, 2)))

@Composable
private fun Habits(scenario: Scenario, period: Period) = Preview(
    scenario,
    read = { workspace ->
        val filter = StatisticsFilter()
        val accounts = ledger.accounts(workspace).first()
        val currency = ledger.openWorkspace().first()!!.defaultCurrency
        val today = clock.today.value
        val daysOf = period as? Period.Dated ?: Period.Year(today.year)
        habitsState(
            StatisticsPick(workspace, period, filter, today, accounts.filterNot { it.pending }, currency),
            HabitsAnswers(
                statistics.days(workspace, daysOf, filter).first(),
                statistics.weekdays(workspace, period, filter).first(),
                statistics.cashFlow(workspace, period, filter).first(),
                statistics.cashFlow(workspace, Period.AllTime, filter).first(),
                statistics.lastHeld(workspace, filter).first(),
            ),
            accounts,
            stopped = sync.state.value.stopped,
        )
    },
    page = { HabitsContent(it, HabitsActions(back = {}, year = {}, period = {}, filter = {}, refresh = {})) },
)
