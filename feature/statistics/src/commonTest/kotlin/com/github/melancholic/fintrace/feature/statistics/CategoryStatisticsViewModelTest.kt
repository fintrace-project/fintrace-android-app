package com.github.melancholic.fintrace.feature.statistics

import androidx.lifecycle.SavedStateHandle
import com.github.melancholic.fintrace.core.domain.AccountId
import com.github.melancholic.fintrace.core.domain.Amount
import com.github.melancholic.fintrace.core.domain.Category
import com.github.melancholic.fintrace.core.domain.CategoryTotals
import com.github.melancholic.fintrace.core.domain.CategoryTree
import com.github.melancholic.fintrace.core.domain.Chart
import com.github.melancholic.fintrace.core.domain.Fetched
import com.github.melancholic.fintrace.core.domain.Kind
import com.github.melancholic.fintrace.core.domain.Ledger
import com.github.melancholic.fintrace.core.domain.Period
import com.github.melancholic.fintrace.core.domain.Ratio
import com.github.melancholic.fintrace.core.domain.Statistics
import com.github.melancholic.fintrace.core.domain.StatisticsFilter
import com.github.melancholic.fintrace.core.domain.Stopped
import com.github.melancholic.fintrace.core.domain.Sync
import com.github.melancholic.fintrace.core.domain.SyncState
import com.github.melancholic.fintrace.core.domain.WorkspaceId
import com.github.melancholic.fintrace.core.fakes.FakeWorld
import com.github.melancholic.fintrace.core.fakes.Scenario
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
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
import kotlin.time.Clock
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

private val JANUARY = Period.Month(YearMonth(2027, 1))
private val DECEMBER = Period.Month(YearMonth(2026, 12))

// Records what is asked, and answers when the test lets it.
private class AskingCategories(
    private val answers: Statistics
) : Statistics by answers {
    class Ask(
        val charts: Set<Chart>,
        val done: CompletableDeferred<Stopped?> = CompletableDeferred(),
        var cancelled: Boolean = false,
    )

    val asked = mutableListOf<Ask>()

    override suspend fun refresh(
        workspace: WorkspaceId,
        filter: StatisticsFilter,
        charts: Set<Chart>
    ): Stopped? {
        val ask = Ask(charts)
        asked += ask
        return try {
            ask.done.await()
        } finally {
            ask.cancelled = !ask.done.isCompleted
        }
    }
}

