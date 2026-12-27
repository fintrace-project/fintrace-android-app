package com.github.melancholic.fintrace.core.data

import com.github.melancholic.fintrace.core.data.db.Queued_write
import com.github.melancholic.fintrace.core.domain.SessionState
import com.github.melancholic.fintrace.core.domain.Stopped
import com.github.melancholic.fintrace.core.domain.SyncState
import com.github.melancholic.fintrace.core.domain.WorkspaceId
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.io.IOException
import java.sql.DriverManager
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.time.Clock
import kotlin.time.Instant

class LocalSyncTest {
    private val phone = Phone()
    private var now = Instant.parse("2027-02-03T07:00:00Z")
    private val time = object : Clock {
        override fun now() = now
    }
    private val sync by lazy { LocalSync(phone.pull, phone.store, phone.scope, time) }

    @AfterTest
    fun close() = phone.close()

    private suspend fun await(matches: (SyncState) -> Boolean) = withTimeout(5_000) { sync.state.first(matches) }

    @Test
    fun `a finished pass is dated, a stopped one says why and keeps the date`() = runBlocking {
        assertEquals(SyncState(lastPassAt = now), sync.run())
        val finished = now

        now = Instant.parse("2027-02-03T08:00:00Z")
        phone.core.instead = { _, _ -> throw IOException("no network") }

        assertEquals(SyncState(stopped = Stopped.Offline, lastPassAt = finished), sync.run())

        phone.core.instead = null
        assertNull(sync.run().stopped)
    }

    @Test
    fun `a requested pass runs by itself and shows that it is pulling`() = runBlocking {
        val answer = CompletableDeferred<Unit>()
        phone.core.instead = { _, _ ->
            answer.await()
            null
        }

        sync.request()

        await { it.activity == SyncState.Activity.PULLING }
        answer.complete(Unit)
        await { it.activity == SyncState.Activity.IDLE && it.lastPassAt != null }
        Unit
    }

    @Test
    fun `a pass says how far it is, and nothing once it is over`() = runBlocking {
        val answer = CompletableDeferred<Unit>()
        phone.core.instead = { _, request ->
            if (request.url.encodedPath.endsWith("/feed")) answer.await()
            null
        }

        sync.request()

        await { it.pulled == SyncState.Progress(0, 1, WorkspaceId("w1")) }
        answer.complete(Unit)
        assertNull(await { it.activity == SyncState.Activity.IDLE }.pulled)
    }

    @Test
    fun `a pass that fails or is cancelled says nothing of how far it got`() = runBlocking {
        phone.core.instead = { _, request ->
            if (request.url.encodedPath.endsWith("/feed")) throw IOException("no network")
            null
        }
        assertNull(sync.run().pulled)

        val asked = CompletableDeferred<Unit>()
        phone.core.instead = { _, request ->
            if (request.url.encodedPath.endsWith("/feed")) {
                asked.complete(Unit)
                awaitCancellation()
            }
            null
        }
        val pass = launch(Dispatchers.Default) { sync.run() }
        asked.await()
        phone.core.instead = { _, _ -> throw IOException("no network") }
        pass.cancelAndJoin()

        assertNull(await { it.activity == SyncState.Activity.IDLE }.pulled)
    }

    // The state once a pass says how far it is, held there by its feed.
    private suspend fun midPull(): SyncState {
        val answer = CompletableDeferred<Unit>()
        phone.core.instead = { _, request ->
            if (request.url.encodedPath.endsWith("/feed")) answer.await()
            null
        }
        sync.request()
        return await { it.pulled != null }.also { answer.complete(Unit) }
    }

    @Test
    fun `a sign-in renewed is no longer asked for while the pull runs`() = runBlocking {
        phone.tokens.token = null
        assertEquals(Stopped.SignInNeeded, sync.run().stopped)
        phone.tokens.token = "token-3"

        assertNull(midPull().stopped)
    }

    @Test
    fun `nor after a sign-out during a pull and a sign-in of the same user`() = runBlocking {
        phone.core.instead = { _, request ->
            if (request.url.encodedPath.endsWith("/feed")) {
                phone.store.erase()
                phone.session.state.value = SessionState.SignedOut
            }
            null
        }
        sync.run()
        phone.session.state.value = signedIn(USER)

        assertNull(midPull().stopped)
    }

