package com.github.melancholic.fintrace.feature.statistics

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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate
import kotlin.time.Duration.Companion.seconds

private data class AskedMonths(
    val workspace: WorkspaceId,
    val listed: Period,
    val filter: StatisticsFilter,
    val today: LocalDate,
)

private fun StatisticsPick.askedMonths() = AskedMonths(workspace, listedPeriod(period), filter, today)

class MonthStatisticsViewModel(
    private val statistics: Statistics,
    private val ledger: Ledger,
    private val sync: Sync,
    private val clock: PhoneClock,
) : ViewModel() {
    private val shown = MutableStateFlow<StatisticsPick?>(null)
    private val pulls = MutableStateFlow(0)
    private val refreshing = MutableStateFlow(false)

    // Requests run only while this is collected, as StatisticsViewModel's.
    @OptIn(ExperimentalCoroutinesApi::class)
    val state: StateFlow<MonthStatisticsState?> = shown.filterNotNull()
        .map { it.askedMonths() }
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

    private fun page(asked: AskedMonths): Flow<MonthStatisticsState> = channelFlow {
        val stopped = MutableStateFlow<Stopped?>(null)
        launch {
            keepFetched(
                ledger.pulledAt(asked.workspace),
                pulls,
                sync,
                ask = { statistics.refresh(asked.workspace, asked.filter, setOf(Chart.CashFlow(asked.listed))) },
                ended = { why ->
                    stopped.value = why
                    refreshing.value = false
                },
            )
        }
        content(asked, stopped).collect { send(it) }
    }

    private fun content(asked: AskedMonths, stopped: Flow<Stopped?>): Flow<MonthStatisticsState> = combine(
        shown.filterNotNull().filter { it.askedMonths() == asked },
        combine(
            statistics.cashFlow(asked.workspace, asked.listed, asked.filter),
            // What the phone holds already: not a request.
            statistics.cashFlow(asked.workspace, Period.AllTime, asked.filter),
            heldElsewhere(asked),
            ::Triple,
        ),
        ledger.accounts(asked.workspace),
        combine(sync.state, ledger.opened(asked.workspace), everyMinute()) { sync, open, _ -> sync to open },
        combine(refreshing, stopped, ::Pair),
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
    private fun heldElsewhere(asked: AskedMonths): Flow<Period.Dated?> = statistics
        .lastHeld(asked.workspace, asked.filter)
        .flatMapLatest { held ->
            if (held == null) return@flatMapLatest flowOf(null)
            statistics.cashFlow(asked.workspace, listedPeriod(held), asked.filter)
                .map { answer -> held.takeIf { answer != null } }
        }
}

private val LINGER = 5.seconds
