package com.github.melancholic.fintrace.core.data

import com.github.melancholic.fintrace.core.domain.Stopped
import com.github.melancholic.fintrace.core.domain.Sync
import com.github.melancholic.fintrace.core.domain.SyncState
import kotlinx.coroutines.CancellationException

// Has the platform run a BackgroundReplay once there is a network, the app open or not.
internal fun interface BackgroundWork {
    // A new write does not wait out the pauses earlier failures have earned.
    fun ask(newWrite: Boolean)
}

internal class BackgroundReplay(
    private val store: LocalStore,
    private val sync: Sync,
) {
    // Whether to try again later.
    suspend fun run(): Boolean = try {
        store.user()
        val waiting = store.current()?.read { queuedWriteQueries.waiting().executeAsOne() } ?: 0
        waiting > 0 && sync.run().isWorthRetrying
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        logFailure("background", e)
        true
    }
}

internal val SyncState.isWorthRetrying: Boolean
    get() = waiting > 0 && when (stopped) {
        null, Stopped.Offline, is Stopped.Unavailable, is Stopped.Until, Stopped.Failed -> true

        // The user has to do something first.
        Stopped.SignInNeeded, Stopped.AnotherUser, is Stopped.NoAccess, is Stopped.ClockAhead,
        Stopped.AppOutdated, Stopped.CoreOutdated,
        -> false
    }