    @Test
    fun `what the pull running cannot have settled is still said during it`() = runBlocking {
        phone.core.workspaces += FakeWorkspace("w2", status = "FROZEN")
        assertEquals(Stopped.AppOutdated, sync.run().stopped)
        phone.core.workspace().version++

        assertEquals(Stopped.AppOutdated, midPull().stopped)
    }

    @Test
    fun `a cancelled pass is run again`() = runBlocking {
        val asked = CompletableDeferred<Unit>()
        phone.core.instead = { _, _ ->
            asked.complete(Unit)
            awaitCancellation()
        }
        val pass = launch(Dispatchers.Default) { sync.run() }
        asked.await()
        phone.core.instead = null

        pass.cancelAndJoin()

        await { it.activity == SyncState.Activity.IDLE && it.lastPassAt != null }
        Unit
    }

    @Test
    fun `two passes never run together`() = runBlocking {
        phone.core.instead = { _, _ ->
            delay(20)
            null
        }

        val first = async(Dispatchers.Default) { sync.run() }
        val second = async(Dispatchers.Default) { sync.run() }
        first.await()
        second.await()

        val paths = phone.core.paths
        // The later pass finds nothing changed: two requests after the whole of the earlier one.
        assertEquals(listOf("users/current", "workspaces"), paths.takeLast(2))
        assertEquals(2, paths.count { it == "users/current" })
        assertEquals(1, paths.count { it.endsWith("/feed") })
    }

    private val uncaught = CopyOnWriteArrayList<Throwable>()

    // As the app's: what escapes here would crash it.
    private val guarded = CoroutineScope(
        SupervisorJob() + Dispatchers.Default + CoroutineExceptionHandler { _, e -> uncaught += e },
    )

    private fun queueOne(seq: Long = 1) = phone.database {
        queuedWriteQueries.insertRow(Queued_write(seq, "w1", "operation.create", "o$seq", 1, "{}", 0, "WAITING", null))
    }

    private fun sql(statement: String) = DriverManager.getConnection("jdbc:sqlite:${phone.files.file(USER).path}")
        .use { connection -> connection.createStatement().use { it.execute(statement) } }

    @Test
    fun `a file that cannot be opened stops the pass and nothing else`() = runBlocking {
        phone.files.broken = true
        val sync = LocalSync(phone.pull, phone.store, guarded, time)

        assertEquals(Stopped.Failed, sync.run().stopped)
        sync.request()
        delay(200)
        assertEquals(emptyList(), uncaught.toList())

        phone.files.broken = false
        sync.request()

        withTimeout(5_000) { sync.state.first { it.lastPassAt != null } }
        queueOne()
        withTimeout(5_000) { sync.state.first { it.waiting == 1 } }
        guarded.cancel()
    }

    @Test
    fun `counts that cannot be read stay as they were`() = runBlocking {
        val sync = LocalSync(phone.pull, phone.store, guarded, time)
        sync.run()
        queueOne()
        withTimeout(5_000) { sync.state.first { it.waiting == 1 } }
        sql("ALTER TABLE queued_write RENAME TO hidden")

        assertEquals(1, sync.run().waiting)

        assertEquals(emptyList(), uncaught.toList())
        guarded.cancel()
    }

    @Test
    fun `another user starts without the previous one's outcome`() = runBlocking {
        phone.core.instead = { _, _ -> throw IOException("no network") }
        sync.run()
        phone.core.instead = null
        sync.run()
        phone.core.instead = { _, _ -> throw IOException("no network") }
        sync.run()

        phone.session.state.value = signedIn("u2")

        await { it.stopped == null && it.lastPassAt == null }
        Unit
    }

    @Test
    fun `a pass another user signed in during leaves them nothing`() = runBlocking {
        sync.run()
        phone.core.instead = { _, _ ->
            phone.session.state.value = signedIn("u2")
            null
        }

        val state = sync.run()

        assertNull(state.stopped)
        assertNull(state.lastPassAt)
    }

    @Test
    fun `the queue is counted as it changes`() = runBlocking {
        phone.database {
            listOf("WAITING", "ATTEMPTED", "REFUSED", "LANDED").forEachIndexed { index, state ->
                queuedWriteQueries.insertRow(
                    Queued_write(index + 1L, "w1", "operation.create", "o$index", 1, "{}", 0, state, null),
                )
            }
        }

        val state = await { it.waiting > 0 }

        assertEquals(2 to 1, state.waiting to state.refused)
    }
}
