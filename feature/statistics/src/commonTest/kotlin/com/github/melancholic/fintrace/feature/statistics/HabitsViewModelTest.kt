package com.github.melancholic.fintrace.feature.statistics

import androidx.lifecycle.SavedStateHandle
import com.github.melancholic.fintrace.core.domain.Chart
import com.github.melancholic.fintrace.core.domain.Ledger
import com.github.melancholic.fintrace.core.domain.Period
import com.github.melancholic.fintrace.core.domain.Statistics
import com.github.melancholic.fintrace.core.domain.StatisticsFilter
import com.github.melancholic.fintrace.core.domain.Stopped
import com.github.melancholic.fintrace.core.domain.WorkspaceId
import com.github.melancholic.fintrace.core.fakes.FakeWorld
import com.github.melancholic.fintrace.core.fakes.Scenario
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.datetime.YearMonth
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.time.Duration.Companion.hours

private val JANUARY = Period.Month(YearMonth(2027, 1))
private val DECEMBER = Period.Month(YearMonth(2026, 12))
private val FEBRUARY = Period.Month(YearMonth(2027, 2))

private class Recording(
    private val answers: Statistics
) : Statistics by answers {
    val asked = mutableListOf<Set<Chart>>()

    override suspend fun refresh(
        workspace: WorkspaceId,
        filter: StatisticsFilter,
        charts: Set<Chart>
    ): Stopped? {
        asked += charts
        return answers.refresh(workspace, filter, charts)
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class HabitsViewModelTest {
    @BeforeTest
    fun setMain() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @AfterTest
    fun resetMain() = Dispatchers.resetMain()

    private suspend fun FakeWorld.pick(period: Period): StatisticsPick {
        val workspace = assertNotNull(ledger.openWorkspace().first())
        val accounts = ledger.accounts(workspace.id).first()
        return StatisticsPick(workspace.id, period, StatisticsFilter(), clock.today.value, accounts, workspace.defaultCurrency)
    }

    private fun TestScope.model(
        world: FakeWorld,
        statistics: Statistics = world.statistics,
        ledger: Ledger = world.ledger,
    ): HabitsViewModel {
        val model = HabitsViewModel(statistics, ledger, world.sync, world.clock, SavedStateHandle())
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { model.state.collect {} }
        return model
    }

    private val HabitsViewModel.page get() = assertNotNull(state.value)

    @Test
    fun `it asks for the month's days and weekdays, and nothing else`() = runTest {
        val world = FakeWorld(Scenario.STATISTICS)
        val statistics = Recording(world.statistics)
        val model = model(world, statistics)

        model.show(world.pick(JANUARY))

        assertEquals(listOf(setOf(Chart.Days(JANUARY), Chart.Weekdays(JANUARY))), statistics.asked)
        assertEquals(31, assertNotNull(model.page.spending).days.size)
        assertNotNull(model.page.weekdays)
    }

    @Test
    fun `of all time it asks for the shown year's days alone, and an arrow for another's`() = runTest {
        val world = FakeWorld(Scenario.STATISTICS)
        val statistics = Recording(world.statistics)
        val model = model(world, statistics)

        model.show(world.pick(Period.AllTime))
        model.showYear(2026)

        assertEquals(
            listOf(
                setOf(Chart.Days(Period.Year(2027)), Chart.Weekdays(Period.AllTime)),
                setOf(Chart.Days(Period.Year(2026)), Chart.Weekdays(Period.AllTime)),
            ),
            statistics.asked,
        )
        assertEquals(Period.Year(2026), model.page.daysOf)
        assertEquals(Period.AllTime, model.page.pick.period)
    }

    @Test
    fun `it asks again after a pull`() = runTest {
        val world = FakeWorld(Scenario.STATISTICS)
        val statistics = Recording(world.statistics)
        val pulledLater = MutableStateFlow(false)
        val ledger = object : Ledger by world.ledger {
            override fun openWorkspace() = combine(world.ledger.openWorkspace(), pulledLater) { open, later ->
                if (later) open?.copy(pulledAt = open.pulledAt!! + 1.hours) else open
            }
        }
        val model = model(world, statistics, ledger)
        model.show(world.pick(JANUARY))

        pulledLater.value = true

        assertEquals(2, statistics.asked.size)
    }

    @Test
    fun `it offers a period only where the phone has this page's figures for it`() = runTest {
        val world = FakeWorld(Scenario.STATISTICS_OFFLINE)
        val model = model(world)

        model.show(world.pick(FEBRUARY))

        // December's cash flow is on the phone too, and nothing of this page for it.
        assertEquals(Instead.NotHeld(Stopped.Offline, JANUARY), model.page.instead)

        val without = object : Statistics by world.statistics {
            override fun days(
                workspace: WorkspaceId,
                period: Period.Dated,
                filter: StatisticsFilter
            ) = MutableStateFlow(null)

            override fun weekdays(
                workspace: WorkspaceId,
                period: Period,
                filter: StatisticsFilter
            ) = MutableStateFlow(null)
        }
        val other = model(world, without)

        other.show(world.pick(DECEMBER))

        assertEquals(Instead.NotHeld(Stopped.Offline, null), other.page.instead)
    }

    @Test
    fun `one answer held and the other not leaves the one`() = runTest {
        val world = FakeWorld(Scenario.STATISTICS)
        val without = object : Statistics by world.statistics {
            override fun days(
                workspace: WorkspaceId,
                period: Period.Dated,
                filter: StatisticsFilter
            ) = MutableStateFlow(null)
        }
        val model = model(world, without)

        model.show(world.pick(JANUARY))

        assertNull(model.page.spending)
        assertNotNull(model.page.weekdays)
        assertNull(model.page.instead)
    }
}
