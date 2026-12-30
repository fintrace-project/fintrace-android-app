package com.github.melancholic.fintrace.feature.statistics

import com.github.melancholic.fintrace.core.domain.AccountId
import com.github.melancholic.fintrace.core.domain.Amount
import com.github.melancholic.fintrace.core.domain.BalanceHistory
import com.github.melancholic.fintrace.core.domain.Chart
import com.github.melancholic.fintrace.core.domain.Fetched
import com.github.melancholic.fintrace.core.domain.Money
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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant

private val JANUARY = Period.Month(YearMonth(2027, 1))
private val DECEMBER = Period.Month(YearMonth(2026, 12))
private val JULY = Period.Month(YearMonth(2026, 7))

private fun money(tenThousandths: Long, currency: String) = Money(Amount(tenThousandths), currency)

private fun history(
    vararg shares: BalanceHistory.Share,
    withoutRate: List<String> = emptyList(),
    currency: String = "EUR",
) = BalanceHistory(currency, withoutRate, LocalDate(2027, 1, 1), emptyList(), null, null, null, shares.toList())

// Records what is asked, and answers when the test lets it.
private class AskingAccounts(
    private val answers: Statistics
) : Statistics by answers {
    class Ask(
        val filter: StatisticsFilter,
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
        val ask = Ask(filter, charts)
        asked += ask
        return try {
            ask.done.await()
        } finally {
            ask.cancelled = !ask.done.isCompleted
        }
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class AccountStatisticsViewModelTest {
    private val world = FakeWorld(Scenario.STATISTICS)

    @BeforeTest
    fun main() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @AfterTest
    fun reset() = Dispatchers.resetMain()

    private fun TestScope.model(
        world: FakeWorld = this@AccountStatisticsViewModelTest.world,
        statistics: Statistics = world.statistics,
        sync: Sync = world.sync,
    ): AccountStatisticsViewModel {
        val model = AccountStatisticsViewModel(statistics, world.ledger, sync, world.clock)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { model.state.collect {} }
        return model
    }

    private suspend fun FakeWorld.pick(period: Period = JANUARY, filter: StatisticsFilter = StatisticsFilter(),): StatisticsPick {
        val workspace = ledger.openWorkspace().first()!!
        val accounts = ledger.accounts(workspace.id).first().filterNot { it.pending }
        return StatisticsPick(workspace.id, period, filter, clock.today.value, accounts, workspace.defaultCurrency)
    }

    private val AccountStatisticsViewModel.page get() = assertNotNull(state.value)

    @Test
    fun `it asks for the accounts and the balance of the period, and nothing else`() = runTest {
        val statistics = AskingAccounts(world.statistics)
        val model = model(statistics = statistics)

        model.show(world.pick())

        assertEquals(setOf(Chart.Accounts(JANUARY), Chart.Balance(JANUARY)), statistics.asked.single().charts)
    }

    @Test
    fun `another pick drops what was being asked and asks for its own`() = runTest {
        val statistics = AskingAccounts(world.statistics)
        val model = model(statistics = statistics)
        model.show(world.pick())

        model.show(world.pick(DECEMBER))

        assertTrue(statistics.asked.first().cancelled)
        assertEquals(setOf(Chart.Accounts(DECEMBER), Chart.Balance(DECEMBER)), statistics.asked.last().charts)
        assertEquals(DECEMBER, model.page.pick.period)
    }

    @Test
    fun `pull to refresh runs until Core has answered, and asks for a sync`() = runTest {
        val statistics = AskingAccounts(world.statistics)
        var requested = 0
        val sync = object : Sync by world.sync {
            override fun request() {
                requested++
            }
        }
        val model = model(statistics = statistics, sync = sync)
        model.show(world.pick())
        statistics.asked.single().done.complete(null)

        model.refresh()

        assertTrue(model.page.refreshing)
        assertEquals(1, requested)
        statistics.asked.last().done.complete(null)
        assertFalse(model.page.refreshing)
    }

    @Test
    fun `a refresh that stopped is made again after a pass of the sync`() = runTest {
        val statistics = AskingAccounts(world.statistics)
        val state = MutableStateFlow(SyncState())
        val sync = object : Sync by world.sync {
            override val state = state
        }
        val model = model(statistics = statistics, sync = sync)
        model.show(world.pick())
        statistics.asked.single().done.complete(Stopped.Offline)
        assertEquals(Stopped.Offline, model.page.stopped)

        state.value = SyncState(lastPassAt = Instant.fromEpochSeconds(60))

        assertEquals(2, statistics.asked.size)
    }

    @Test
    fun `every account is listed with its change, the archived last`() = runTest {
        val model = model()

        model.show(world.pick())

        val card = assertNotNull(model.page.accounts)
        assertEquals(LocalDate(2027, 1, 31), card.asOf)
        assertEquals(model.page.pick.accounts.size, card.rows.size)
        assertEquals(card.rows.map { it.archived }.sorted(), card.rows.map { it.archived })
        assertTrue(card.rows.all { it.change != null })
    }

    @Test
    fun `an older Core gives the balances and no change`() = runTest {
        val older = FakeWorld(Scenario.STATISTICS_OLDER_CORE)
        val model = model(older)

        model.show(older.pick())

        val rows = assertNotNull(model.page.accounts).rows
        assertTrue(rows.isNotEmpty())
        assertTrue(rows.all { it.change == null })
        assertTrue(assertNotNull(model.page.currencies).rows.isNotEmpty())
    }

    @Test
    fun `only the picked accounts are listed`() = runTest {
        val first = world.pick().accounts.first().id
        val model = model()

        model.show(world.pick(filter = StatisticsFilter(setOf(first))))

        assertEquals(listOf(first), model.page.accounts!!.rows.map { it.id })
    }

    @Test
    fun `currencies have their total and Core's share, and several were converted`() {
        val card = currencyCard(
            history(
                BalanceHistory.Share(money(20_000_000, "EUR"), Ratio(6_500)),
                BalanceHistory.Share(money(12_100_000, "USD"), Ratio(3_500)),
            ),
            accountCount = 3,
        )

        assertEquals(
            listOf(
                CurrencyRow(money(20_000_000, "EUR"), Ratio(6_500), noRate = false),
                CurrencyRow(money(12_100_000, "USD"), Ratio(3_500), noRate = false),
            ),
            card.rows,
        )
        assertTrue(card.converted)
    }

    @Test
    fun `a currency without a rate keeps its total and says so, and nothing else was converted`() {
        val card = currencyCard(
            history(
                BalanceHistory.Share(money(20_000_000, "EUR"), Ratio(10_000)),
                BalanceHistory.Share(money(100_000, "GBP"), null),
                withoutRate = listOf("GBP"),
            ),
            accountCount = 2,
        )

        assertEquals(CurrencyRow(money(100_000, "GBP"), null, noRate = true), card.rows.last())
        assertFalse(card.converted)
    }

    @Test
    fun `debts beside savings have totals, no shares and no line about rates`() {
        val card = currencyCard(
            history(
                BalanceHistory.Share(money(20_000_000, "EUR"), null),
                BalanceHistory.Share(money(-12_100_000, "USD"), null),
            ),
            accountCount = 2,
        )

        assertTrue(card.rows.all { it.share == null && !it.noRate })
        assertEquals(2, card.rows.size)
        assertFalse(card.converted)
    }

    @Test
    fun `one currency over several accounts is their total, with no share of itself`() {
        val only = history(BalanceHistory.Share(money(20_000_000, "EUR"), Ratio(10_000)))

        assertEquals(listOf(CurrencyRow(money(20_000_000, "EUR"), null, noRate = false)), currencyCard(only, 2).rows)
        // Unknown how many while the list is not held: the total is then the only figure.
        assertEquals(1, currencyCard(only, null).rows.size)
        assertFalse(currencyCard(only, 2).converted)
    }

    @Test
    fun `one currency of one account would only repeat its row`() {
        val only = history(BalanceHistory.Share(money(20_000_000, "EUR"), Ratio(10_000)))

        assertEquals(emptyList(), currencyCard(only, 1).rows)
    }

    @Test
    fun `no rate at all names no currency as left out, since nothing is added up`() = runTest {
        val none = FakeWorld(Scenario.STATISTICS_NO_RATE)
        val model = model(none)

        model.show(none.pick())

        assertEquals(emptyList(), model.page.withoutRate)
        assertTrue(model.page.currencies!!.rows.all { it.noRate })
        assertTrue(model.page.accounts!!.rows.isNotEmpty())
    }

    @Test
    fun `nothing is missing while one of the two answers is held`() = runTest {
        val balanceLess = object : Statistics by world.statistics {
            override fun balance(
                workspace: WorkspaceId,
                period: Period,
                filter: StatisticsFilter
            ) = flowOf(null)

            override suspend fun refresh(
                workspace: WorkspaceId,
                filter: StatisticsFilter,
                charts: Set<Chart>
            ) = Stopped.Offline
        }
        val model = model(statistics = balanceLess)

        model.show(world.pick())

        assertNull(model.page.instead)
        assertNotNull(model.page.accounts)
        assertNull(model.page.currencies)
        assertEquals(Stopped.Offline, model.page.stopped)
    }

    @Test
    fun `a period never opened says so, and leads to one whose accounts and balance are held`() = runTest {
        val offline = FakeWorld(Scenario.STATISTICS_OFFLINE)
        val model = model(offline)

        model.show(offline.pick(DECEMBER))

        assertEquals(Instead.NotHeld(Stopped.Offline, JANUARY), model.page.instead)
    }

    @Test
    fun `no period is offered that lacks one of this page's figures`() = runTest {
        val offline = FakeWorld(Scenario.STATISTICS_OFFLINE)
        val balanceLess = object : Statistics by offline.statistics {
            override fun balance(
                workspace: WorkspaceId,
                period: Period,
                filter: StatisticsFilter
            ) = flowOf(null)
        }
        val model = model(offline, statistics = balanceLess)

        model.show(offline.pick(DECEMBER))

        assertEquals(Instead.NotHeld(Stopped.Offline, null), model.page.instead)
    }

    @Test
    fun `a workspace not pulled yet, without accounts, or with the picked ones gone says so`() = runTest {
        val first = FakeWorld(Scenario.FIRST_PULL)
        val pulling = model(first)
        pulling.show(first.pick())
        assertTrue(pulling.page.instead is Instead.Pulling)

        val empty = FakeWorld(Scenario.EMPTY)
        val none = model(empty)
        none.show(empty.pick())
        assertEquals(Instead.NoAccounts, none.page.instead)

        val gone = model()
        gone.show(world.pick(filter = StatisticsFilter(setOf(AccountId("gone")))))
        assertEquals(Instead.AccountsGone, gone.page.instead)
    }

    @Test
    fun `a period with no money and no entries says that there is nothing`() = runTest {
        val model = model()

        model.show(world.pick(JULY))

        assertNotNull(model.page.noEntries)
    }

    @Test
    fun `an empty cash flow that a pull has overtaken says nothing`() = runTest {
        val overtaken = object : Statistics by world.statistics {
            override fun cashFlow(
                workspace: WorkspaceId,
                period: Period,
                filter: StatisticsFilter
            ) = world.statistics.cashFlow(workspace, period, filter)
                .map { held -> held?.let { Fetched(it.value, Instant.fromEpochSeconds(0)) } }
        }
        val model = model(statistics = overtaken)

        model.show(world.pick(JULY))

        assertNull(model.page.noEntries)
    }

    @Test
    fun `entries waiting are said not to be in the figures`() = runTest {
        val pending = FakeWorld(Scenario.PENDING)
        val model = model(pending)

        model.show(pending.pick())

        assertTrue(model.page.withoutPending)
    }
}
