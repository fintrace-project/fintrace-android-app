package com.github.melancholic.fintrace.feature.statistics

import com.github.melancholic.fintrace.core.domain.Amount
import com.github.melancholic.fintrace.core.domain.CashFlow
import com.github.melancholic.fintrace.core.domain.Chart
import com.github.melancholic.fintrace.core.domain.Fetched
import com.github.melancholic.fintrace.core.domain.Flows
import com.github.melancholic.fintrace.core.domain.Period
import com.github.melancholic.fintrace.core.domain.Statistics
import com.github.melancholic.fintrace.core.domain.StatisticsFilter
import com.github.melancholic.fintrace.core.domain.Stopped
import com.github.melancholic.fintrace.core.domain.WorkspaceId
import com.github.melancholic.fintrace.core.fakes.FakeWorld
import com.github.melancholic.fintrace.core.fakes.Scenario
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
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
import kotlin.test.assertTrue

private val JANUARY = Period.Month(YearMonth(2027, 1))
private val DECEMBER = Period.Month(YearMonth(2026, 12))

private fun months(year: Int, vararg numbers: Int) = numbers.map { YearMonth(year, it) }

private class AskingMonths(
    private val answers: Statistics
) : Statistics by answers {
    val asked = mutableListOf<Set<Chart>>()

    override suspend fun refresh(
        workspace: WorkspaceId,
        filter: StatisticsFilter,
        charts: Set<Chart>
    ): Stopped? {
        asked += charts
        return null
    }
}

// The fakes' answers, changed; all time kept or dropped.
private class Changed(
    private val answers: Statistics,
    private val change: (Period, CashFlow) -> CashFlow?,
) : Statistics by answers {
    override fun cashFlow(
        workspace: WorkspaceId,
        period: Period,
        filter: StatisticsFilter
    ): Flow<Fetched<CashFlow>?> = answers.cashFlow(workspace, period, filter).map { fetched ->
        fetched?.let { change(period, it.value)?.let { value -> Fetched(value, it.at) } }
    }
}

// Offline, with [held] the years whose cash flow is on the phone.
private class Offline(
    private val answers: Statistics,
    private val held: Set<Period>,
    private val last: Period.Dated?,
) : Statistics by answers {
    override fun cashFlow(
        workspace: WorkspaceId,
        period: Period,
        filter: StatisticsFilter
    ) = if (period in held) answers.cashFlow(workspace, period, filter) else flowOf(null)

    override fun lastHeld(workspace: WorkspaceId, filter: StatisticsFilter) = flowOf(last)

    override suspend fun refresh(
        workspace: WorkspaceId,
        filter: StatisticsFilter,
        charts: Set<Chart>
    ) = Stopped.Offline
}

@OptIn(ExperimentalCoroutinesApi::class)
class MonthStatisticsViewModelTest {
    @BeforeTest
    fun setMain() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @AfterTest
    fun resetMain() = Dispatchers.resetMain()

    private val world = FakeWorld(Scenario.STATISTICS)

    private suspend fun FakeWorld.pick(period: Period = JANUARY, filter: StatisticsFilter = StatisticsFilter()): StatisticsPick {
        val workspace = assertNotNull(ledger.openWorkspace().first())
        val accounts = ledger.accounts(workspace.id).first().filterNot { it.pending }
        return StatisticsPick(workspace.id, period, filter, clock.today.value, accounts, workspace.defaultCurrency)
    }

    private fun TestScope.model(of: FakeWorld = world, statistics: Statistics = of.statistics,): MonthStatisticsViewModel {
        val model = MonthStatisticsViewModel(statistics, of.ledger, of.sync, of.clock)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { model.state.collect {} }
        return model
    }

    private val MonthStatisticsViewModel.page get() = assertNotNull(state.value)
    private val MonthStatisticsViewModel.rows get() = assertNotNull(page.figures).rows
    private val MonthStatisticsViewModel.listed get() = rows.map { it.month }

    @Test
    fun `a picked month lists its year, and only that year is asked for`() = runTest {
        val statistics = AskingMonths(world.statistics)
        val model = model(statistics = statistics)

        model.show(world.pick(DECEMBER))

        assertEquals(Period.Year(2026), model.page.listed)
        assertEquals(months(2026, 12, 11, 10, 9, 8), model.listed)
        assertEquals(listOf(setOf<Chart>(Chart.CashFlow(Period.Year(2026)))), statistics.asked)
    }

