package com.github.melancholic.fintrace.core.data

import com.github.melancholic.fintrace.core.data.db.LocalDatabase
import com.github.melancholic.fintrace.core.domain.Stopped
import com.github.melancholic.fintrace.core.domain.Sync
import com.github.melancholic.fintrace.core.domain.SyncState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.concurrent.Volatile
import kotlin.time.Clock
import kotlin.time.Duration.Companion.seconds

private data class Counts(
    val waiting: Int = 0,
    val refused: Int = 0,
)

private fun LocalDatabase.counts() = Counts(
    waiting = queuedWriteQueries.waiting().executeAsOne().toInt(),
    refused = queuedWriteQueries.refused().executeAsOne().toInt(),
)

// A pass that got as far as pulling was signed in and let through.
private fun Stopped.disproved() = this == Stopped.SignInNeeded || this == Stopped.AnotherUser || this is Stopped.NoAccess

internal class LocalSync(
    private val pull: CorePull,
    private val store: LocalStore,
    private val scope: CoroutineScope,
    private val time: Clock = Clock.System,
    private val prefetch: suspend () -> Unit = {},
    private val background: BackgroundWork = BackgroundWork {},
) : Sync {
    private val current = MutableStateFlow(SyncState())
    override val state = current.asStateFlow()

    // Replay and pull never run at once (contracts 3.7).
    private val lock = Mutex()

    // Whether a screen has asked since the last pass it was given. A background replay never does.
    private val screenAsked = MutableStateFlow(false)

    // Of the last pass for a screen. Outside the pass: neither its end nor the next one waits for it.
    @Volatile
    var prefetching: Job? = null
        private set

    // Conflated: what is asked for during a pass makes one more.
    private val requests = Channel<Unit>(Channel.CONFLATED)

    // Whose outcome the state holds.
    private val owner = MutableStateFlow<String?>(null)

    private val passes = MutableStateFlow(0)

    // Nothing may escape these: a crash on Android, and a sync that never runs again.
    init {
        scope.launch {
            for (request in requests) guarded("request") { pass(screenAsked.getAndUpdate { false }) }
        }
        scope.launch {
            guarded("sign-in") { store.users.filterNotNull().collect(::adopt) }
        }
        scope.launch {
            while (true) {
                val seen = passes.value
                guarded("count") {
                    store.watch(Counts()) { counts() }.collect { counts ->
                        current.update { it.copy(waiting = counts.waiting, refused = counts.refused) }
                    }
                }
                // Watched again after the next pass.
                passes.first { it != seen }
            }
        }
    }

    private suspend fun <T> guarded(stage: String, block: suspend () -> T): T? = try {
        block()
    } catch (e: CancellationException) {
        currentCoroutineContext().ensureActive()
        null
    } catch (e: Exception) {
        logFailure(stage, e)
        null
    }

    private fun adopt(user: String) {
        if (owner.getAndUpdate { user } != user) current.update { it.copy(stopped = null, lastPassAt = null) }
    }

    override fun request() {
        screenAsked.value = true
        requests.trySend(Unit)
    }

    override suspend fun run(): SyncState = pass(forScreen = false)

    private suspend fun pass(forScreen: Boolean): SyncState = lock.withLock {
        prefetching?.cancel()
        var finished = false
        val user = store.user()
        user?.let(::adopt)
        current.update { it.copy(activity = SyncState.Activity.PULLING) }
        try {
            val stopped = pull.pass({ activity -> current.update { it.copy(activity = activity) } }) { progress ->
                current.update { it.copy(pulled = progress, stopped = it.stopped?.takeUnless(Stopped::disproved)) }
            }
            // Read here too: what is returned must not lag behind the watch.
            val counts = guarded("count") { store.current()?.read { counts() } ?: Counts() }
            store.userNow()?.let(::adopt)
            finished = stopped == null && store.userNow() == user
            current.update {
                // A pass that another user signed in during says nothing about theirs.
                val theirs = store.userNow().let { now -> now != null && now != user }
                it.copy(
                    waiting = counts?.waiting ?: it.waiting,
                    refused = counts?.refused ?: it.refused,
                    stopped = if (theirs) it.stopped else stopped,
                    lastPassAt = if (stopped == null && !theirs) time.now() else it.lastPassAt,
                )
            }
        } finally {
            // Whoever cancelled it, the pass is still wanted.
            if (!currentCoroutineContext().isActive) requests.trySend(Unit)
            passes.update { it + 1 }
            current.update { it.copy(activity = SyncState.Activity.IDLE, pulled = null) }
        }
        current.value.also {
            again(it, forScreen)
            // In the sync's own scope, for no screen waits for it.
            if (forScreen && finished) prefetching = scope.launch { guarded("statistics") { prefetch() } }
        }
    }

    private var waitingForClock: Job? = null

    private suspend fun again(state: SyncState, forScreen: Boolean) {
        waitingForClock?.cancel()
        val until = (state.stopped as? Stopped.Until)?.time
        if (until != null) {
            waitingForClock = scope.launch {
                // Core's `Date` is cut to the second.
                delay(until - time.now() + 1.seconds)
                if (forScreen) request() else requests.trySend(Unit)
            }
        }
        if (state.isWorthRetrying) guarded("background") { background.ask(newWrite = false) }
    }
}
