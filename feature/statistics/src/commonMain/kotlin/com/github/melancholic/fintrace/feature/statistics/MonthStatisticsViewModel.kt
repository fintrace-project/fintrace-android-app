package com.github.melancholic.fintrace.feature.statistics

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.melancholic.fintrace.core.domain.Chart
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
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

// The period asked for is the listed one, not the picked.
private fun StatisticsPick.askedMonths() = asked().copy(period = listedPeriod(period))

class MonthStatisticsViewModel(
    private val statistics: Statistics,
    private val ledger: Ledger,
    private val sync: Sync,
    private val clock: PhoneClock,
) : ViewModel() {
    private val requests = PageRequests(ledger, sync)

    @OptIn(ExperimentalCoroutinesApi::class)
    val state: StateFlow<MonthStatisticsState?> = requests.picks
        .map { it.askedMonths() }
        .distinctUntilChanged()
        .flatMapLatest(::page)
        .whileShown(viewModelScope)

    fun show(pick: StatisticsPick?) = requests.show(pick)

    fun refresh() = requests.refresh()

    private fun page(asked: Asked): Flow<MonthStatisticsState> = requests.page(
        asked.workspace,
        ask = { statistics.refresh(asked.workspace, asked.filter, setOf(Chart.CashFlow(asked.period))) },
    ) { stopped -> content(asked, stopped) }

    private fun content(asked: Asked, stopped: Flow<Stopped?>): Flow<MonthStatisticsState> = combine(
        requests.picks.filter { it.askedMonths() == asked },
        combine(
            statistics.cashFlow(asked.workspace, asked.period, asked.filter),
            // What the phone holds already: not a request.
            statistics.cashFlow(asked.workspace, Period.AllTime, asked.filter),
            heldElsewhere(asked),
            ::Triple,
        ),
        ledger.accounts(asked.workspace),
        combine(sync.state, ledger.opened(asked.workspace), everyMinute()) { sync, open, _ -> sync to open },
        combine(requests.refreshing, stopped, ::Pair),
    ) { pick, (answer, allTime, lastHeld), accounts, (sync, open), (refreshing, why) ->
        monthStatisticsState(
            pick,
            answer,
            allTime,
            accounts,
            lastHeld,
            ageOf(listOfNotNull(answer?.at), sync, open?.pulledAt, asked.today, clock),
            refreshing,
            why,
            open.firstPullStage(sync),
        )
    }

    // The latest period the phone holds, where the months this page would list for it are held too.
    @OptIn(ExperimentalCoroutinesApi::class)
    private fun heldElsewhere(asked: Asked): Flow<Period.Dated?> = statistics
        .lastHeld(asked.workspace, asked.filter)
        .flatMapLatest { held ->
            if (held == null) return@flatMapLatest flowOf(null)
            statistics.cashFlow(asked.workspace, listedPeriod(held), asked.filter)
                .map { answer -> held.takeIf { answer != null } }
        }
}