    @Test
    fun `months not come yet are not listed`() = runTest {
        val model = model()

        model.show(world.pick(JANUARY))

        assertEquals(months(2027, 2, 1), model.listed)
    }

    @Test
    fun `all time lists every month from the first entry, the newest first`() = runTest {
        val statistics = AskingMonths(world.statistics)
        val model = model(statistics = statistics)

        model.show(world.pick(Period.AllTime))

        assertEquals(Period.AllTime, model.page.listed)
        assertEquals(months(2027, 2, 1) + months(2026, 12, 11, 10, 9, 8), model.listed)
        assertEquals(listOf(setOf<Chart>(Chart.CashFlow(Period.AllTime))), statistics.asked)
    }

    @Test
    fun `without all time on the phone a year keeps its empty first months`() = runTest {
        val model = model(statistics = Changed(world.statistics) { period, flow -> flow.takeIf { period != Period.AllTime } })

        model.show(world.pick(Period.Year(2026)))

        assertEquals(months(2026, 12, 11, 10, 9, 8, 7, 6, 5, 4, 3, 2, 1), model.listed)
        assertNull(model.rows.last().flows)
    }

    @Test
    fun `a month without entries between others has no figures`() = runTest {
        val none = Amount(0)
        val statistics = Changed(world.statistics) { _, flow ->
            flow.copy(
                months = flow.months.map {
                    if (it.month == YearMonth(2026, 10)) it.copy(flows = Flows(none, none, none, null)) else it
                },
            )
        }
        val model = model(statistics = statistics)

        model.show(world.pick(Period.Year(2026)))

        assertEquals(months(2026, 12, 11, 10, 9, 8), model.listed)
        assertEquals(listOf(YearMonth(2026, 10)), model.rows.filter { it.flows == null }.map { it.month })
    }

    @Test
    fun `a year before the first entry says where they begin`() = runTest {
        val model = model()

        model.show(world.pick(Period.Year(2025)))

        assertEquals(YearMonth(2026, 8), assertNotNull(model.page.noEntries).firstEntries)
    }

    @Test
    fun `an older Core gives no share of a month`() = runTest {
        val older = FakeWorld(Scenario.STATISTICS_OLDER_CORE)
        val model = model(older)

        model.show(older.pick(Period.Year(2026)))

        assertTrue(model.rows.all { it.flows!!.netRatio == null && it.flows.net != null })
    }

    @Test
    fun `with no rate at all the currencies to choose from are named`() = runTest {
        val bare = FakeWorld(Scenario.STATISTICS_NO_RATE)
        val model = model(bare)

        model.show(bare.pick(Period.Year(2026)))

        assertNotNull(model.page.noRate)
    }

    @Test
    fun `no rate for the total left over is no rate, whatever the sides say`() = runTest {
        val statistics = Changed(world.statistics) { _, flow -> flow.copy(total = flow.total.copy(net = null)) }
        val model = model(statistics = statistics)

        model.show(world.pick(Period.Year(2026)))

        assertNotNull(model.page.noRate)
    }

    @Test
    fun `a year not on the phone offers a period whose year is`() = runTest {
        val statistics = Offline(world.statistics, held = setOf(Period.Year(2026)), last = DECEMBER)
        val model = model(statistics = statistics)

        model.show(world.pick(JANUARY))

        assertEquals(Instead.NotHeld(Stopped.Offline, DECEMBER), model.page.instead)
    }

    @Test
    fun `a month on the phone is no reason to offer its year`() = runTest {
        val model = model(statistics = Offline(world.statistics, held = setOf(DECEMBER), last = DECEMBER))

        model.show(world.pick(JANUARY))

        assertEquals(Instead.NotHeld(Stopped.Offline, null), model.page.instead)
    }

    @Test
    fun `a refresh by hand asks again`() = runTest {
        val statistics = AskingMonths(world.statistics)
        val model = model(statistics = statistics)
        model.show(world.pick())

        model.refresh()

        assertEquals(2, statistics.asked.size)
    }
}
