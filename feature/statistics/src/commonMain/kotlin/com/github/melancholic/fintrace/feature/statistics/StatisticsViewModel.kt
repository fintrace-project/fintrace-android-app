package com.github.melancholic.fintrace.feature.statistics

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.melancholic.fintrace.core.domain.Chart
import com.github.melancholic.fintrace.core.domain.Kind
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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate
import kotlin.time.Duration.Companion.seconds

// What the answers depend on: another of these is another set of requests.
private data class Asked(
    val workspace: WorkspaceId,
    val period: Period,
    val filter: StatisticsFilter,
    val today: LocalDate,
)

private fun StatisticsPick.asked() = Asked(workspace, period, filter, today)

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
    private val shown = MutableStateFlow<StatisticsPick?>(null)
    private val pulls = MutableStateFlow(0)
    private val refreshing = MutableStateFlow(false)

    // Requests run only while this is collected, so leaving the page cancels them and opening it makes them again.
    @OptIn(ExperimentalCoroutinesApi::class)
    val state: StateFlow<StatisticsState?> = shown.filterNotNull()
        .map { it.asked() }
        .distinctUntilChanged()
        .flatMapLatest(::page)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(LINGER.inWholeMilliseconds), null)

    fun show(pick: StatisticsPick?) {
        shown.value = pick ?: return
    }

    fun refresh() {
        sync.request()
        refreshing.value = true
        pulls.update { it + 1 }
    }

    private fun page(asked: Asked): Flow<StatisticsState> = channelFlow {
        // Why the last refresh left something out; null too until the first has ended.
        val stopped = MutableStateFlow<Stopped?>(null)
        launch {
            keepFetched(
                ledger.pulledAt(asked.workspace),
                pulls,
                sync,
                ask = { statistics.refresh(asked.workspace, asked.filter, chartsOf(asked.period)) },
                ended = { why ->
                    stopped.value = why
                    refreshing.value = false
                },
            )
        }
        content(asked, stopped).collect { send(it) }
    }

    private fun content(asked: Asked, stopped: Flow<Stopped?>): Flow<StatisticsState> = combine(
        shown.filterNotNull().filter { it.asked() == asked },
        answers(asked),
        combine(ledger.categories(asked.workspace), ledger.accounts(asked.workspace), ::Pair),
        combine(sync.state, ledger.opened(asked.workspace), everyMinute()) { sync, open, _ -> sync to open },
        combine(refreshing, stopped, ::Pair),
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

private val LINGER = 5.seconds
