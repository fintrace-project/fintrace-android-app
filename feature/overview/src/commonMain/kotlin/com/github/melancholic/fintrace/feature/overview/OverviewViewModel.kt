package com.github.melancholic.fintrace.feature.overview

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.melancholic.fintrace.core.domain.Account
import com.github.melancholic.fintrace.core.domain.FeedItem
import com.github.melancholic.fintrace.core.domain.Fetched
import com.github.melancholic.fintrace.core.domain.Ledger
import com.github.melancholic.fintrace.core.domain.Money
import com.github.melancholic.fintrace.core.domain.PhoneClock
import com.github.melancholic.fintrace.core.domain.Statistics
import com.github.melancholic.fintrace.core.domain.Sync
import com.github.melancholic.fintrace.core.domain.SyncState
import com.github.melancholic.fintrace.core.domain.Totals
import com.github.melancholic.fintrace.core.domain.Workspace
import com.github.melancholic.fintrace.core.domain.WorkspaceId
import com.github.melancholic.fintrace.core.domain.WorkspaceStatus
import com.github.melancholic.fintrace.core.ui.FirstPull
import com.github.melancholic.fintrace.core.ui.firstPull
import com.github.melancholic.fintrace.core.ui.planned
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.stateIn
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.asTimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Duration
import kotlin.time.Duration.Companion.microseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

internal const val TILES = 4
internal const val LATEST = 4

sealed interface OverviewState {
    data object Loading : OverviewState

    data class NeverPulled(
        val stage: FirstPull
    ) : OverviewState

    data class Empty(
        val workspace: WorkspaceId,
        val writable: Boolean,
        val canImport: Boolean,
    ) : OverviewState

    data class Loaded(
        val total: Total?,
        val tiles: List<Account>,
        val accounts: Int,
        val latest: List<FeedItem>,
        val today: LocalDate,
        val writable: Boolean,
        val onlyPlanned: Boolean = false, // nothing of today or before, though the feed is not empty
    ) : OverviewState
}

// Core's last answer, as it came.
data class Total(
    val converted: Money?,
    val byCurrency: List<Money>,
    val ratesAsOf: LocalDate?,
    val age: Age?, // said only while the app is out of step
    val withoutPending: Boolean,
    val withoutRate: List<String> = emptyList(),
)

data class Age(
    val at: LocalDateTime,
    val ago: Duration,
)

class OverviewViewModel(
    private val ledger: Ledger,
    private val statistics: Statistics,
    private val sync: Sync,
    private val clock: PhoneClock,
) : ViewModel() {
    @OptIn(ExperimentalCoroutinesApi::class)
    val state: StateFlow<OverviewState> = ledger.openWorkspace()
        .flatMapLatest { workspace ->
            when {
                workspace == null -> flowOf(OverviewState.Loading)
                workspace.pulledAt == null -> sync.state.map { OverviewState.NeverPulled(firstPull(workspace.status, it)) }
                else -> overview(workspace)
            }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(LINGER.inWholeMilliseconds), OverviewState.Loading)

    fun retry() = sync.request()

    private fun overview(workspace: Workspace): Flow<OverviewState> = combine(
        ledger.accounts(workspace.id),
        latest(workspace.id),
        statistics.totals(workspace.id),
        sync.state,
        combine(clock.today, everyMinute()) { today, _ -> today },
    ) { accounts, latest, totals, sync, today ->
        if (accounts.isEmpty()) {
            OverviewState.Empty(
                workspace.id,
                workspace.writable,
                canImport = workspace.status == WorkspaceStatus.NEW && workspace.firstWriteClosesImport,
            )
        } else {
            val live = accounts.filterNot { it.archived }
            val waiting = accounts.any { it.balance.waiting > 0 }
            OverviewState.Loaded(
                total = totals?.takeIf { it.value.byCurrency.isNotEmpty() }?.let { total(it, sync, today, waiting) },
                // Stable: accounts never used stay in the order of their names, after the used.
                tiles = live.sortedByDescending { it.touchedAt ?: Instant.DISTANT_PAST }.take(TILES),
                accounts = live.size,
                latest = latest.items,
                today = today,
                writable = workspace.writable,
                onlyPlanned = latest.onlyPlanned,
            )
        }
    }

    // The feed starts with what is planned: a longer one is asked for until enough of it is past today.
    @OptIn(ExperimentalCoroutinesApi::class)
    private fun latest(workspace: WorkspaceId): Flow<Latest> {
        val limit = MutableStateFlow(LATEST * 2)
        return limit.flatMapLatest { wanted ->
            ledger.feed(workspace, wanted).mapNotNull { page ->
                val past = page.items.filterNot { it.planned }
                if (past.size < LATEST && page.hasOlder) {
                    limit.value = wanted * 2
                    null
                } else {
                    Latest(past.take(LATEST), onlyPlanned = past.isEmpty() && page.items.isNotEmpty())
                }
            }
        }
    }

    private fun total(
        fetched: Fetched<Totals>,
        sync: SyncState,
        today: LocalDate,
        withoutPending: Boolean,
    ): Total {
        val now = clock.now()
        val at = fetched.at.toLocalDateTime(now.offset.asTimeZone())
        // Also before the first pass of a start, and for a figure of an earlier day however the last pass went.
        val old = sync.stopped != null || sync.lastPassAt == null || at.date < today
        return Total(
            fetched.value.converted,
            fetched.value.byCurrency,
            fetched.value.ratesAsOf,
            age = Age(at, now.epochMicros.microseconds - fetched.at.epochSeconds.seconds).takeIf { old },
            withoutPending = withoutPending,
            withoutRate = fetched.value.withoutRate,
        )
    }
}

private data class Latest(
    val items: List<FeedItem>,
    val onlyPlanned: Boolean
)

// So that "5 min ago" does not stay for an hour.
private fun everyMinute(): Flow<Unit> = flow {
    while (true) {
        emit(Unit)
        delay(1.minutes)
    }
}

private val LINGER = 5.seconds
