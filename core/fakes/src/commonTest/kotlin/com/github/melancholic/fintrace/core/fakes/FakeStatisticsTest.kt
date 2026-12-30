package com.github.melancholic.fintrace.core.fakes

import com.github.melancholic.fintrace.core.domain.AccountId
import com.github.melancholic.fintrace.core.domain.Amount
import com.github.melancholic.fintrace.core.domain.CategoryTotals
import com.github.melancholic.fintrace.core.domain.Chart
import com.github.melancholic.fintrace.core.domain.Kind
import com.github.melancholic.fintrace.core.domain.Money
import com.github.melancholic.fintrace.core.domain.Period
import com.github.melancholic.fintrace.core.domain.Ratio
import com.github.melancholic.fintrace.core.domain.StatisticsFilter
import com.github.melancholic.fintrace.core.domain.Stopped
import com.github.melancholic.fintrace.core.domain.WorkspaceId
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlinx.datetime.daysUntil
import kotlinx.datetime.plus
import kotlinx.datetime.yearMonth
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.hours

private val TODAY = LocalDate(2027, 2, 3)

private fun month(year: Int, month: Int) = Period.Month(YearMonth(year, month))

private val JANUARY = month(2027, 1)
private val JULY = month(2026, 7)
private val NOVEMBER = month(2026, 11)
private val DECEMBER = month(2026, 12)

private val PERIODS = listOf(
    JULY,
    month(2026, 8),
    NOVEMBER,
    DECEMBER,
    JANUARY,
    month(2027, 2),
    Period.Year(2025),
    Period.Year(2026),
    Period.Year(2027),
    Period.AllTime,
)

private val NONE = StatisticsFilter()

private val ALL_CHARTS = listOf(JANUARY, DECEMBER, NOVEMBER).flatMap { period ->
    listOf(
        Chart.CashFlow(period),
        Chart.SixMonths(period),
        Chart.Balance(period),
        Chart.Categories(period, Kind.EXPENSE),
        Chart.Categories(period, Kind.INCOME),
        Chart.Accounts(period),
        Chart.Weekdays(period),
        Chart.Days(period),
    )
}

private fun eur(whole: Long, cents: Long = 0) = Amount(whole * 10_000 + cents * 100)

class FakeStatisticsTest {
    private suspend fun FakeWorld.home() = assertNotNull(ledger.openWorkspace().first()).id

    private suspend fun FakeWorld.account(name: String) = ledger.accounts(home()).first().first { it.name == name }.id

    private suspend fun FakeWorld.only(vararg names: String) = StatisticsFilter(names.map { account(it) }.toSet())

    private suspend fun FakeWorld.cashFlow(period: Period, filter: StatisticsFilter = NONE) =
        statistics.cashFlow(home(), period, filter).first()?.value

    private suspend fun FakeWorld.balance(period: Period, filter: StatisticsFilter = NONE) =
        assertNotNull(statistics.balance(home(), period, filter).first()).value

    private suspend fun FakeWorld.categories(
        period: Period,
        kind: Kind = Kind.EXPENSE,
        filter: StatisticsFilter = NONE
    ) = assertNotNull(statistics.categories(home(), period, kind, filter).first()).value

    private suspend fun FakeWorld.accountRows(period: Period, filter: StatisticsFilter = NONE) =
        assertNotNull(statistics.accounts(home(), period, filter).first()).value

    private suspend fun FakeWorld.weekdays(period: Period, filter: StatisticsFilter = NONE) =
        assertNotNull(statistics.weekdays(home(), period, filter).first()).value

    private suspend fun FakeWorld.days(period: Period.Dated, filter: StatisticsFilter = NONE) =
        assertNotNull(statistics.days(home(), period, filter).first()).value

    private suspend fun FakeWorld.named(totals: CategoryTotals): Map<String, CategoryTotals.Row> {
        val tree = ledger.categories(home()).first()
        return totals.rows.associateBy { assertNotNull(tree[it.id]).name }
    }

