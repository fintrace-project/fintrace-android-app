package com.github.melancholic.fintrace.feature.feed

import com.github.melancholic.fintrace.core.domain.Amount
import com.github.melancholic.fintrace.core.domain.Chart
import com.github.melancholic.fintrace.core.domain.Kind
import com.github.melancholic.fintrace.core.domain.Money
import com.github.melancholic.fintrace.core.domain.OccurredAt
import com.github.melancholic.fintrace.core.domain.Operation
import com.github.melancholic.fintrace.core.domain.OperationContent
import com.github.melancholic.fintrace.core.domain.OperationId
import com.github.melancholic.fintrace.core.domain.Period
import com.github.melancholic.fintrace.core.domain.Statistics
import com.github.melancholic.fintrace.core.domain.StatisticsFilter
import com.github.melancholic.fintrace.core.domain.Stopped
import com.github.melancholic.fintrace.core.domain.WorkspaceId
import com.github.melancholic.fintrace.core.domain.Write
import com.github.melancholic.fintrace.core.domain.newId
import com.github.melancholic.fintrace.core.fakes.FakeWorld
import com.github.melancholic.fintrace.core.fakes.Scenario
import com.github.melancholic.fintrace.core.ui.FEED_PAGE
import com.github.melancholic.fintrace.core.ui.FirstPull
import com.github.melancholic.fintrace.core.ui.planned
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.datetime.LocalDate
import kotlinx.datetime.yearMonth
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class FeedViewModelTest {
    @BeforeTest
    fun setMain() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @AfterTest
    fun resetMain() = Dispatchers.resetMain()

    private fun TestScope.collected(world: FakeWorld, statistics: Statistics = world.statistics): FeedViewModel {
        val model = FeedViewModel(world.ledger, statistics, world.sync, world.clock)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { model.state.collect {} }
        return model
    }

    private fun FeedViewModel.loaded() = assertIs<FeedState.Loaded>(state.value)

    private suspend fun FakeWorld.spend(at: OccurredAt, times: Int = 1) {
        val workspace = ledger.openWorkspace().first()!!.id
        val account = ledger.accounts(workspace).first().first().id
        val category = ledger.categories(workspace).first().others(Kind.EXPENSE).id
        repeat(times) {
            val content = OperationContent(account, category, Kind.EXPENSE, Amount(10_000), at, comment = null)
            outbox.submit(workspace, Write.CreateOperation(OperationId(newId()), content))
        }
    }

    @Test
    fun `planned entries are apart from those of today and before`() = runTest {
        val state = collected(FakeWorld(Scenario.ORDINARY)).loaded()

        assertEquals(1, state.planned.size)
        assertTrue(state.past.isNotEmpty())
        assertTrue(state.past.none { it.planned })
        assertTrue(state.editable)
    }

    @Test
    fun `a new entry appears at once, marked pending`() = runTest {
        val world = FakeWorld(Scenario.ORDINARY)
        val model = collected(world)

        world.spend(world.clock.now())

        assertTrue(assertIs<Operation>(model.loaded().past.first()).pending)
    }

    @Test
    fun `the feed is read a page at a time`() = runTest {
        val world = FakeWorld(Scenario.ORDINARY)
        world.spend(world.clock.now(), times = FEED_PAGE)
        val model = collected(world)
        val first = model.loaded()
        assertTrue(first.hasOlder)

        model.older()

        assertTrue(model.loaded().past.size > first.past.size)
        assertFalse(model.loaded().hasOlder)
    }

    @Test
    fun `the feed is read on until past what is planned`() = runTest {
        val world = FakeWorld(Scenario.ORDINARY)
        world.spend(OccurredAt.parse("2027-03-01T09:00:00+02:00"), times = FEED_PAGE * 2)

        val state = collected(world).loaded()

        assertEquals(FEED_PAGE * 2 + 1, state.planned.size)
        assertTrue(state.past.isNotEmpty())
    }

    @Test
    fun `a day's heading has what Core says was spent, until an expense is added to it`() = runTest {
        val world = FakeWorld(Scenario.ORDINARY)
        val model = collected(world)
        val (first, today) = LocalDate(2027, 2, 1) to LocalDate(2027, 2, 3)
        assertEquals(listOf(Money(Amount(200_000), "EUR")), model.loaded().spent[first])
        assertEquals(listOf(Money(Amount(600_000), "EUR")), model.loaded().spent[today])

        world.spend(world.clock.now())

        assertNull(model.loaded().spent[today])
        assertEquals(listOf(Money(Amount(200_000), "EUR")), model.loaded().spent[first])
    }

    @Test
    fun `Core is asked for the days of the months shown`() = runTest {
        val world = FakeWorld(Scenario.ORDINARY)
        val asked = mutableListOf<Set<Chart>>()
        val statistics = object : Statistics by world.statistics {
            override suspend fun refresh(
                workspace: WorkspaceId,
                filter: StatisticsFilter,
                charts: Set<Chart>
            ): Stopped? {
                asked += charts
                return null
            }
        }

        val months = collected(world, statistics).loaded().past.map { Period.Month(it.at.day.yearMonth) }.toSet()

        assertTrue(months.size > 1)
        assertEquals(months.map(Chart::Days).toSet(), asked.last())
    }

    @Test
    fun `today follows the phone's clock`() = runTest {
        val world = FakeWorld(Scenario.ORDINARY)
        val model = collected(world)

        (world.clock.today as MutableStateFlow).value = LocalDate(2027, 2, 4)

        assertEquals(LocalDate(2027, 2, 4), model.loaded().today)
    }

    @Test
    fun `nothing is edited in an archived workspace`() = runTest {
        assertFalse(collected(FakeWorld(Scenario.ARCHIVED)).loaded().editable)
    }

    @Test
    fun `before the first pull the page says what it waits for`() = runTest {
        assertEquals(FeedState.NeverPulled(FirstPull.PULLING), collected(FakeWorld(Scenario.FIRST_PULL)).state.value)
    }

    @Test
    fun `an empty workspace has nothing to list`() = runTest {
        val state = collected(FakeWorld(Scenario.EMPTY)).loaded()

        assertTrue(state.planned.isEmpty() && state.past.isEmpty())
    }
}
