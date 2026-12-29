package com.github.melancholic.fintrace.feature.overview

import com.github.melancholic.fintrace.core.domain.Account
import com.github.melancholic.fintrace.core.domain.AccountId
import com.github.melancholic.fintrace.core.domain.Amount
import com.github.melancholic.fintrace.core.domain.FeedPage
import com.github.melancholic.fintrace.core.domain.Fetched
import com.github.melancholic.fintrace.core.domain.Kind
import com.github.melancholic.fintrace.core.domain.Ledger
import com.github.melancholic.fintrace.core.domain.OccurredAt
import com.github.melancholic.fintrace.core.domain.OperationContent
import com.github.melancholic.fintrace.core.domain.OperationId
import com.github.melancholic.fintrace.core.domain.Statistics
import com.github.melancholic.fintrace.core.domain.Stopped
import com.github.melancholic.fintrace.core.domain.Sync
import com.github.melancholic.fintrace.core.domain.SyncState
import com.github.melancholic.fintrace.core.domain.Totals
import com.github.melancholic.fintrace.core.domain.WorkspaceId
import com.github.melancholic.fintrace.core.domain.Write
import com.github.melancholic.fintrace.core.domain.newId
import com.github.melancholic.fintrace.core.fakes.FakeWorld
import com.github.melancholic.fintrace.core.fakes.Scenario
import com.github.melancholic.fintrace.core.ui.FirstPull
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.days
import kotlin.time.Instant

@OptIn(ExperimentalCoroutinesApi::class)
class OverviewViewModelTest {
    @BeforeTest
    fun setMain() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @AfterTest
    fun resetMain() = Dispatchers.resetMain()

    private fun TestScope.collected(
        world: FakeWorld,
        sync: Sync = world.sync,
        ledger: Ledger = world.ledger,
        statistics: Statistics = world.statistics,
    ): OverviewViewModel {
        val model = OverviewViewModel(ledger, statistics, sync, world.clock)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { model.state.collect {} }
        return model
    }

    private fun TestScope.loaded(scenario: Scenario) = assertIs<OverviewState.Loaded>(collected(FakeWorld(scenario)).state.value)

    @Test
    fun `the total is Core's, without an age while the app is in step`() = runTest {
        val state = loaded(Scenario.ORDINARY)

        val total = assertNotNull(state.total)
        assertNotNull(total.converted)
        assertEquals(listOf("EUR", "USD"), total.byCurrency.map { it.currency })
        assertNull(total.age)
        assertFalse(total.withoutPending)
        assertEquals(3, state.accounts)
        assertEquals(3, state.tiles.size)
    }

    @Test
    fun `offline the total says how old it is and that pending entries are not in it`() = runTest {
        val total = assertNotNull(loaded(Scenario.PENDING).total)

        assertNotNull(total.age)
        assertTrue(total.withoutPending)
    }

    @Test
    fun `four accounts are shown, the last used first`() = runTest {
        val state = loaded(Scenario.MANY_ACCOUNTS)

        assertEquals(8, state.accounts)
        assertEquals(
            listOf(
                "Card for everyday spending and the shared household bills",
                "Cash",
                "Investment account",
                "Mortgage on the flat, shared"
            ),
            state.tiles.map { it.name },
        )
    }

    @Test
    fun `the latest entries are of today and before, however much is planned`() = runTest {
        val world = FakeWorld(Scenario.ORDINARY)
        val workspace = world.ledger.openWorkspace().first()!!.id
        val account = world.ledger.accounts(workspace).first().first().id
        val category = world.ledger.categories(workspace).first().others(Kind.EXPENSE).id
        repeat(30) {
            world.outbox.submit(
                workspace,
                Write.CreateOperation(
                    OperationId(newId()),
                    OperationContent(
                        account,
                        category,
                        Kind.EXPENSE,
                        Amount(10_000),
                        OccurredAt.parse("2027-03-01T09:00:00+02:00"),
                        comment = null,
                    ),
                ),
            )
        }

        val state = assertIs<OverviewState.Loaded>(collected(world).state.value)

        assertEquals(LATEST, state.latest.size)
        assertTrue(state.latest.all { it.at.day <= state.today })
    }

    @Test
    fun `an empty workspace offers import while nothing closed it`() = runTest {
        val state = assertIs<OverviewState.Empty>(collected(FakeWorld(Scenario.EMPTY)).state.value)

        assertTrue(state.writable)
        assertTrue(state.canImport)
    }

    @Test
    fun `before the first pull there is nothing to show, online or not`() = runTest {
        val world = FakeWorld(Scenario.FIRST_PULL)
        val sync = StubSync(SyncState(SyncState.Activity.PULLING))
        val model = collected(world, sync)
        assertEquals(OverviewState.NeverPulled(FirstPull.PULLING), model.state.value)

        sync.state.value = SyncState(stopped = Stopped.Offline)
        assertEquals(OverviewState.NeverPulled(FirstPull.OFFLINE), model.state.value)

        sync.state.value = SyncState(SyncState.Activity.PULLING, stopped = Stopped.Offline)
        assertEquals(OverviewState.NeverPulled(FirstPull.PULLING), model.state.value)

        model.retry()
        assertEquals(1, sync.requests)
    }

