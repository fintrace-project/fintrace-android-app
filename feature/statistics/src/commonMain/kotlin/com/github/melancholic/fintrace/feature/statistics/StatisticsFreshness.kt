package com.github.melancholic.fintrace.feature.statistics

import com.github.melancholic.fintrace.core.domain.Ledger
import com.github.melancholic.fintrace.core.domain.Period
import com.github.melancholic.fintrace.core.domain.PhoneClock
import com.github.melancholic.fintrace.core.domain.StatisticsFilter
import com.github.melancholic.fintrace.core.domain.Stopped
import com.github.melancholic.fintrace.core.domain.Sync
import com.github.melancholic.fintrace.core.domain.SyncState
import com.github.melancholic.fintrace.core.domain.Workspace
import com.github.melancholic.fintrace.core.domain.WorkspaceId
import com.github.melancholic.fintrace.core.ui.FirstPull
import com.github.melancholic.fintrace.core.ui.firstPull
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate
import kotlinx.datetime.asTimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Duration.Companion.microseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

// How every statistics page keeps its answers current and tells how old they are.

internal fun Ledger.opened(workspace: WorkspaceId): Flow<Workspace?> = openWorkspace()
    .map { open -> open?.takeIf { it.id == workspace } }

internal fun Ledger.pulledAt(workspace: WorkspaceId): Flow<Instant?> = opened(workspace)
    .map { it?.pulledAt }
    .distinctUntilChanged()

internal fun Workspace?.firstPullStage(sync: SyncState): FirstPull? =
    this?.takeIf { it.pulledAt == null }?.let { firstPull(it.status, sync) }

// What the answers depend on: another of these is another set of requests.
internal data class Asked(
    val workspace: WorkspaceId,
    val period: Period,
    val filter: StatisticsFilter,
    val today: LocalDate,
)

internal fun StatisticsPick.asked() = Asked(workspace, period, filter, today)

// What one page was last shown, and the requests it makes for that.
internal class PageRequests(
    private val ledger: Ledger,
    private val sync: Sync
) {
    private val shown = MutableStateFlow<StatisticsPick?>(null)
    private val pulls = MutableStateFlow(0)
    private val spinning = MutableStateFlow(false)

    val picks: Flow<StatisticsPick> = shown.filterNotNull()
    val refreshing: Flow<Boolean> = spinning

    fun show(pick: StatisticsPick?) {
        shown.value = pick ?: return
    }

    fun refresh() {
        sync.request()
        spinning.value = true
        pulls.update { it + 1 }
    }

    // [content] gets why the last refresh left something out; null too until the first has ended.
    fun <T> page(
        workspace: WorkspaceId,
        ask: suspend () -> Stopped?,
        content: (stopped: Flow<Stopped?>) -> Flow<T>,
    ): Flow<T> = channelFlow {
        val stopped = MutableStateFlow<Stopped?>(null)
        launch {
            keepFetched(ledger.pulledAt(workspace), pulls, sync, ask) { why ->
                stopped.value = why
                spinning.value = false
            }
        }
        content(stopped).collect { send(it) }
    }
}

// Requests run only while this is collected, so leaving the page cancels them and opening it makes them again.
internal fun <T> Flow<T>.whileShown(scope: CoroutineScope): StateFlow<T?> =
    stateIn(scope, SharingStarted.WhileSubscribed(LINGER.inWholeMilliseconds), null)

private val LINGER = 5.seconds

// Asks on opening, after each pull and each of [byHand]; never returns.
private suspend fun keepFetched(
    pulledAt: Flow<Instant?>,
    byHand: Flow<Int>,
    sync: Sync,
    ask: suspend () -> Stopped?,
    ended: (Stopped?) -> Unit,
) = combine(pulledAt, byHand, ::Pair).distinctUntilChanged().collectLatest {
    do {
        // Taken before asking: a pass may end while Core is being asked.
        val passed = sync.state.value.lastPassAt
        val why = ask()
        ended(why)
        // A pass since means Core is reached again, also one that found nothing new.
        if (why != null) sync.state.first { it.lastPassAt != passed }
    } while (why != null)
}

// The oldest answer's, while any of them may be behind.
internal fun ageOf(
    fetched: List<Instant>,
    sync: SyncState,
    pulledAt: Instant?,
    today: LocalDate,
    clock: PhoneClock,
): Age? {
    val oldest = fetched.minOrNull() ?: return null
    val now = clock.now()
    val zone = now.offset.asTimeZone()
    val outOfStep = sync.stopped != null || sync.lastPassAt == null
    val stale = fetched.any { it.toLocalDateTime(zone).date < today || (pulledAt != null && it < pulledAt) }
    if (!outOfStep && !stale) return null
    return Age(oldest.toLocalDateTime(zone), now.epochMicros.microseconds - oldest.epochSeconds.seconds)
}

// So that "5 min ago" does not stay for an hour.
internal fun everyMinute(): Flow<Unit> = flow {
    while (true) {
        emit(Unit)
        delay(1.minutes)
    }
}