    @Test
    fun `January is what the mocks show`() = runTest {
        val world = FakeWorld(Scenario.STATISTICS)

        val flow = assertNotNull(world.cashFlow(JANUARY))
        assertEquals("EUR", flow.currency)
        assertEquals(eur(2_000), flow.total.income)
        assertEquals(eur(1_577), flow.total.expenses)
        assertEquals(eur(423), flow.total.net)
        assertEquals(Ratio(2115), flow.total.netRatio)

        val balance = world.balance(JANUARY)
        assertEquals(eur(3_100), balance.closing)
        assertEquals(eur(423), balance.change)
        assertEquals(Ratio(1580), balance.changeRatio)
        assertEquals(31, balance.points.size)
        // 2677 at the start, the salary of the 4th, less the 1175 spent up to the 16th.
        assertEquals(eur(3_502), balance.points[15].balance)
        assertEquals(
            listOf(Money(eur(2_000), "EUR") to Ratio(6452), Money(eur(1_210), "USD") to Ratio(3548)),
            balance.byCurrency.map { it.total to it.ratio },
        )

        val accounts = world.accountRows(JANUARY)
        assertEquals(LocalDate(2027, 1, 31), accounts.asOf)
        assertEquals(
            listOf(
                Triple(world.account("Card"), Money(eur(1_720), "EUR"), eur(380)),
                Triple(world.account("Cash"), Money(eur(280), "EUR"), eur(-57)),
                Triple(world.account("Savings"), Money(eur(1_210), "USD"), eur(110)),
            ),
            accounts.rows.map { Triple(it.id, it.balance, it.change) },
        )
    }

    @Test
    fun `the categories of January are the mocks', each of its parent`() = runTest {
        val world = FakeWorld(Scenario.STATISTICS)
        val totals = world.categories(JANUARY)
        val rows = world.named(totals)

        val root = assertNotNull(rows["Expenses"])
        assertEquals(eur(1_577), root.total.amount)
        assertNull(root.total.ratio)
        assertNull(root.self)
        assertEquals(
            mapOf(
                "Rent" to eur(600),
                "Food" to eur(708),
                "Clothes" to eur(125),
                "Transport" to eur(77),
                "Health" to eur(52),
                "Subscriptions" to eur(15),
            ),
            rows.filterValues { it.parentId == root.id }.mapValues { it.value.total.amount },
        )
        val food = assertNotNull(rows["Food"])
        assertEquals(Ratio(4490), food.total.ratio)
        assertNull(food.self)
        assertEquals(
            mapOf("Groceries" to eur(458), "Restaurants" to eur(237), "Coffee" to eur(13)),
            rows.filterValues { it.parentId == food.id }.mapValues { it.value.total.amount },
        )
    }

    @Test
    fun `a category the ledger lacks is its parent's own, or Others`() = runTest {
        val world = FakeWorld(Scenario.ORDINARY)
        val rows = world.named(world.categories(JANUARY))

        val food = assertNotNull(rows["Food"])
        assertEquals(eur(13), food.self?.amount)
        assertEquals(Ratio(184), food.self?.ratio)
        assertEquals(eur(792), rows["Others"]?.total?.amount)
        assertEquals(setOf("Expenses", "Food", "Groceries", "Restaurants", "Transport", "Others"), rows.keys)
    }

    @Test
    fun `six months end with the period, November spent over what came in`() = runTest {
        val world = FakeWorld(Scenario.STATISTICS)
        val six = assertNotNull(world.statistics.sixMonths(world.home(), JANUARY, NONE).first()).value

        assertEquals(
            listOf(2_000 to 1_720, 2_000 to 1_850, 2_000 to 1_640, 2_000 to 2_310, 2_600 to 2_380, 2_000 to 1_577)
                .map { (came, went) -> eur(came.toLong()) to eur(went.toLong()) },
            six.months.map { it.flows.income to it.flows.expenses },
        )
        assertEquals(YearMonth(2026, 8), six.months.first().month)
        val november = six.months[3].flows
        assertEquals(eur(-310), november.net)
        assertEquals(Ratio(-1550), november.netRatio)
    }