// Food with money of its own and two levels under it, which no scenario holds: Coffee is moved into Groceries.
private class Deep(
    private val world: FakeWorld,
    private val categories: List<Category>
) {
    private fun named(name: String) = categories.single { it.name == name && it.kind == Kind.EXPENSE }

    val food = named("Food").id
    val groceries = named("Groceries").id
    val coffee = named("Coffee").id
    private val root = named("Food").parentId!!

    val ledger = object : Ledger by world.ledger {
        override fun categories(workspace: WorkspaceId) = world.ledger.categories(workspace).map { tree ->
            CategoryTree(tree.all.map { if (it.id == coffee) it.copy(parentId = groceries) else it })
        }
    }

    private fun part(units: Long, ratio: Long) = CategoryTotals.Part(Amount(units * 10_000), Ratio(ratio))

    private val totals = CategoryTotals(
        "EUR",
        emptyList(),
        listOf(
            CategoryTotals.Row(root, null, part(100, 10_000).copy(ratio = null), null),
            CategoryTotals.Row(food, root, part(100, 10_000), part(30, 3_000)),
            CategoryTotals.Row(groceries, food, part(70, 7_000), part(60, 8_571)),
            CategoryTotals.Row(coffee, groceries, part(10, 1_429), part(10, 10_000)),
        ),
    )

    // Nothing at all in December.
    val statistics = object : Statistics by world.statistics {
        override fun categories(
            workspace: WorkspaceId,
            period: Period,
            kind: Kind,
            filter: StatisticsFilter
        ): Flow<Fetched<CategoryTotals>?> = flowOf(
            Fetched(if (period == DECEMBER) totals.copy(rows = emptyList()) else totals, Clock.System.now()),
        )
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class CategoryStatisticsViewModelTest {
    @BeforeTest
    fun setMain() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @AfterTest
    fun resetMain() = Dispatchers.resetMain()

    private var watching: Job? = null

    private val world = FakeWorld(Scenario.STATISTICS)

    private suspend fun FakeWorld.pick(period: Period = JANUARY, filter: StatisticsFilter = StatisticsFilter()): StatisticsPick {
        val workspace = assertNotNull(ledger.openWorkspace().first())
        val accounts = ledger.accounts(workspace.id).first().filterNot { it.pending }
        return StatisticsPick(workspace.id, period, filter, clock.today.value, accounts, workspace.defaultCurrency)
    }

    private suspend fun FakeWorld.categories() = ledger.categories(pick().workspace).first().all

    private suspend fun FakeWorld.named(name: String) = categories().single { it.name == name && it.kind == Kind.EXPENSE }.id

    private fun TestScope.model(
        of: FakeWorld = world,
        statistics: Statistics = of.statistics,
        ledger: Ledger = of.ledger,
        sync: Sync = of.sync,
        saved: SavedStateHandle = SavedStateHandle(),
    ): CategoryStatisticsViewModel {
        val model = CategoryStatisticsViewModel(statistics, ledger, sync, of.clock, saved)
        watching = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { model.state.collect {} }
        return model
    }

    private val CategoryStatisticsViewModel.page get() = assertNotNull(state.value)
    private val CategoryStatisticsViewModel.figures get() = assertNotNull(page.figures)
    private val CategoryStatisticsViewModel.names get() = figures.rows.map { it.line.name }

    @Test
    fun `the top categories of expenses come largest first, with Core's shares`() = runTest {
        val model = model()

        model.show(world.pick())

        assertEquals(Kind.EXPENSE, model.page.kind)
        assertNull(model.page.level)
        assertEquals(listOf("Food", "Rent", "Clothes"), model.names.take(3))
        assertEquals(Amount(15_770_000), model.figures.total)
        assertNull(model.figures.ratio)
        assertTrue(model.figures.rows.all { it.line.ratio != null })
        assertEquals(listOf("Food"), model.figures.rows.filter { it.opens }.map { it.line.name })
    }

    @Test
    fun `only the shown kind is asked for, when it is shown`() = runTest {
        val statistics = AskingCategories(world.statistics)
        val model = model(statistics = statistics)

        model.show(world.pick())

        assertEquals(setOf<Chart>(Chart.Categories(JANUARY, Kind.EXPENSE)), statistics.asked.single().charts)

        model.choose(Kind.INCOME)

        assertEquals(setOf<Chart>(Chart.Categories(JANUARY, Kind.INCOME)), statistics.asked.last().charts)
        assertEquals(listOf(true, false), statistics.asked.map { it.cancelled })
    }

    @Test
    fun `income has its own categories`() = runTest {
        val model = model()
        model.show(world.pick())

        model.choose(Kind.INCOME)

        assertEquals(Kind.INCOME, model.page.kind)
        assertEquals(listOf("Salary"), model.names)
    }

    @Test
    fun `a category opens its level, with its total and its share of the level above`() = runTest {
        val model = model()
        model.show(world.pick())

        model.open(world.named("Food"))

        assertEquals("Food", assertNotNull(model.page.level).name)
        assertNull(model.page.level!!.parentName)
        assertEquals(Amount(7_080_000), model.figures.total)
        assertEquals(Ratio(4_490), model.figures.ratio)
        assertEquals(setOf("Groceries", "Restaurants", "Coffee"), model.names.toSet())
        assertFalse(model.figures.rows.any { it.opens || it.own })
    }

    @Test
    fun `a category's own operations are a row among its subcategories, by amount`() = runTest {
        val deep = Deep(world, world.categories())
        val model = model(statistics = deep.statistics, ledger = deep.ledger)
        model.show(world.pick())

        model.open(deep.food)

        assertEquals(listOf("Groceries", "Food"), model.names)
        assertEquals(listOf(false, true), model.figures.rows.map { it.own })
        assertEquals(listOf(true, false), model.figures.rows.map { it.opens })
        assertEquals(Amount(300_000), model.figures.rows.last().line.amount)
        assertEquals(Ratio(3_000), model.figures.rows.last().line.ratio)
    }

    @Test
    fun `up goes one level at a time`() = runTest {
        val deep = Deep(world, world.categories())
        val model = model(statistics = deep.statistics, ledger = deep.ledger)
        model.show(world.pick())
        model.open(deep.food)
        model.open(deep.groceries)
        assertEquals("Food", assertNotNull(model.page.level).parentName)

        model.up()

        assertEquals("Food", assertNotNull(model.page.level).name)

        model.up()

        assertNull(model.page.level)
        assertEquals(listOf("Food"), model.names)
    }

    @Test
    fun `another kind starts at its top`() = runTest {
        val model = model()
        model.show(world.pick())
        model.open(world.named("Food"))

        model.choose(Kind.INCOME)

        assertNull(model.page.level)
    }

    @Test
    fun `the kind and the level outlive the view model`() = runTest {
        val saved = SavedStateHandle()
        val first = model(saved = saved)
        first.show(world.pick())
        first.open(world.named("Food"))

        val second = model(saved = saved)
        second.show(world.pick())

        assertEquals("Food", assertNotNull(second.page.level).name)
    }

    @Test
    fun `a category gone from the tree leaves the top shown`() = runTest {
        val food = world.named("Food")
        val gone = MutableStateFlow(false)
        val ledger = object : Ledger by world.ledger {
            override fun categories(workspace: WorkspaceId) = combine(world.ledger.categories(workspace), gone) { tree, gone ->
                if (gone) CategoryTree(tree.all.filterNot { it.id == food }) else tree
            }
        }
        val model = model(ledger = ledger)
        model.show(world.pick())
        model.open(food)

        gone.value = true

        assertNull(model.page.level)
        assertTrue("Rent" in model.names)
    }

    @Test
    fun `a level with nothing in another period stays open, with no rows and no total`() = runTest {
        val deep = Deep(world, world.categories())
        val model = model(statistics = deep.statistics, ledger = deep.ledger)
        model.show(world.pick())
        model.open(deep.food)

        model.show(world.pick(DECEMBER))

        assertEquals("Food", assertNotNull(model.page.level).name)
        assertEquals(emptyList(), model.names)
        assertNull(model.figures.total)
    }

    @Test
    fun `an older Core leaves the shares out`() = runTest {
        val older = FakeWorld(Scenario.STATISTICS_OLDER_CORE)
        val model = model(older)
        model.show(older.pick())

        assertTrue(model.figures.rows.all { it.line.ratio == null })

        model.open(older.named("Food"))

        assertNull(model.figures.ratio)
    }

    @Test
    fun `without a rate there is no amount, and the currencies are named`() = runTest {
        val unrated = FakeWorld(Scenario.STATISTICS_NO_RATE)
        val model = model(unrated)

        model.show(unrated.pick())

        assertNull(model.figures.total)
        assertTrue(model.figures.rows.all { it.line.amount == null })
        // January's expenses were all paid in euros: the dollar account is not missing from any figure.
        assertEquals(listOf("EUR"), model.page.withoutRate)
    }

    @Test
    fun `a period never fetched has no figures`() = runTest {
        val offline = FakeWorld(Scenario.STATISTICS_OFFLINE)
        val model = model(offline)

        model.show(offline.pick(DECEMBER))

        assertNull(model.page.figures)
    }

    @Test
    fun `offline, the answer says how old it is`() = runTest {
        val offline = FakeWorld(Scenario.STATISTICS_OFFLINE)
        val model = model(offline)

        model.show(offline.pick())

        assertEquals(1.hours, assertNotNull(model.page.age).ago)
    }

    @Test
    fun `waiting writes are said to be left out`() = runTest {
        val ledger = object : Ledger by world.ledger {
            override fun accounts(workspace: WorkspaceId) = world.ledger.accounts(workspace).map { accounts ->
                accounts.map { it.copy(balance = it.balance.copy(waiting = 1)) }
            }
        }
        val model = model(ledger = ledger)

        model.show(world.pick())

        assertTrue(model.page.withoutPending)
    }

    @Test
    fun `a period never opened and not to be had says why, and names one whose categories are held`() = runTest {
        val offline = FakeWorld(Scenario.STATISTICS_OFFLINE)
        val model = model(offline)

        // December's cash flow is held, its categories are not.
        model.show(offline.pick(DECEMBER))

        assertEquals(Instead.NotHeld(Stopped.Offline, JANUARY), model.page.instead)
    }

    @Test
    fun `no period is offered where its categories of this kind are not held either`() = runTest {
        val offline = FakeWorld(Scenario.STATISTICS_OFFLINE)
        val model = model(offline)
        model.show(offline.pick(DECEMBER))

        model.choose(Kind.INCOME)

        assertEquals(Instead.NotHeld(Stopped.Offline, null), model.page.instead)
    }

    @Test
    fun `nothing is said to be missing before the first refresh has ended`() = runTest {
        val offline = FakeWorld(Scenario.STATISTICS_OFFLINE)
        val statistics = AskingCategories(offline.statistics)
        val model = model(offline, statistics = statistics)

        model.show(offline.pick(DECEMBER))

        assertNull(model.page.instead)

        statistics.asked.single().done.complete(Stopped.SignInNeeded)

        assertEquals(Instead.NotHeld(Stopped.SignInNeeded, JANUARY), model.page.instead)
    }

    @Test
    fun `a refresh that stopped is made again after a pass of the sync`() = runTest {
        val statistics = AskingCategories(world.statistics)
        val state = MutableStateFlow(SyncState())
        val sync = object : Sync by world.sync {
            override val state = state
        }
        val model = model(statistics = statistics, sync = sync)
        model.show(world.pick())
        statistics.asked.single().done.complete(Stopped.Offline)

        state.value = SyncState(lastPassAt = Instant.fromEpochSeconds(60))

        assertEquals(2, statistics.asked.size)
    }

    @Test
    fun `a workspace not pulled yet says it is being fetched`() = runTest {
        val first = FakeWorld(Scenario.FIRST_PULL)
        val model = model(first)

        model.show(first.pick())

        assertTrue(model.page.instead is Instead.Pulling)
    }

    @Test
    fun `a workspace without accounts says so`() = runTest {
        val empty = FakeWorld(Scenario.EMPTY)
        val model = model(empty)

        model.show(empty.pick())

        assertEquals(Instead.NoAccounts, model.page.instead)
    }

    @Test
    fun `picked accounts that are all gone are said to be`() = runTest {
        val model = model()

        model.show(world.pick(filter = StatisticsFilter(setOf(AccountId("gone")))))

        assertEquals(Instead.AccountsGone, model.page.instead)
    }

    @Test
    fun `it asks again after a pull`() = runTest {
        val statistics = AskingCategories(world.statistics)
        val pulledLater = MutableStateFlow(false)
        val ledger = object : Ledger by world.ledger {
            override fun openWorkspace() = combine(world.ledger.openWorkspace(), pulledLater) { open, later ->
                if (later) open?.copy(pulledAt = open.pulledAt!! + 1.hours) else open
            }
        }
        val model = model(statistics = statistics, ledger = ledger)
        model.show(world.pick())

        pulledLater.value = true

        assertEquals(2, statistics.asked.size)
    }

    @Test
    fun `leaving the page cancels the request`() = runTest {
        val statistics = AskingCategories(world.statistics)
        val model = model(statistics = statistics)
        model.show(world.pick())

        watching!!.cancel()
        advanceTimeBy(6.seconds)
        runCurrent()

        assertTrue(statistics.asked.single().cancelled)
    }

    @Test
    fun `a pull by hand asks for a sync and for the figures, and spins until they are in`() = runTest {
        val statistics = AskingCategories(world.statistics)
        var syncs = 0
        val sync = object : Sync by world.sync {
            override fun request() {
                syncs++
            }
        }
        val model = model(statistics = statistics, sync = sync)
        model.show(world.pick())
        statistics.asked.single().done.complete(null)

        model.refresh()

        assertEquals(1, syncs)
        assertEquals(2, statistics.asked.size)
        assertTrue(model.page.refreshing)
        statistics.asked.last().done.complete(null)
        assertFalse(model.page.refreshing)
    }
}
