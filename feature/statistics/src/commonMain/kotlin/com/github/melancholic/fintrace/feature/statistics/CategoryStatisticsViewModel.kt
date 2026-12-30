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

private data class AskedCategories(
    val workspace: WorkspaceId,
    val period: Period,
    val filter: StatisticsFilter,
    val today: LocalDate,
    val kind: Kind,
)

private fun StatisticsPick.asked(kind: Kind) = AskedCategories(workspace, period, filter, today, kind)

class CategoryStatisticsViewModel(
    private val statistics: Statistics,
    private val ledger: Ledger,
    private val sync: Sync,
    private val clock: PhoneClock,
    private val saved: SavedStateHandle,
) : ViewModel() {
    private val shown = MutableStateFlow<StatisticsPick?>(null)
    private val kind = saved.getStateFlow(KIND, Kind.EXPENSE.name)
    private val level = saved.getStateFlow<String?>(LEVEL, null)
    private val pulls = MutableStateFlow(0)
    private val refreshing = MutableStateFlow(false)

    // Requests run only while this is collected, as StatisticsViewModel's.
    @OptIn(ExperimentalCoroutinesApi::class)
    val state: StateFlow<CategoryStatisticsState?> =
        combine(shown.filterNotNull(), kind) { pick, kind -> pick.asked(Kind.valueOf(kind)) }
            .distinctUntilChanged()
            .flatMapLatest(::page)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(LINGER.inWholeMilliseconds), null)

    fun show(pick: StatisticsPick?) {
        shown.value = pick ?: return
    }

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

    fun refresh() {
        sync.request()
        refreshing.value = true
        pulls.update { it + 1 }
    }

    private fun page(asked: AskedCategories): Flow<CategoryStatisticsState> = channelFlow {
        // Null too until the first refresh has ended.
        val stopped = MutableStateFlow<Stopped?>(null)
        launch {
            keepFetched(
                ledger.pulledAt(asked.workspace),
                pulls,
                sync,
                ask = {
                    statistics.refresh(asked.workspace, asked.filter, setOf(Chart.Categories(asked.period, asked.kind)))
                },
                ended = { why ->
                    stopped.value = why
                    refreshing.value = false
                },
            )
        }
        content(asked, stopped).collect { send(it) }
    }

    // The period to read instead: the latest one the phone holds, where these categories are held for it too.
    @OptIn(ExperimentalCoroutinesApi::class)
    private fun heldElsewhere(asked: AskedCategories): Flow<Period.Dated?> = statistics
        .lastHeld(asked.workspace, asked.filter)
        .flatMapLatest { held ->
            if (held == null) return@flatMapLatest flowOf(null)
            statistics.categories(asked.workspace, held, asked.kind, asked.filter)
                .map { answer -> held.takeIf { answer != null } }
        }

    private fun content(asked: AskedCategories, stopped: Flow<Stopped?>): Flow<CategoryStatisticsState> = combine(
        shown.filterNotNull().filter { it.asked(asked.kind) == asked },
        combine(statistics.categories(asked.workspace, asked.period, asked.kind, asked.filter), heldElsewhere(asked), ::Pair),
        combine(ledger.categories(asked.workspace), level, ::Pair),
        combine(ledger.accounts(asked.workspace), sync.state, ledger.opened(asked.workspace), everyMinute()) { all, sync, open, _ ->
            Triple(all, sync, open)
        },
        combine(refreshing, stopped, ::Pair),
    ) { pick, (answer, elsewhere), (tree, level), (accounts, sync, workspace), (refreshing, why) ->
        val open = openCategory(level?.let(::CategoryId), tree)
        CategoryStatisticsState(
            pick = pick,
            kind = asked.kind,
            level = open,
            figures = answer?.let { levelFigures(it.value, tree, open?.id) },
            withoutRate = answer?.value?.withoutRate.orEmpty(),
            age = ageOf(listOfNotNull(answer?.at), sync, workspace?.pulledAt, asked.today, clock),
            withoutPending = accounts.any {
                (pick.filter.accounts.isEmpty() || it.id in pick.filter.accounts) && it.balance.waiting > 0
            },
            refreshing = refreshing,
            stopped = why,
            instead = insteadOf(pick, accounts, answer != null, elsewhere, why, workspace.firstPullStage(sync)),
        )
    }
}

private const val KIND = "categoryStatisticsKind"
private const val LEVEL = "categoryStatisticsLevel"
private val LINGER = 5.seconds
