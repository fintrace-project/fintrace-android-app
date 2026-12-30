package com.github.melancholic.fintrace.feature.statistics

import com.github.melancholic.fintrace.core.domain.Ledger
import com.github.melancholic.fintrace.core.domain.PhoneClock
import com.github.melancholic.fintrace.core.domain.Stopped
import com.github.melancholic.fintrace.core.domain.Sync
import com.github.melancholic.fintrace.core.domain.SyncState
import com.github.melancholic.fintrace.core.domain.Workspace
import com.github.melancholic.fintrace.core.domain.WorkspaceId
import com.github.melancholic.fintrace.core.ui.FirstPull
import com.github.melancholic.fintrace.core.ui.firstPull
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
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

// Asks on opening, after each pull and each of [byHand]; never returns.
internal suspend fun keepFetched(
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
