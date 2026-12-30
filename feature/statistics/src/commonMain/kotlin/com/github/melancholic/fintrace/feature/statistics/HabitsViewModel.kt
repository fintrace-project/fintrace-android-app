package com.github.melancholic.fintrace.feature.statistics

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.melancholic.fintrace.core.domain.Chart
import com.github.melancholic.fintrace.core.domain.Ledger
import com.github.melancholic.fintrace.core.domain.Period
import com.github.melancholic.fintrace.core.domain.PhoneClock
import com.github.melancholic.fintrace.core.domain.Statistics
import com.github.melancholic.fintrace.core.domain.StatisticsFilter
import com.github.melancholic.fintrace.core.domain.Stopped
import com.github.melancholic.fintrace.core.domain.Sync
import com.github.melancholic.fintrace.core.domain.WorkspaceId
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

class HabitsViewModel(
    private val statistics: Statistics,
    private val ledger: Ledger,
    private val sync: Sync,
    private val clock: PhoneClock,
    private val saved: SavedStateHandle,
) : ViewModel() {
    private val year = saved.getStateFlow<Int?>(YEAR, null)
    private val requests = PageRequests(ledger, sync)

    @OptIn(ExperimentalCoroutinesApi::class)
    val state: StateFlow<HabitsState?> = requests.picks
        .map { it.asked() }
        .distinctUntilChanged()
        .flatMapLatest { asked -> daysOf(asked).map { asked to it } }
        .distinctUntilChanged()
        .flatMapLatest { (asked, daysOf) -> page(asked, daysOf) }
        .whileShown(viewModelScope)

    fun show(pick: StatisticsPick?) = requests.show(pick)

    // Of all time, for this page alone: the tab's period stays.
    fun showYear(year: Int) {
        saved[YEAR] = year
    }

    fun refresh() = requests.refresh()

    private fun daysOf(asked: Asked): Flow<Period.Dated> = when (val period = asked.period) {
        is Period.Dated -> flowOf(period)

        Period.AllTime -> combine(year, allTime(asked)) { chosen, all ->
            Period.Year(shownYear(chosen, asked.today, all?.firstYear))
        }
    }

    private fun allTime(asked: Asked) = statistics.cashFlow(asked.workspace, Period.AllTime, asked.filter)

    private fun page(asked: Asked, daysOf: Period.Dated): Flow<HabitsState> = requests.page(
        asked.workspace,
        ask = {
            val charts = setOf(Chart.Days(daysOf), Chart.Weekdays(asked.period))
            statistics.refresh(asked.workspace, asked.filter, charts)
        },
    ) { stopped -> content(asked, daysOf, stopped) }

    private fun content(
        asked: Asked,
        daysOf: Period.Dated,
        stopped: Flow<Stopped?>
    ): Flow<HabitsState> = combine(
        requests.picks.filter { it.asked() == asked },
        answers(asked, daysOf),
        ledger.accounts(asked.workspace),
        combine(sync.state, ledger.opened(asked.workspace), everyMinute()) { sync, open, _ -> sync to open },
        combine(requests.refreshing, stopped, ::Pair),
    ) { pick, answers, accounts, (sync, open), (refreshing, why) ->
        val fetched = listOfNotNull(answers.days?.at, answers.weekdays?.at)
        habitsState(
            pick,
            answers,
            accounts,
            year = (daysOf as? Period.Year)?.year ?: asked.today.year,
            age = ageOf(fetched, sync, open?.pulledAt, asked.today, clock),
            refreshing = refreshing,
            stopped = why,
            pulling = open.firstPullStage(sync),
            pulledAt = open?.pulledAt,
        )
    }

    private fun answers(asked: Asked, daysOf: Period.Dated): Flow<HabitsAnswers> {
        val (workspace, period, filter) = asked
        return combine(
            statistics.days(workspace, daysOf, filter),
            statistics.weekdays(workspace, period, filter),
            statistics.cashFlow(workspace, period, filter),
            allTime(asked),
            lastHeld(workspace, filter),
            ::HabitsAnswers,
        )
    }

    // The latest period with cash flow, if this page has something of it too.
    @OptIn(ExperimentalCoroutinesApi::class)
    private fun lastHeld(workspace: WorkspaceId, filter: StatisticsFilter): Flow<Period.Dated?> =
        statistics.lastHeld(workspace, filter).flatMapLatest { period ->
            if (period == null) return@flatMapLatest flowOf(null)
            combine(statistics.days(workspace, period, filter), statistics.weekdays(workspace, period, filter)) { days, weekdays ->
                period.takeIf { days != null || weekdays != null }
            }
        }
}

private const val YEAR = "habitsStatisticsYear"