    @Test
    fun `the running month goes on to today, and the six months with it`() = runTest {
        val world = FakeWorld(Scenario.STATISTICS)
        val february = month(2027, 2)

        val flow = assertNotNull(world.cashFlow(february))
        assertEquals(eur(2_000), flow.total.income)
        assertEquals(eur(115), flow.total.expenses)
        assertEquals(
            listOf(eur(3_545), eur(340), eur(1_210)),
            world.accountRows(february).rows.map { it.balance.amount },
        )
        assertEquals(listOf(eur(20), eur(35), eur(60)), world.days(february).days.map { it.spent })

        val six = assertNotNull(world.statistics.sixMonths(world.home(), february, NONE).first()).value
        assertEquals((0..5).map { LocalDate(2026, 9, 1).plus(DatePeriod(months = it)).yearMonth }, six.months.map { it.month })
    }

    @Test
    fun `transfers count with exactly one account picked, and never in the days`() = runTest {
        val world = FakeWorld(Scenario.STATISTICS)

        val card = assertNotNull(world.cashFlow(JANUARY, world.only("Card")))
        assertEquals(eur(2_000), card.total.income)
        assertEquals(eur(1_620), card.total.expenses)
        assertEquals(eur(1_420), world.categories(JANUARY, filter = world.only("Card")).rows.first().total.amount)

        val savings = assertNotNull(world.cashFlow(JANUARY, world.only("Savings")))
        assertEquals("USD", savings.currency)
        assertEquals(eur(110), savings.total.income)
        assertTrue(world.days(JANUARY, world.only("Savings")).days.all { it.spent == Amount(0) })

        val both = assertNotNull(world.cashFlow(JANUARY, world.only("Card", "Cash")))
        assertEquals(eur(1_577), both.total.expenses)
    }

    @Test
    fun `the parts add up to the whole, for every period and filter`() = runTest {
        listOf(Scenario.STATISTICS, Scenario.ORDINARY, Scenario.MISSING_RATE, Scenario.ARCHIVED).forEach { scenario ->
            val world = FakeWorld(scenario)
            val filters = world.ledger.accounts(world.home()).first().map { StatisticsFilter(setOf(it.id)) } +
                NONE +
                world.only("Card", "Cash") +
                StatisticsFilter(currency = "USD")
            PERIODS.forEach { period -> filters.forEach { world.addsUp(period, it, "$scenario $period $it") } }
        }
    }

    private suspend fun FakeWorld.addsUp(
        period: Period,
        filter: StatisticsFilter,
        message: String
    ) {
        val bounds = assertNotNull(period.bounds(TODAY))
        val flow = assertNotNull(cashFlow(period, filter), message)
        fun total(amounts: List<Amount?>) = Amount(amounts.sumOf { assertNotNull(it, message).tenThousandths })

        assertEquals(flow.total.income, total(flow.months.map { it.flows.income }), message)
        assertEquals(flow.total.expenses, total(flow.months.map { it.flows.expenses }), message)
        assertEquals(flow.total.net, total(flow.months.map { it.flows.net }), message)

        val spent = categories(period, Kind.EXPENSE, filter)
        val came = categories(period, Kind.INCOME, filter)
        listOf(spent, came).forEach { totals ->
            totals.rows.forEach { row ->
                val children = totals.rows.filter { it.parentId == row.id }.map { it.total.amount }
                assertEquals(row.total.amount, total(children + listOfNotNull(row.self?.amount)), message)
            }
        }
        val root = spent.rows.firstOrNull { it.parentId == null }?.total?.amount ?: Amount(0)
        if (!filter.countsTransfers) {
            assertEquals(flow.total.expenses, root, message)
            assertEquals(flow.total.income, came.rows.firstOrNull { it.parentId == null }?.total?.amount ?: Amount(0), message)
        }

        if (period is Period.Dated) {
            val days = days(period, filter).days
            assertEquals(bounds.from!!.daysUntil(bounds.to) + 1, days.size, message)
            assertEquals(root, total(days.map { it.spent }), message)
            days.groupBy { it.day.yearMonth }.forEach { (of, inMonth) ->
                if (!filter.countsTransfers) {
                    val expenses = flow.months.single { it.month == of }.flows.expenses
                    assertEquals(expenses, total(inMonth.map { it.spent }), message)
                }
            }
        }

        val balance = balance(period, filter)
        assertEquals(balance.closing, balance.points.last().balance, message)
        val accounts = accountRows(period, filter)
        assertEquals(bounds.to, accounts.asOf, message)
        balance.byCurrency.forEach { share ->
            val held = accounts.rows.map { it.balance }.filter { it.currency == share.total.currency }
            assertEquals(share.total.amount, total(held.map { it.amount }), message)
        }
    }