    @Test
    fun `an archived workspace is read only`() = runTest {
        assertFalse(loaded(Scenario.ARCHIVED).writable)
    }

    @Test
    fun `it follows the workspace that is opened`() = runTest {
        val world = FakeWorld(Scenario.ORDINARY)
        val model = collected(world)
        val other = world.ledger.workspaces().first().single { it.name == "Holiday" }

        world.ledger.open(other.id)

        assertEquals(other.id, assertIs<OverviewState.Empty>(model.state.value).workspace)
    }

    @Test
    fun `a total Core converted in part names what it leaves out`() = runTest {
        val total = assertNotNull(loaded(Scenario.MISSING_RATE).total)

        assertEquals(listOf("GEL"), total.withoutRate)
    }

    @Test
    fun `a renamed account leaves nothing out of the total, a write on an archived one does`() = runTest {
        val world = FakeWorld(Scenario.ARCHIVED)
        val (archived, live) = world.accounts().partition { it.archived }
        val renamed = live.map { it.copy(pending = true) }

        assertFalse(assertNotNull(loaded(world, accounts = renamed + archived).total).withoutPending)

        val waiting = archived.map { it.copy(balance = it.balance.copy(waiting = 1)) }
        assertTrue(assertNotNull(loaded(world, accounts = live + waiting).total).withoutPending)
    }

    @Test
    fun `before the first pass of a start the total has an age`() = runTest {
        val world = FakeWorld(Scenario.ORDINARY)

        assertNotNull(loaded(world, sync = StubSync(SyncState())).total?.age)
    }

    @Test
    fun `a total fetched before today has an age, however the last pass went`() = runTest {
        val world = FakeWorld(Scenario.ORDINARY)
        val fetched = assertNotNull(world.statistics.totals(world.open()).first())
        val old = fetched.copy(at = fetched.at - 1.days)

        assertNotNull(loaded(world, totals = old).total?.age)
    }

    @Test
    fun `no total is headed where Core has none to give`() = runTest {
        val world = FakeWorld(Scenario.ORDINARY)
        val fetched = assertNotNull(world.statistics.totals(world.open()).first())
        val none = fetched.copy(value = Totals(emptyList(), converted = null, ratesAsOf = null, withoutRate = emptyList()))

        assertNull(loaded(world, totals = none).total)
    }

    @Test
    fun `the last used come first, ties and the never used in the order of the list`() = runTest {
        val world = FakeWorld(Scenario.ORDINARY)
        val (card, cash, savings) = world.accounts()
        val earlier = world.clock.now().let { Instant.fromEpochSeconds(it.epochMicros / 1_000_000) }
        val accounts = listOf(
            card.copy(touchedAt = null),
            cash.copy(touchedAt = earlier - 1.days),
            savings.copy(touchedAt = earlier),
            card.copy(id = AccountId("tie"), name = "Tie", touchedAt = earlier),
            card.copy(id = AccountId("unused"), name = "Unused", touchedAt = null),
        )

        val tiles = loaded(world, accounts = accounts).tiles

        assertEquals(listOf("Savings", "Tie", "Cash", "Card"), tiles.map { it.name })
    }

    @Test
    fun `with nothing but planned entries the page does not say there are none`() = runTest {
        val world = FakeWorld(Scenario.ORDINARY)
        val planned = world.ledger.feed(world.open(), 1_000).first().items.filter { it.at.day > world.clock.today.value }
        val ledger = object : Ledger by world.ledger {
            override fun feed(workspace: WorkspaceId, limit: Int) = flowOf(FeedPage(planned, hasOlder = false))
        }

        val state = assertIs<OverviewState.Loaded>(collected(world, ledger = ledger).state.value)

        assertTrue(state.latest.isEmpty())
        assertTrue(state.onlyPlanned)
    }

    private suspend fun FakeWorld.open() = ledger.openWorkspace().first()!!.id

    private suspend fun FakeWorld.accounts() = ledger.accounts(open()).first()

    // The world's page, with what is given in place of the world's own.
    private fun TestScope.loaded(
        world: FakeWorld,
        accounts: List<Account>? = null,
        totals: Fetched<Totals>? = null,
        sync: Sync = world.sync,
    ): OverviewState.Loaded {
        val ledger = object : Ledger by world.ledger {
            override fun accounts(workspace: WorkspaceId) = accounts?.let(::flowOf) ?: world.ledger.accounts(workspace)
        }
        val statistics = object : Statistics by world.statistics {
            override fun totals(workspace: WorkspaceId) = totals?.let(::flowOf) ?: world.statistics.totals(workspace)
        }
        return assertIs<OverviewState.Loaded>(collected(world, sync, ledger, statistics).state.value)
    }

    private class StubSync(
        initial: SyncState
    ) : Sync {
        override val state = MutableStateFlow(initial)
        var requests = 0

        override fun request() {
            requests++
        }

        override suspend fun run() = state.value
    }
}
