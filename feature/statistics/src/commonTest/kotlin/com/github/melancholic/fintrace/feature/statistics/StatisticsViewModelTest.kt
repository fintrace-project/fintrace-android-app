package com.github.melancholic.fintrace.feature.statistics

import com.github.melancholic.fintrace.core.domain.Account
import com.github.melancholic.fintrace.core.domain.Amount
import com.github.melancholic.fintrace.core.domain.Chart
import com.github.melancholic.fintrace.core.domain.Kind
import com.github.melancholic.fintrace.core.domain.Ledger
import com.github.melancholic.fintrace.core.domain.Period
import com.github.melancholic.fintrace.core.domain.Ratio
import com.github.melancholic.fintrace.core.domain.Statistics
import com.github.melancholic.fintrace.core.domain.StatisticsFilter
import com.github.melancholic.fintrace.core.domain.Stopped
import com.github.melancholic.fintrace.core.domain.Sync
import com.github.melancholic.fintrace.core.domain.WorkspaceId
import com.github.melancholic.fintrace.core.fakes.FakeWorld
import com.github.melancholic.fintrace.core.fakes.Scenario
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.datetime.YearMonth
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.seconds

private val JANUARY = Period.Month(YearMonth(2027, 1))
private val DECEMBER = Period.Month(YearMonth(2026, 12))

private fun chartsOf(period: Period) = setOf(
    Chart.CashFlow(period),
    Chart.SixMonths(period),
    Chart.Balance(period),
    Chart.Categories(period, Kind.EXPENSE),
    Chart.Accounts(period),
    Chart.Weekdays(period),
)