    @Test
    fun `a weekday is its days' average`() = runTest {
        val world = FakeWorld(Scenario.STATISTICS)
        val january = world.weekdays(JANUARY)

        assertEquals(DayOfWeek.entries.toList(), january.weekdays.map { it.weekday })
        assertEquals(listOf(4, 4, 4, 4, 5, 5, 5), january.weekdays.map { it.days })
        // 1577 over 31 days, to the cent as a converted figure.
        assertEquals(eur(50, 87), january.perDay)
        // The Fridays: 45, 28, 36, 5 and 31.
        assertEquals(eur(29), january.weekdays[4].average)
        // One currency of its own keeps Core's four decimals.
        assertEquals(Amount(458_065), world.weekdays(JANUARY, world.only("Card")).perDay)

        val running = world.weekdays(month(2027, 2))
        assertEquals(listOf(1, 1, 1, 0, 0, 0, 0), running.weekdays.map { it.days })
        assertNull(running.weekdays[3].average)
    }

    @Test
    fun `all time starts with the history, its balance by month`() = runTest {
        val world = FakeWorld(Scenario.STATISTICS)

        val flow = assertNotNull(world.cashFlow(Period.AllTime))
        assertEquals(LocalDate(2026, 8, 1), flow.from)
        assertEquals((0..6).map { LocalDate(2026, 8, 1).plus(DatePeriod(months = it)).yearMonth }, flow.months.map { it.month })
        val balance = world.balance(Period.AllTime)
        assertEquals(7, balance.points.size)
        assertEquals(eur(4_985), balance.closing)
    }

    @Test
    fun `over all time a balance starts with its first month's first day, as Core's`() = runTest {
        listOf(Scenario.STATISTICS, Scenario.MANY_ACCOUNTS).forEach { scenario ->
            val world = FakeWorld(scenario)
            world.ledger.accounts(world.home()).first().filterNot { it.pending }.forEach {
                val balance = world.balance(Period.AllTime, StatisticsFilter(setOf(it.id)))
                assertEquals(1, balance.from.day, it.name)
            }
        }
    }

    @Test
    fun `a period with nothing in it says so`() = runTest {
        val world = FakeWorld(Scenario.STATISTICS)

        val flow = assertNotNull(world.cashFlow(JULY))
        assertTrue(flow.empty)
        assertEquals(eur(0), flow.total.net)
        assertNull(flow.total.netRatio)
        assertEquals(emptyList(), world.categories(JULY).rows)
        val balance = world.balance(JULY)
        assertEquals(eur(0), balance.closing)
        assertNull(balance.changeRatio)
        assertTrue(balance.byCurrency.all { it.ratio == null })
        assertEquals(false, assertNotNull(world.cashFlow(JANUARY)).empty)
    }

