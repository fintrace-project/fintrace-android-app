package com.github.melancholic.fintrace.core.data

import com.github.melancholic.fintrace.core.api.contract.Granularity
import com.github.melancholic.fintrace.core.domain.SessionState
import com.github.melancholic.fintrace.core.domain.Stopped
import com.github.melancholic.fintrace.core.domain.SyncState
import com.github.melancholic.fintrace.core.domain.WorkspaceId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlinx.io.IOException
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant

private val MONTH = Span.Days(LocalDate(2027, 2, 1), LocalDate(2027, 2, 28))

class StatisticsPrefetchTest {
    private val phone = Phone()
    private val sync = LocalSync(phone.pull, phone.store, phone.scope, phone.time, phone.fetch::prefetch)

    // Cash flow requests wait for it, and count those given up.
    private var gate: CompletableDeferred<Unit>? = null
    private val given = AtomicInteger()
    private var cashFlowStatus: Int? = null

    @BeforeTest
    fun core() {
        phone.core.instead = { _, request ->
            val path = request.url.encodedPath
            // The pull asks for balances itself: the fake Core answers those.
            if ("/statistics/" !in path || "/balances/currencies" in path || "/balances/accounts" in path) {
                null
            } else {
                if (path.endsWith("/cashflow")) {
                    try {
                        gate?.await()
                    } catch (e: CancellationException) {
                        given.incrementAndGet()
                        throw e
                    }
                }
                with(phone.core) {
                    val status = cashFlowStatus?.takeIf { path.endsWith("/cashflow") }
                    if (status == null) answered(statisticsBody(request)) else refusal(status, "")
                }
            }
        }
        open("w1")
    }

    @AfterTest
    fun close() = phone.close()

    private fun open(workspace: String) = runBlocking { phone.ledger.open(WorkspaceId(workspace)) }

    // A pass a screen asked for, to the end of what it prefetches.
    private fun screenPass() = runBlocking {
        phone.core.requests.clear()
        val before = sync.prefetching
        sync.request()
        withTimeout(5_000) {
            while (sync.prefetching === before) delay(5)
            sync.prefetching!!.join()
        }
    }

    // Those the pull does not make itself.
    private fun asked() = phone.core.paths.filter { "/statistics/" in it && "balances/currencies" !in it }

    private fun held(workspace: String = "w1") = phone.database { heldStatistics(workspace) }.map { it.request }

    private suspend fun cashFlowsAsked(count: Int) = withTimeout(5_000) {
        while (phone.core.paths.count { it.endsWith("/cashflow") } < count) delay(5)
    }

    @Test
    fun `after a pull this month of the open workspace is fetched`() {
        screenPass()

        assertEquals(
            setOf(
                Endpoint.CASH_FLOW to MONTH,
                Endpoint.CASH_FLOW to Span.Months(YearMonth(2027, 2)),
                Endpoint.SERIES to MONTH,
                Endpoint.CATEGORIES to MONTH,
                Endpoint.ACCOUNTS to MONTH,
                Endpoint.WEEKDAYS to MONTH,
            ),
            held().map { it.endpoint to it.span }.toSet(),
        )
        // For the feed's headings.
        assertTrue(held().any { it.granularity == Granularity.DAY && it.endpoint == Endpoint.CASH_FLOW })
        assertTrue(held().all { it.accounts.isEmpty() })
    }

    @Test
    fun `a pull that found nothing new costs no request`() {
        screenPass()

        screenPass()

        assertEquals(emptyList(), asked())
    }

    @Test
    fun `the first pass of a new day brings the new day's`() {
        screenPass()

        phone.now = Instant.parse("2027-02-04T07:00:00Z")
        phone.clock.today.value = LocalDate(2027, 2, 4)
        screenPass()

        // And the pull's own balances of the day.
        assertEquals(8, asked().size)
    }

    @Test
    fun `only the open workspace is fetched`() {
        phone.core.workspaces += FakeWorkspace("w2")
        open("w2")

        screenPass()

        assertEquals(emptyList(), held("w1"))
        assertEquals(7, held("w2").size)
    }

    @Test
    fun `a workspace not pulled yet asks for nothing`() {
        phone.core.workspace().status = "IMPORTING"

        screenPass()

        assertEquals(emptyList(), asked())
    }

    @Test
    fun `a pass nobody on screen asked for fetches nothing`() = runBlocking {
        assertNull(sync.run().stopped)

        assertNull(sync.prefetching)
    }

    @Test
    fun `nor does the pass that follows one given up in the background`() = runBlocking {
        val answer = CompletableDeferred<Unit>()
        val answering = phone.core.instead
        phone.core.instead = { _, _ ->
            answer.await()
            null
        }
        val run = launch(Dispatchers.Default) { sync.run() }
        sync.state.first { it.activity != SyncState.Activity.IDLE }
        phone.core.instead = answering

        run.cancelAndJoin()

        withTimeout(5_000) { sync.state.first { it.lastPassAt != null } }
        assertNull(sync.prefetching)
    }

    @Test
    fun `a stopped pass fetches nothing`() = runBlocking {
        phone.core.instead = { _, _ -> throw IOException("no network") }

        sync.request()
        withTimeout(5_000) { sync.state.first { it.stopped == Stopped.Offline } }
        // The next pass holds the lock only once this one has let it go.
        sync.run()

        assertNull(sync.prefetching)
    }

    @Test
    fun `it holds up neither the pass nor the status, and its failure is not the pass's`() = runBlocking {
        val waiting = CompletableDeferred<Unit>()
        gate = waiting
        cashFlowStatus = 500

        sync.request()
        withTimeout(5_000) { sync.state.first { it.lastPassAt != null && it.activity == SyncState.Activity.IDLE } }
        cashFlowsAsked(2)
        waiting.complete(Unit)
        withTimeout(5_000) { sync.prefetching!!.join() }

        assertNull(sync.state.value.stopped)
    }

    // Leaves a prefetch waiting on its two cash flows, then does `change` and waits for it to end.
    private fun givenUp(change: suspend () -> Unit) = runBlocking {
        gate = CompletableDeferred()
        sync.request()
        cashFlowsAsked(2)
        val job = assertNotNull(sync.prefetching)

        change()

        withTimeout(5_000) {
            job.join()
            while (given.get() < 2) delay(5)
        }
    }

    @Test
    fun `a new pass leaves no request of the old one running`() = givenUp { sync.run() }

    @Test
    fun `opening another workspace gives it up`() {
        phone.core.workspaces += FakeWorkspace("w2")

        givenUp { phone.ledger.open(WorkspaceId("w2")) }
    }

    @Test
    fun `signing out gives it up`() = givenUp { phone.session.state.value = SessionState.SignedOut }
}
