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
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

class AccountStatisticsViewModel(
    private val statistics: Statistics,
    private val ledger: Ledger,
    private val sync: Sync,
    private val clock: PhoneClock,
) : ViewModel() {
    private val requests = PageRequests(ledger, sync)

    @OptIn(ExperimentalCoroutinesApi::class)
    val state: StateFlow<AccountStatisticsState?> = requests.picks
        .map { it.asked() }
        .distinctUntilChanged()
        .flatMapLatest(::page)
        .whileShown(viewModelScope)

    fun show(pick: StatisticsPick?) = requests.show(pick)

    fun refresh() = requests.refresh()

    private fun page(asked: Asked): Flow<AccountStatisticsState> {
        val charts = setOf(Chart.Accounts(asked.period), Chart.Balance(asked.period))
        return requests.page(asked.workspace, ask = { statistics.refresh(asked.workspace, asked.filter, charts) }) { stopped ->
            content(asked, stopped)
        }
    }

    private fun content(asked: Asked, stopped: Flow<Stopped?>): Flow<AccountStatisticsState> {
        val (workspace, period, filter, today) = asked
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
            requests.picks.filter { it.asked() == asked },
            answers,
            ledger.accounts(workspace),
            combine(sync.state, ledger.opened(workspace), everyMinute()) { sync, open, _ -> sync to open },
            combine(requests.refreshing, stopped, ::Pair),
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
                age = ageOf(listOfNotNull(held.accounts?.at, held.balance?.at), sync, open?.pulledAt, today, clock),
                withoutPending = pick.withoutPending(accounts),
                refreshing = refreshing,
                stopped = why,
                instead = instead,
                noEntries = noEntriesOf(period, held.cashFlow, held.allTime, alone = held.noMoney, pulledAt = open?.pulledAt)
                    ?.takeIf { it.alone },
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
