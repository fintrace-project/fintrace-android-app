package com.github.melancholic.fintrace.feature.statistics

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.melancholic.fintrace.core.domain.Account
import com.github.melancholic.fintrace.core.domain.AccountId
import com.github.melancholic.fintrace.core.domain.Ledger
import com.github.melancholic.fintrace.core.domain.Period
import com.github.melancholic.fintrace.core.domain.PhoneClock
import com.github.melancholic.fintrace.core.domain.StatisticsFilter
import com.github.melancholic.fintrace.core.domain.WorkspaceId
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.datetime.YearMonth
import kotlinx.datetime.yearMonth
import kotlin.time.Duration.Companion.seconds

// One for all statistics pages: its owner must outlive each of them, as the Statistics tab's navigation graph does.
class StatisticsPickViewModel(
    ledger: Ledger,
    private val clock: PhoneClock,
    private val saved: SavedStateHandle,
) : ViewModel() {
    private val chosen = MutableStateFlow(saved.chosen())

    @OptIn(ExperimentalCoroutinesApi::class)
    val state: StateFlow<StatisticsPick?> = ledger.openWorkspace()
        .map { open -> open?.let { it.id to it.defaultCurrency } }
        .distinctUntilChanged()
        .flatMapLatest { open ->
            if (open == null) return@flatMapLatest flowOf(null)
            val (workspace, currency) = open
            adopt(workspace)
            combine(ledger.accounts(workspace), clock.today, chosen.filterNotNull()) { accounts, today, chosen ->
                val offered = offered(accounts, chosen.filter.accounts)
                StatisticsPick(workspace, chosen.period, chosen.filter.without(offered), today, offered, currency)
            }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(LINGER.inWholeMilliseconds), null)

    fun show(period: Period) {
        if (period is Period.Dated && period.first > clock.today.value) return
        keep(chosen.value?.copy(period = period) ?: return)
    }

    fun choose(filter: StatisticsFilter) {
        keep(chosen.value?.copy(filter = filter) ?: return)
    }

    // The running month is kept at once: it must stay the one shown after it has ended.
    private fun adopt(workspace: WorkspaceId) {
        if (chosen.value?.workspace == workspace) return
        keep(Chosen(workspace, Period.Month(clock.today.value.yearMonth), StatisticsFilter()))
    }

    private fun keep(next: Chosen) {
        saved[WORKSPACE] = next.workspace.value
        saved[PERIOD] = next.period.saved()
        saved[ACCOUNTS] = next.filter.accounts.joinToString(",") { it.value }
        saved[CURRENCY] = next.filter.currency
        chosen.value = next
    }
}

private data class Chosen(
    val workspace: WorkspaceId,
    val period: Period,
    val filter: StatisticsFilter,
)

// Core refuses an account it does not know, which one waiting to be sent is. One already picked was known then.
private fun offered(accounts: List<Account>, picked: Set<AccountId>): List<Account> =
    accounts.filter { !it.pending || it.id in picked }.sortedBy { it.archived }

// Those gone leave the filter, unless that would leave none: an empty filter is every account.
private fun StatisticsFilter.without(offered: List<Account>): StatisticsFilter {
    val here = offered.mapTo(mutableSetOf()) { it.id }
    val kept = accounts.filterTo(mutableSetOf()) { it in here }
    return if (kept.isEmpty()) this else copy(accounts = kept)
}

private fun SavedStateHandle.chosen(): Chosen? {
    val workspace = get<String>(WORKSPACE) ?: return null
    val accounts = get<String>(ACCOUNTS).orEmpty().split(',').filter { it.isNotEmpty() }.map(::AccountId)
    return Chosen(WorkspaceId(workspace), periodOf(checkNotNull(get(PERIOD))), StatisticsFilter(accounts.toSet(), get(CURRENCY)))
}

private fun Period.saved(): String = when (this) {
    is Period.Month -> month.toString()
    is Period.Year -> year.toString()
    Period.AllTime -> ALL_TIME
}

private fun periodOf(saved: String): Period = when {
    saved == ALL_TIME -> Period.AllTime
    '-' in saved -> Period.Month(YearMonth.parse(saved))
    else -> Period.Year(saved.toInt())
}

private const val WORKSPACE = "statisticsWorkspace"
private const val PERIOD = "statisticsPeriod"
private const val ACCOUNTS = "statisticsAccounts"
private const val CURRENCY = "statisticsCurrency"
private const val ALL_TIME = "all"

private val LINGER = 5.seconds
