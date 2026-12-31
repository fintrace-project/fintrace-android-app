package com.github.melancholic.fintrace.core.domain

import kotlinx.coroutines.flow.StateFlow
import kotlin.time.Duration
import kotlin.time.Instant

interface Sync {
    val state: StateFlow<SyncState>
    fun request() // start, a new write, pull to refresh, back online
    suspend fun run(): SyncState // one whole pass, for WorkManager
}

data class SyncState(
    val activity: Activity = Activity.IDLE,
    val waiting: Int = 0, // writes made here and not in Core yet, the queue of every workspace
    val refused: Int = 0,
    val stopped: Stopped? = null, // why the last pass did not finish; null when it did
    val lastPassAt: Instant? = null,
    val pulled: Progress? = null, // while PULLING, once the workspace list has said what needs work
) {
    enum class Activity { IDLE, SENDING, PULLING }

    // Of the workspaces this pass asks Core for, not of all there are.
    data class Progress(
        val done: Int,
        val of: Int,
        val pulling: WorkspaceId? = null,
    )
}

sealed interface Stopped {
    // No network, or no answer in time.
    data object Offline : Stopped

    // A 5xx, a 429, a page that is not Core's.
    data class Unavailable(
        val status: Int
    ) : Stopped

    data object SignInNeeded : Stopped

    // A 403: a role, or the edge.
    data class NoAccess(
        val status: Int
    ) : Stopped

    // More than five minutes: set the clock.
    data class ClockAhead(
        val by: Duration
    ) : Stopped

    // Ahead by less: the next write waits for Core's clock.
    data class Until(
        val time: Instant
    ) : Stopped

    // The token is not of this file's owner.
    data object AnotherUser : Stopped

    // A queued write or an answer this version cannot read.
    data object AppOutdated : Stopped

    // A create answered with an id not the phone's, or an endpoint the server does not have.
    data object CoreOutdated : Stopped

    // Anything unexpected on the phone itself: while saving, or before a request left.
    data object Failed : Stopped
}