    @Test
    fun `nothing in a period is zero, also where there is no rate to convert it at`() = runTest {
        val world = FakeWorld(Scenario.STATISTICS_NO_RATE)

        val flow = assertNotNull(world.cashFlow(JULY))
        assertEquals("GEL", flow.currency)
        assertEquals(listOf(eur(0), eur(0), eur(0)), flow.total.run { listOf(income, expenses, net) })
        assertEquals(emptyList(), flow.withoutRate)
        assertEquals(eur(0), world.balance(JULY).closing)
        assertEquals(emptyList(), world.balance(JULY).withoutRate)
        assertEquals(eur(0), world.weekdays(JULY).perDay)
        assertTrue(world.days(JULY).days.all { it.spent == eur(0) })
    }

    @Test
    fun `a currency no account holds is not converted into, the workspace's own is`() = runTest {
        val world = FakeWorld(Scenario.STATISTICS)

        val flow = assertNotNull(world.cashFlow(JANUARY, StatisticsFilter(currency = "GEL")))

        assertEquals("EUR", flow.currency)
        assertEquals(eur(1_577), flow.total.expenses)
        assertEquals(emptyList(), flow.withoutRate)
    }

    @Test
    fun `a new workspace answers with nothing in it`() = runTest {
        val world = FakeWorld(Scenario.EMPTY)

        assertTrue(assertNotNull(world.cashFlow(Period.AllTime)).empty)
        assertEquals(emptyList(), world.accountRows(JANUARY).rows)
        assertEquals(emptyList(), world.balance(JANUARY).byCurrency)
    }

    @Test
    fun `a period not begun has no answer`() = runTest {
        val world = FakeWorld(Scenario.STATISTICS)
        val home = world.home()

        listOf(month(2027, 3), Period.Year(2028)).forEach { period ->
            assertNull(world.cashFlow(period))
            assertNull(world.statistics.sixMonths(home, period, NONE).first())
            assertNull(world.statistics.balance(home, period, NONE).first())
            assertNull(world.statistics.categories(home, period, Kind.EXPENSE, NONE).first())
            assertNull(world.statistics.accounts(home, period, NONE).first())
            assertNull(world.statistics.weekdays(home, period, NONE).first())
            assertNull(world.statistics.days(home, period, NONE).first())
            assertNull(world.statistics.refresh(home, NONE, setOf(Chart.Balance(period))))
        }
    }

    @Test
    fun `money without a rate is left out and named`() = runTest {
        val world = FakeWorld(Scenario.MISSING_RATE)

        val balance = world.balance(JANUARY)
        assertEquals(listOf("GEL"), balance.withoutRate)
        assertEquals(eur(3_100), balance.closing)
        assertEquals(listOf("EUR", "GEL", "USD"), balance.byCurrency.map { it.total.currency })
        assertNull(balance.byCurrency[1].ratio)

        val alone = world.balance(JANUARY, world.only("Trip fund"))
        assertEquals("GEL", alone.currency)
        assertEquals(eur(300), alone.closing)
        assertEquals(emptyList(), alone.withoutRate)
    }

    @Test
    fun `into a currency without a rate there is no amount, which is not zero`() = runTest {
        val world = FakeWorld(Scenario.STATISTICS_NO_RATE)

        val flow = assertNotNull(world.cashFlow(JANUARY))
        assertNull(flow.total.income)
        assertNull(flow.total.net)
        assertNull(flow.total.netRatio)
        assertEquals(listOf("EUR"), flow.withoutRate)
        assertNull(world.balance(JANUARY).closing)
        assertEquals(listOf("EUR", "USD"), world.balance(JANUARY).withoutRate)
        assertNull(world.categories(JANUARY).rows.first().total.amount)
        assertNull(world.weekdays(JANUARY).perDay)
        assertNull(world.days(JANUARY).days.first().spent)
    }

