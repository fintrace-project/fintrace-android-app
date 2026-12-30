package com.github.melancholic.fintrace.feature.statistics

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.melancholic.fintrace.core.domain.CategoryId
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
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

private data class AskedCategories(
    val of: Asked,
    val kind: Kind,
)

class CategoryStatisticsViewModel(
    private val statistics: Statistics,
    private val ledger: Ledger,
    private val sync: Sync,
    private val clock: PhoneClock,
    private val saved: SavedStateHandle,
) : ViewModel() {
    private val kind = saved.getStateFlow(KIND, Kind.EXPENSE.name)
    private val level = saved.getStateFlow<String?>(LEVEL, null)
    private val requests = PageRequests(ledger, sync)

    @OptIn(ExperimentalCoroutinesApi::class)
    val state: StateFlow<CategoryStatisticsState?> =
        combine(requests.picks, kind) { pick, kind -> AskedCategories(pick.asked(), Kind.valueOf(kind)) }
            .distinctUntilChanged()
            .flatMapLatest(::page)
            .whileShown(viewModelScope)

    fun show(pick: StatisticsPick?) = requests.show(pick)

    fun choose(kind: Kind) {
        saved[LEVEL] = null
        saved[KIND] = kind.name
    }

    fun open(category: CategoryId) {
        saved[LEVEL] = category.value
    }

    fun up() {
        saved[LEVEL] = state.value?.level?.parentId?.value
    }

    fun refresh() = requests.refresh()

    private fun page(asked: AskedCategories): Flow<CategoryStatisticsState> = requests.page(
        asked.of.workspace,
        ask = {
            val charts = setOf(Chart.Categories(asked.of.period, asked.kind))
            statistics.refresh(asked.of.workspace, asked.of.filter, charts)
        },
    ) { stopped -> content(asked, stopped) }

    // The period to read instead: the latest one the phone holds, where these categories are held for it too.
    @OptIn(ExperimentalCoroutinesApi::class)
    private fun heldElsewhere(asked: AskedCategories): Flow<Period.Dated?> = statistics
        .lastHeld(asked.of.workspace, asked.of.filter)
        .flatMapLatest { held ->
            if (held == null) return@flatMapLatest flowOf(null)
            statistics.categories(asked.of.workspace, held, asked.kind, asked.of.filter)
                .map { answer -> held.takeIf { answer != null } }
        }

    private fun content(asked: AskedCategories, stopped: Flow<Stopped?>): Flow<CategoryStatisticsState> {
        val (workspace, period, filter, today) = asked.of
        return combine(
            requests.picks.filter { it.asked() == asked.of },
            combine(statistics.categories(workspace, period, asked.kind, filter), heldElsewhere(asked), ::Pair),
            combine(ledger.categories(workspace), level, ::Pair),
            combine(ledger.accounts(workspace), sync.state, ledger.opened(workspace), everyMinute()) { all, sync, open, _ ->
                Triple(all, sync, open)
            },
            combine(requests.refreshing, stopped, ::Pair),
        ) { pick, (answer, elsewhere), (tree, level), (accounts, sync, open), (refreshing, why) ->
            val category = openCategory(level?.let(::CategoryId), tree)
            CategoryStatisticsState(
                pick = pick,
                kind = asked.kind,
                level = category,
                figures = answer?.let { levelFigures(it.value, tree, category?.id) },
                withoutRate = answer?.value?.withoutRate.orEmpty(),
                age = ageOf(listOfNotNull(answer?.at), sync, open?.pulledAt, today, clock),
                withoutPending = pick.withoutPending(accounts),
                refreshing = refreshing,
                stopped = why,
                instead = insteadOf(pick, accounts, answer != null, elsewhere, why, open.firstPullStage(sync)),
            )
        }
    }
}

private const val KIND = "categoryStatisticsKind"
private const val LEVEL = "categoryStatisticsLevel"
