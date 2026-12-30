package com.github.melancholic.fintrace.feature.statistics

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.melancholic.fintrace.core.domain.Chart
import com.github.melancholic.fintrace.core.domain.Kind
import com.github.melancholic.fintrace.core.domain.Ledger
import com.github.melancholic.fintrace.core.domain.Period
import com.github.melancholic.fintrace.core.domain.PhoneClock
import com.github.melancholic.fintrace.core.domain.Statistics
import com.github.melancholic.fintrace.core.domain.Stopped
import com.github.melancholic.fintrace.core.domain.Sync
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map

private fun chartsOf(period: Period) = setOf(
    Chart.CashFlow(period),
    Chart.SixMonths(period),
    Chart.Balance(period),
    Chart.Categories(period, Kind.EXPENSE),
    Chart.Accounts(period),
    Chart.Weekdays(period),
)

class StatisticsViewModel(
    private val statistics: Statistics,
    private val ledger: Ledger,
    private val sync: Sync,
    private val clock: PhoneClock,
) : ViewModel() {
    private val requests = PageRequests(ledger, sync)

    @OptIn(ExperimentalCoroutinesApi::class)
    val state: StateFlow<StatisticsState?> = requests.picks
        .map { it.asked() }
        .distinctUntilChanged()
        .flatMapLatest(::page)
        .whileShown(viewModelScope)

    fun show(pick: StatisticsPick?) = requests.show(pick)

    fun refresh() = requests.refresh()

    private fun page(asked: Asked): Flow<StatisticsState> = requests.page(
        asked.workspace,
        ask = { statistics.refresh(asked.workspace, asked.filter, chartsOf(asked.period)) },
    ) { stopped -> content(asked, stopped) }

    private fun content(asked: Asked, stopped: Flow<Stopped?>): Flow<StatisticsState> = combine(
        requests.picks.filter { it.asked() == asked },
        answers(asked),
        combine(ledger.categories(asked.workspace), ledger.accounts(asked.workspace), ::Pair),
        combine(sync.state, ledger.opened(asked.workspace), everyMinute()) { sync, open, _ -> sync to open },
        combine(requests.refreshing, stopped, ::Pair),
    ) { pick, answers, (categories, accounts), (sync, open), (refreshing, why) ->
        statisticsState(
            pick,
            answers,
            categories,
            accounts,
            ageOf(answers.fetchedAt(), sync, open?.pulledAt, asked.today, clock),
            refreshing,
            why,
            open.firstPullStage(sync),
        )
    }

    private fun answers(asked: Asked): Flow<HeldAnswers> {
        val (workspace, period, filter) = asked
        return combine(
            combine(
                statistics.cashFlow(workspace, period, filter),
                statistics.sixMonths(workspace, period, filter),
                statistics.balance(workspace, period, filter),
                ::Triple,
            ),
            combine(
                statistics.categories(workspace, period, Kind.EXPENSE, filter),
                statistics.accounts(workspace, period, filter),
                statistics.weekdays(workspace, period, filter),
                ::Triple,
            ),
            // What the phone holds already: neither is a request.
            combine(statistics.cashFlow(workspace, Period.AllTime, filter), statistics.lastHeld(workspace, filter), ::Pair),
        ) { (cashFlow, sixMonths, balance), (categories, accounts, weekdays), (allTime, lastHeld) ->
            HeldAnswers(cashFlow, sixMonths, balance, categories, accounts, weekdays, allTime, lastHeld)
        }
    }

    private fun HeldAnswers.fetchedAt() =
        listOfNotNull(cashFlow?.at, sixMonths?.at, balance?.at, categories?.at, accounts?.at, weekdays?.at)
}