    @Test
    fun `an older Core gives no share, change of an account or ratio of converted money`() = runTest {
        val world = FakeWorld(Scenario.STATISTICS_OLDER_CORE)

        val flow = assertNotNull(world.cashFlow(Period.AllTime))
        assertNull(flow.total.netRatio)
        assertTrue(flow.months.all { it.flows.netRatio == null })
        assertEquals(Ratio(1900), assertNotNull(world.cashFlow(JANUARY, world.only("Card"))).total.netRatio)
        assertTrue(world.categories(JANUARY).rows.all { it.total.ratio == null && it.self?.ratio == null })
        assertTrue(world.accountRows(JANUARY).rows.all { it.change == null })
        assertEquals(Ratio(1580), world.balance(JANUARY).changeRatio)
    }

    @Test
    fun `offline, only what was opened is on the phone`() = runTest {
        val world = FakeWorld(Scenario.STATISTICS_OFFLINE)
        val home = world.home()
        val statistics = world.statistics

        val january = assertNotNull(statistics.cashFlow(home, JANUARY, NONE).first())
        assertEquals(NOW.instant - 1.hours, january.at)
        assertNotNull(statistics.balance(home, JANUARY, StatisticsFilter(currency = "EUR")).first())
        assertNotNull(statistics.days(home, JANUARY, NONE).first())
        assertNull(statistics.categories(home, JANUARY, Kind.INCOME, NONE).first())
        assertNull(statistics.cashFlow(home, month(2026, 10), NONE).first())
        assertNull(statistics.cashFlow(home, JANUARY, world.only("Card")).first())
        // December was seen on the cash flow's page alone.
        assertNotNull(statistics.cashFlow(home, DECEMBER, NONE).first())
        assertNull(statistics.balance(home, DECEMBER, NONE).first())

        // The page opens on the running month, which never was.
        assertNull(statistics.cashFlow(home, month(2027, 2), NONE).first())
        assertEquals(Stopped.Offline, statistics.refresh(home, NONE, setOf(Chart.CashFlow(month(2027, 2)))))
        assertEquals(JANUARY, statistics.lastHeld(home, NONE).first())
        assertNull(statistics.lastHeld(home, world.only("Card")).first())

        assertNull(statistics.refresh(home, NONE, setOf(Chart.CashFlow(JANUARY), Chart.Balance(JANUARY))))
        assertEquals(Stopped.Offline, statistics.refresh(home, NONE, setOf(Chart.CashFlow(JANUARY), Chart.Balance(DECEMBER))))
    }

    @Test
    fun `where all is on the phone, nothing is left to ask for`() = runTest {
        listOf(Scenario.STATISTICS, Scenario.ORDINARY, Scenario.PENDING).forEach { scenario ->
            val world = FakeWorld(scenario)
            val home = world.home()

            assertNull(world.statistics.refresh(home, NONE, ALL_CHARTS.toSet()), scenario.name)
            assertEquals(month(2027, 2), world.statistics.lastHeld(home, NONE).first(), scenario.name)
        }
    }

    @Test
    fun `before the first pull there is nothing, and a refresh does not bring it`() = runTest {
        val world = FakeWorld(Scenario.FIRST_PULL)
        val home = world.home()

        assertNull(world.cashFlow(JANUARY))
        assertNull(world.statistics.lastHeld(home, NONE).first())
        assertNotNull(world.statistics.refresh(home, NONE, setOf(Chart.CashFlow(JANUARY))))
        assertNull(world.statistics.balance(WorkspaceId("gone"), JANUARY, NONE).first())
    }

    @Test
    fun `an account that is not the workspace's counts for nothing`() = runTest {
        val world = FakeWorld(Scenario.STATISTICS)
        val unknown = StatisticsFilter(setOf(AccountId("unknown")))

        assertTrue(assertNotNull(world.cashFlow(JANUARY, unknown)).empty)
        assertEquals(emptyList(), world.accountRows(JANUARY, unknown).rows)
    }
}
