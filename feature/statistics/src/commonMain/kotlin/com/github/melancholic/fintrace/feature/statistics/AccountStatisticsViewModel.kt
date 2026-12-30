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

private data class AskedAccounts(
    val workspace: WorkspaceId,
    val period: Period,
    val filter: StatisticsFilter,
    val today: LocalDate,
)

private fun StatisticsPick.askedAccounts() = AskedAccounts(workspace, period, filter, today)

class AccountStatisticsViewModel(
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
    val state: StateFlow<AccountStatisticsState?> = shown.filterNotNull()
        .map { it.askedAccounts() }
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

    private fun page(asked: AskedAccounts): Flow<AccountStatisticsState> = channelFlow {
        val stopped = MutableStateFlow<Stopped?>(null)
        val charts = setOf(Chart.Accounts(asked.period), Chart.Balance(asked.period))
        launch {
            keepFetched(
                ledger.pulledAt(asked.workspace),
                pulls,
                sync,
                ask = { statistics.refresh(asked.workspace, asked.filter, charts) },
                ended = { why ->
                    stopped.value = why
                    refreshing.value = false
                },
            )
        }
        content(asked, stopped).collect { send(it) }
    }

    private fun content(asked: AskedAccounts, stopped: Flow<Stopped?>): Flow<AccountStatisticsState> {
        val (workspace, period, filter) = asked
        val answers = combine(
            statistics.accounts(workspace, period, filter),
            statistics.balance(workspace, period, filter),
            // Held already or not at all, never asked for: they only tell a period with nothing in it.
            statistics.cashFlow(workspace, period, filter),
            statistics.cashFlow(workspace, Period.AllTime, filter),
            lastHeld(workspace, filter),
        ) { accounts, balance, cashFlow, allTime, lastHeld ->
            HeldAnswers(cashFlow, null, balance, null, accounts, null, allTime, lastHeld)
        }
        return combine(
            shown.filterNotNull().filter { it.askedAccounts() == asked },
            answers,
            ledger.accounts(workspace),
            combine(sync.state, ledger.opened(workspace), everyMinute()) { sync, open, _ -> sync to open },
            combine(refreshing, stopped, ::Pair),
        ) { pick, held, accounts, (sync, open), (refreshing, why) ->
            val card = held.accounts?.value?.let { accountsOf(it, accounts) }
            val history = held.balance?.value
            val instead = insteadOf(
                pick,
                accounts,
                held = card != null || history != null,
                held.lastHeld,
                why,
                open.firstPullStage(sync),
            )
            AccountStatisticsState(
                pick = pick,
                accounts = card,
                currencies = history?.let { currencyCard(it, card?.rows?.size) },
                // Where nothing is added up, nothing is left out of it either.
                withoutRate = history?.takeIf { it.closing != null }?.withoutRate.orEmpty(),
                age = ageOf(listOfNotNull(held.accounts?.at, held.balance?.at), sync, open?.pulledAt, asked.today, clock),
                withoutPending = accounts.any {
                    (filter.accounts.isEmpty() || it.id in filter.accounts) && it.balance.waiting > 0
                },
                refreshing = refreshing,
                stopped = why,
                instead = instead,
                noEntries = noEntriesOf(period, held)?.takeIf { it.alone },
            )
        }
    }

    // The main page's last period, if this page's figures of it are held too.
    @OptIn(ExperimentalCoroutinesApi::class)
    private fun lastHeld(workspace: WorkspaceId, filter: StatisticsFilter): Flow<Period.Dated?> =
        statistics.lastHeld(workspace, filter).flatMapLatest { period ->
            if (period == null) return@flatMapLatest flowOf(null)
            combine(
                statistics.accounts(workspace, period, filter),
                statistics.balance(workspace, period, filter),
            ) { accounts, balance -> period.takeIf { accounts != null && balance != null } }
        }
}

private val LINGER = 5.seconds