// Records what is asked, and answers when the test lets it.
private class Asking(
    private val answers: Statistics
) : Statistics by answers {
    class Ask(
        val filter: StatisticsFilter,
        val charts: Set<Chart>,
        val done: CompletableDeferred<Unit> = CompletableDeferred(),
        var cancelled: Boolean = false,
    )

    val asked = mutableListOf<Ask>()

    override suspend fun refresh(
        workspace: WorkspaceId,
        filter: StatisticsFilter,
        charts: Set<Chart>
    ): Stopped? {
        val ask = Ask(filter, charts)
        asked += ask
        try {
            ask.done.await()
        } finally {
            ask.cancelled = !ask.done.isCompleted
        }
        return null
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class StatisticsViewModelTest {
    @BeforeTest
    fun setMain() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @AfterTest
    fun resetMain() = Dispatchers.resetMain()

    private var watching: Job? = null

    private suspend fun FakeWorld.pick(period: Period = JANUARY, filter: StatisticsFilter = StatisticsFilter()): StatisticsPick {
        val workspace = assertNotNull(ledger.openWorkspace().first())
        val accounts = ledger.accounts(workspace.id).first().filterNot { it.pending }
        return StatisticsPick(workspace.id, period, filter, clock.today.value, accounts, workspace.defaultCurrency)
    }

    private fun TestScope.model(
        world: FakeWorld,
        statistics: Statistics = world.statistics,
        ledger: Ledger = world.ledger,
        sync: Sync = world.sync,
    ): StatisticsViewModel {
        val model = StatisticsViewModel(statistics, ledger, sync, world.clock)
        watching = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { model.state.collect {} }
        return model
    }

    private val StatisticsViewModel.page get() = assertNotNull(state.value)

    @Test
    fun `there is nothing until something is picked`() = runTest {
        assertNull(model(FakeWorld(Scenario.STATISTICS)).state.value)
    }

    @Test
    fun `every card holds what its own flow answers`() = runTest {
        val world = FakeWorld(Scenario.STATISTICS)
        val pick = world.pick()
        val model = model(world)

        model.show(pick)

        val (workspace, period, filter) = Triple(pick.workspace, pick.period, pick.filter)
        assertEquals(world.statistics.cashFlow(workspace, period, filter).first()!!.value, model.page.cashFlow)
        assertEquals(world.statistics.sixMonths(workspace, period, filter).first()!!.value, model.page.sixMonths)
        assertEquals(world.statistics.balance(workspace, period, filter).first()!!.value, model.page.balance)
        assertEquals(world.statistics.weekdays(workspace, period, filter).first()!!.value, model.page.weekdays)
        assertEquals(pick, model.page.pick)
    }

    @Test
    fun `a flow with no answer leaves its card alone empty`() = runTest {
        val world = FakeWorld(Scenario.STATISTICS)
        val none = object : Statistics by world.statistics {
            override fun balance(
                workspace: WorkspaceId,
                period: Period,
                filter: StatisticsFilter
            ) = MutableStateFlow(null)
        }
        val model = model(world, statistics = none)

        model.show(world.pick())

        assertNull(model.page.balance)
        assertNotNull(model.page.cashFlow)
        assertNotNull(model.page.weekdays)
    }

    @Test
    fun `the three largest top categories of expenses are shown, with Core's shares`() = runTest {
        val world = FakeWorld(Scenario.STATISTICS)
        val model = model(world)

        model.show(world.pick())

        val top = assertNotNull(model.page.expenses).rows
        assertEquals(listOf("Food", "Rent", "Clothes"), top.map { it.name })
        assertEquals(Amount(7_080_000), top.first().amount)
        assertTrue(top.all { it.ratio != null })
    }

    @Test
    fun `the accounts are named, the archived ones last, with Core's change`() = runTest {
        val world = FakeWorld(Scenario.STATISTICS)
        val ledger = object : Ledger by world.ledger {
            override fun accounts(workspace: WorkspaceId) = world.ledger.accounts(workspace).map { accounts ->
                accounts.map { it.copy(archived = it.name == "Card") }
            }
        }
        val model = model(world, ledger = ledger)

        model.show(world.pick())

        val card = assertNotNull(model.page.accounts)
        assertEquals(listOf("Cash", "Savings", "Card"), card.rows.map { it.name })
        assertTrue(card.rows.all { it.change != null })
    }

    @Test
    fun `an older Core leaves shares and changes out`() = runTest {
        val world = FakeWorld(Scenario.STATISTICS_OLDER_CORE)
        val model = model(world)

        model.show(world.pick())

        assertTrue(assertNotNull(model.page.expenses).rows.all { it.ratio == null })
        assertTrue(assertNotNull(model.page.accounts).rows.all { it.change == null })
    }

    @Test
    fun `it asks for the page's six answers when it is opened, under the filter`() = runTest {
        val world = FakeWorld(Scenario.STATISTICS)
        val statistics = Asking(world.statistics)
        val model = model(world, statistics)
        val pick = world.pick()

        model.show(pick.copy(filter = StatisticsFilter(setOf(pick.accounts.first().id))))

        val ask = statistics.asked.single()
        assertEquals(chartsOf(JANUARY), ask.charts)
        assertEquals(setOf(pick.accounts.first().id), ask.filter.accounts)
    }

    @Test
    fun `another pick cancels the old request and makes its own`() = runTest {
        val world = FakeWorld(Scenario.STATISTICS)
        val statistics = Asking(world.statistics)
        val model = model(world, statistics)

        model.show(world.pick())
        model.show(world.pick(DECEMBER))

        assertEquals(listOf(true, false), statistics.asked.map { it.cancelled })
        assertEquals(chartsOf(DECEMBER), statistics.asked.last().charts)
        assertEquals(DECEMBER, model.page.pick.period)
    }

    @Test
    fun `it asks again after a pull, and not for an account renamed`() = runTest {
        val world = FakeWorld(Scenario.STATISTICS)
        val statistics = Asking(world.statistics)
        val pulledLater = MutableStateFlow(false)
        val ledger = object : Ledger by world.ledger {
            override fun openWorkspace() = combine(world.ledger.openWorkspace(), pulledLater) { open, later ->
                if (later) open?.copy(pulledAt = open.pulledAt!! + 1.hours) else open
            }
        }
        val model = model(world, statistics, ledger)
        val pick = world.pick()
        model.show(pick)

        model.show(pick.copy(accounts = pick.accounts.map { it.renamed() }))
        assertEquals(1, statistics.asked.size)
        assertEquals("Card renamed", model.page.pick.accounts.first().name)

        pulledLater.value = true

        assertEquals(2, statistics.asked.size)
    }

    private fun Account.renamed() = copy(name = "$name renamed")

    @Test
    fun `leaving the page cancels the request, and opening it again asks anew`() = runTest {
        val world = FakeWorld(Scenario.STATISTICS)
        val statistics = Asking(world.statistics)
        val model = model(world, statistics)
        model.show(world.pick())

        watching!!.cancel()
        advanceTimeBy(6.seconds)
        runCurrent()
        assertTrue(statistics.asked.single().cancelled)

        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { model.state.collect {} }

        assertEquals(2, statistics.asked.size)
    }

    @Test
    fun `a pull by hand asks for a sync and for the figures, and spins until they are in`() = runTest {
        val world = FakeWorld(Scenario.STATISTICS)
        val statistics = Asking(world.statistics)
        var syncs = 0
        val sync = object : Sync by world.sync {
            override fun request() {
                syncs++
            }
        }
        val model = model(world, statistics, sync = sync)
        model.show(world.pick())
        statistics.asked.single().done.complete(Unit)
        assertFalse(model.page.refreshing)

        model.refresh()

        assertEquals(1, syncs)
        assertEquals(2, statistics.asked.size)
        assertTrue(model.page.refreshing)
        statistics.asked.last().done.complete(Unit)
        assertFalse(model.page.refreshing)
    }

    @Test
    fun `fresh answers have no age`() = runTest {
        val world = FakeWorld(Scenario.STATISTICS)
        val model = model(world)

        model.show(world.pick())

        assertNull(model.page.age)
        assertFalse(model.page.withoutPending)
    }

    @Test
    fun `offline, the answers say how old they are`() = runTest {
        val world = FakeWorld(Scenario.STATISTICS_OFFLINE)
        val model = model(world)

        model.show(world.pick())

        assertEquals(1.hours, assertNotNull(model.page.age).ago)
    }

    @Test
    fun `an answer from before the last pull has its age`() = runTest {
        val world = FakeWorld(Scenario.STATISTICS)
        val ledger = object : Ledger by world.ledger {
            override fun openWorkspace() = world.ledger.openWorkspace().map { it?.copy(pulledAt = it.pulledAt!! + 1.hours) }
        }
        val model = model(world, ledger = ledger)

        model.show(world.pick())

        assertNotNull(model.page.age)
    }

    @Test
    fun `waiting writes are said to be left out`() = runTest {
        val world = FakeWorld(Scenario.STATISTICS)
        val ledger = object : Ledger by world.ledger {
            override fun accounts(workspace: WorkspaceId) = world.ledger.accounts(workspace).map { accounts ->
                accounts.map { it.copy(balance = it.balance.copy(waiting = 1)) }
            }
        }
        val model = model(world, ledger = ledger)

        model.show(world.pick())

        assertTrue(model.page.withoutPending)
    }

    @Test
    fun `with no rate for any of several currencies the page says that, and names them`() = runTest {
        val world = FakeWorld(Scenario.STATISTICS)
        val model = model(world)

        model.show(world.pick(filter = StatisticsFilter(currency = "GEL")))

        assertEquals(listOf("EUR", "USD"), model.page.noRate)
    }

    @Test
    fun `figures that have a rate are not taken for none`() = runTest {
        val world = FakeWorld(Scenario.STATISTICS)
        val model = model(world)

        model.show(world.pick())

        assertNull(model.page.noRate)
        assertEquals(emptyList(), model.page.withoutRate)
        assertEquals(Amount(20_000_000), assertNotNull(model.page.cashFlow).total.income)
        assertNotNull(model.page.cashFlow!!.total.netRatio?.takeIf { it > Ratio(0) })
    }
}
