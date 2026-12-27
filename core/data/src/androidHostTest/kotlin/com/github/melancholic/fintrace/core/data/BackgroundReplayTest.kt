package com.github.melancholic.fintrace.core.data

import com.github.melancholic.fintrace.core.domain.AccountId
import com.github.melancholic.fintrace.core.domain.Amount
import com.github.melancholic.fintrace.core.domain.AnchorId
import com.github.melancholic.fintrace.core.domain.OccurredAt
import com.github.melancholic.fintrace.core.domain.OperationId
import com.github.melancholic.fintrace.core.domain.Stopped
import com.github.melancholic.fintrace.core.domain.SyncState
import com.github.melancholic.fintrace.core.domain.WorkspaceId
import com.github.melancholic.fintrace.core.domain.Write
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.io.IOException
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

class BackgroundReplayTest {
    private val phone = Phone()
    private var asked = 0
    private val sync = LocalSync(phone.pull, phone.store, phone.scope, phone.time) { asked++ }
    private val replay = BackgroundReplay(phone.store, sync)
    private val outbox = LocalOutbox(phone.store, phone.time) { asked += 100 }

    @AfterTest
    fun close() = phone.close()

    private fun submit() = runBlocking {
        phone.pass()
        phone.core.requests.clear()
        outbox.submit(WorkspaceId("w1"), Write.CancelOperation(OperationId("o1")))
    }

    @Test
    fun `with nothing to send it asks Core for nothing`() = runBlocking {
        assertFalse(replay.run())

        assertEquals(emptyList(), phone.core.paths)
    }

    @Test
    fun `it sends the queue and is done`() = runBlocking {
        submit()
        assertEquals(100, asked)

        assertFalse(replay.run())

        assertEquals(1, phone.core.sent.size)
        assertEquals(100, asked)
    }

    @Test
    fun `it is asked for again while waiting helps, and not when the user has to act`() = runBlocking {
        submit()
        asked = 0
        phone.core.onWrite = { _, _ -> throw IOException("no network") }
        assertTrue(replay.run())
        assertEquals(1, asked)

        phone.core.onWrite = { _, _ -> respond("", HttpStatusCode.Unauthorized) }
        assertFalse(replay.run())
        assertEquals(1, asked)
    }

    @Test
    fun `a balance ahead of Core's clock is sent once its time has come`() = runBlocking {
        phone.pass()
        phone.core.date = "Wed, 03 Feb 2027 06:59:59 GMT"
        phone.database {
            val write = Write.RecordBalance(
                AnchorId("b9"),
                AccountId("card"),
                Amount(1),
                OccurredAt.parse(MOMENT),
            ).stored()
            queuedWriteQueries.append("w1", write.type, write.entityId, 1, write.payload, 0)
        }
        assertEquals(Stopped.Until(phone.now + 1.seconds), sync.run().stopped)
        phone.now += 2.seconds
        phone.core.date = "Wed, 03 Feb 2027 07:00:01 GMT"

        withTimeout(10_000) { sync.state.first { it.waiting == 0 && it.stopped == null } }

        assertEquals(1, phone.core.sent.size)
        assertNull(sync.state.value.stopped)
    }

    @Test
    fun `it tries again after a copy that could not be opened`() = runBlocking {
        submit()
        phone.files.broken = true
        val fresh = LocalStore(phone.files, phone.session, phone.scope)

        assertTrue(BackgroundReplay(fresh, sync).run())
    }

    @Test
    fun `what only the user can settle is not tried again`() {
        val waiting = SyncState(waiting = 1)
        val now = phone.now
        listOf(null, Stopped.Offline, Stopped.Unavailable(500), Stopped.Until(now), Stopped.Failed).forEach {
            assertTrue(waiting.copy(stopped = it).isWorthRetrying, "$it")
            assertFalse(SyncState(stopped = it).isWorthRetrying, "$it")
        }
        listOf(
            Stopped.SignInNeeded,
            Stopped.AnotherUser,
            Stopped.NoAccess(403),
            Stopped.ClockAhead(6.seconds),
            Stopped.AppOutdated,
            Stopped.CoreOutdated,
        ).forEach { assertFalse(waiting.copy(stopped = it).isWorthRetrying, "$it") }
    }

    @Test
    fun `a pass says that it is sending`() = runBlocking {
        submit()
        val answer = CompletableDeferred<Unit>()
        phone.core.onWrite = { _, _ ->
            answer.await()
            null
        }

        sync.request()

        withTimeout(5_000) { sync.state.first { it.activity == SyncState.Activity.SENDING } }
        answer.complete(Unit)
        withTimeout(5_000) { sync.state.first { it.activity == SyncState.Activity.IDLE && it.lastPassAt != null } }
        Unit
    }
}
