package com.github.melancholic.fintrace.core.data

import com.github.melancholic.fintrace.core.data.db.Account_row
import com.github.melancholic.fintrace.core.domain.AccountBalances
import com.github.melancholic.fintrace.core.domain.AccountId
import com.github.melancholic.fintrace.core.domain.Amount
import com.github.melancholic.fintrace.core.domain.BalanceHistory
import com.github.melancholic.fintrace.core.domain.CashFlow
import com.github.melancholic.fintrace.core.domain.CategoryId
import com.github.melancholic.fintrace.core.domain.CategoryTotals
import com.github.melancholic.fintrace.core.domain.Chart
import com.github.melancholic.fintrace.core.domain.DailySpending
import com.github.melancholic.fintrace.core.domain.Flows
import com.github.melancholic.fintrace.core.domain.Kind
import com.github.melancholic.fintrace.core.domain.Money
import com.github.melancholic.fintrace.core.domain.Period
import com.github.melancholic.fintrace.core.domain.Ratio
import com.github.melancholic.fintrace.core.domain.StatisticsFilter
import com.github.melancholic.fintrace.core.domain.WeekdayAverages
import com.github.melancholic.fintrace.core.domain.WorkspaceId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant

private val TODAY = LocalDate(2027, 2, 3)
private val JANUARY = Period.Month(YearMonth(2027, 1))
private val W1 = WorkspaceId("w1")
private val AT = Instant.parse("2027-02-03T10:00:00Z")

private fun amount(whole: Long) = Amount(whole * 10_000)

private fun money(vararg totals: Pair<String, Any>) =
    totals.joinToString(",", "[", "]") { (currency, total) -> """{"currency":"$currency","total":$total}""" }

private fun own(vararg totals: Pair<String, Any>) = """{"byCurrency":${money(*totals)}}"""

private fun converted(
    total: Any,
    covered: List<String>,
    vararg totals: Pair<String, Any>
) = """{"byCurrency":${money(*totals)},"converted":{"currency":"EUR","total":$total,
        "coveredCurrencies":${covered.joinToString(",", "[", "]") { "\"$it\"" }},"ratesAsOf":"2027-01-31","byCurrency":[]}}"""

private fun cashFlow(
    income: String,
    expense: String,
    net: String,
    count: Int = 2,
    totalsExtra: String = "",
    bucketExtra: String = "",
    netRatio: String = "[]",
) = """{"granularity":"MONTH","from":"2027-01-01","to":"2027-01-31",
    "buckets":[{"start":"2027-01-01","income":$income,"expense":$expense,"net":$net,"count":[]$bucketExtra}],
    "totals":{"income":$income,"expense":$expense,"expenseRatio":[],"net":$net,"netRatio":$netRatio,
        "count":[{"currency":"EUR","count":$count}],"perDay":{"income":$income,"expense":$expense,"net":$net}$totalsExtra}}"""

private val ONE_CURRENCY = cashFlow(
    own("EUR" to 1000),
    own("EUR" to 250),
    own("EUR" to 750),
    netRatio = """[{"currency":"EUR","ratio":0.7500}]""",
)

class StatisticsAnswersTest {
    private val files = TestFiles()
    private val scope = CoroutineScope(Dispatchers.Default)
    private val store = LocalStore(files, TestSession(), scope)
    private val cache = StatisticsCache(store)
    private val statistics = LocalStatistics(store, cache, MutableStateFlow(TODAY)) { _, _, _ -> null }

    @AfterTest
    fun close() {
        scope.cancel()
        files.clear()
    }

    private fun <T> onFile(block: suspend (LocalFile) -> T): T = runBlocking { block(store.current()!!) }

    private fun ledger(vararg accounts: Pair<String, String>) = onFile { it.write { ledger(*accounts) } }

    private fun keep(
        chart: Chart,
        body: String,
        filter: StatisticsFilter = StatisticsFilter()
    ) = onFile { file ->
        val request = file.read { asking("w1", chart, filter, TODAY) }!!.request
        cache.keep(file, "w1", request, body, AT)
    }

    private fun cashFlow(filter: StatisticsFilter = StatisticsFilter()): CashFlow? =
        runBlocking { statistics.cashFlow(W1, JANUARY, filter).first() }?.value

    @Test
    fun `one currency is read in its own figures, without the ratios an older Core leaves out`() {
        ledger("e1" to "EUR")
        keep(Chart.CashFlow(JANUARY), ONE_CURRENCY)

        val answer = cashFlow()!!

        assertEquals("EUR", answer.currency)
        assertEquals(emptyList(), answer.withoutRate)
        assertEquals(false, answer.empty)
        assertEquals(LocalDate(2027, 1, 1), answer.from)
        assertEquals(Flows(amount(1000), amount(250), amount(750), Ratio(7500)), answer.total)
        assertEquals(listOf(CashFlow.Month(YearMonth(2027, 1), Flows(amount(1000), amount(250), amount(750), null))), answer.months)
    }

    @Test
    fun `several currencies are read converted, with the ratios of a newer Core`() {
        ledger("e1" to "EUR", "u1" to "USD")
        val body = cashFlow(
            converted(1900, listOf("EUR", "USD"), "EUR" to 1000, "USD" to 1000),
            converted(475, listOf("EUR", "USD"), "EUR" to 250, "USD" to 250),
            converted(1425, listOf("EUR", "USD"), "EUR" to 750, "USD" to 750),
            totalsExtra = ""","convertedNetRatio":0.7500""",
            bucketExtra = ""","netRatio":[{"currency":"EUR","ratio":0.1}],"convertedNetRatio":-0.0125""",
        )
        keep(Chart.CashFlow(JANUARY), body)

        val answer = cashFlow()!!

        assertEquals(Flows(amount(1900), amount(475), amount(1425), Ratio(7500)), answer.total)
        assertEquals(Ratio(-125), answer.months.single().flows.netRatio)
        assertEquals(emptyList(), answer.withoutRate)
    }

    @Test
    fun `a bucket's own ratio is that of the currency shown`() {
        ledger("e1" to "EUR")
        keep(
            Chart.CashFlow(JANUARY),
            cashFlow(own("EUR" to 10), own("EUR" to 9), own("EUR" to 1), bucketExtra = ""","netRatio":[{"currency":"EUR","ratio":0.1}]"""),
        )

        assertEquals(Ratio(1000), cashFlow()!!.months.single().flows.netRatio)
    }

    @Test
    fun `a currency without a rate is left out of the total and named`() {
        ledger("e1" to "EUR", "g1" to "GEL")
        keep(
            Chart.CashFlow(JANUARY),
            cashFlow(
                converted(100, listOf("EUR"), "EUR" to 100, "GEL" to 0),
                converted(20, listOf("EUR"), "EUR" to 20, "GEL" to 50),
                converted(80, listOf("EUR"), "EUR" to 80, "GEL" to -50),
            ),
        )

        val answer = cashFlow()!!

        assertEquals(listOf("GEL"), answer.withoutRate)
        assertEquals(amount(20), answer.total.expenses)
        assertNull(answer.total.netRatio)
    }

    @Test
    fun `without any rate an amount is none, and nothing of nothing is zero`() {
        ledger("g1" to "GEL", "u1" to "USD")
        keep(
            Chart.CashFlow(JANUARY),
            cashFlow(
                own("GEL" to 0, "USD" to 0),
                own("GEL" to 50, "USD" to 5),
                converted(0, emptyList(), "GEL" to -50, "USD" to -5),
            ),
        )

        val answer = cashFlow()!!

        assertEquals(Flows(amount(0), null, null, null), answer.total)
        assertEquals(listOf("GEL", "USD"), answer.withoutRate)
    }

    @Test
    fun `an empty period is zeros`() {
        ledger("e1" to "EUR")
        keep(Chart.CashFlow(JANUARY), cashFlow(own("EUR" to 0), own("EUR" to 0), own("EUR" to 0), count = 0))

        val answer = cashFlow()!!

        assertTrue(answer.empty)
        assertEquals(Flows(amount(0), amount(0), amount(0), null), answer.total)
    }

    @Test
    fun `one account's cash flow counts its transfers, and its days are another answer`() {
        ledger("e1" to "EUR", "e2" to "EUR")
        val one = StatisticsFilter(setOf(AccountId("e1")))
        keep(Chart.CashFlow(JANUARY), ONE_CURRENCY, one)

        assertEquals(amount(1000), cashFlow(one)!!.total.income)
        assertNull(cashFlow())
        assertNull(runBlocking { statistics.days(W1, JANUARY, one).first() })
    }

    @Test
    fun `the same body is read again when the accounts come to hold two currencies`() {
        ledger("e1" to "EUR")
        keep(Chart.CashFlow(JANUARY), cashFlow(converted(1, listOf("EUR"), "EUR" to 2), own("EUR" to 0), own("EUR" to 0)))
        assertEquals(amount(2), cashFlow()!!.total.income)

        onFile { it.write { accountRowQueries.insertRow(Account_row(0, "u1", "w1", "u1", "USD", null, 0, 0, null, 0)) } }

        assertEquals(amount(1), cashFlow()!!.total.income)
    }

    @Test
    fun `an unreadable body is none`() {
        ledger("e1" to "EUR")
        keep(Chart.CashFlow(JANUARY), """{"granularity":"MONTH"}""")

        assertNull(cashFlow())
    }

    @Test
    fun `six months are read from their own request`() {
        ledger("e1" to "EUR")
        keep(Chart.SixMonths(JANUARY), ONE_CURRENCY)

        assertEquals(amount(1000), runBlocking { statistics.sixMonths(W1, JANUARY, StatisticsFilter()).first() }!!.value.total.income)
        assertNull(cashFlow())
    }

    private fun series(totals: String) = """{"granularity":"DAY","from":"2027-01-01","to":"2027-01-31",
        "buckets":[{"start":"2027-01-01","balance":${own("EUR" to 10)}},{"start":"2027-01-02","balance":${own("EUR" to 12.5)}}],
        "totals":$totals,"opening":${own("EUR" to 8)}}"""

    private fun balance(): BalanceHistory = runBlocking { statistics.balance(W1, JANUARY, StatisticsFilter()).first() }!!.value

    @Test
    fun `a balance is read with its change`() {
        ledger("e1" to "EUR")
        keep(
            Chart.Balance(JANUARY),
            series(
                """{"byCurrency":[{"currency":"EUR","total":12.5,"change":-4.5,"changeRatio":-0.2647}],
                "converted":{"currency":"EUR","total":12.5,"coveredCurrencies":["EUR"],"ratesAsOf":"2027-01-31",
                    "byCurrency":[{"currency":"EUR","total":12.5,"share":1.0000}]}}""",
            ),
        )

        val answer = balance()

        assertEquals(LocalDate(2027, 1, 1), answer.from)
        assertEquals(
            listOf(
                BalanceHistory.Point(LocalDate(2027, 1, 1), amount(10)),
                BalanceHistory.Point(LocalDate(2027, 1, 2), Amount(125_000)),
            ),
            answer.points,
        )
        assertEquals(Amount(125_000), answer.closing)
        assertEquals(Amount(-45_000), answer.change)
        assertEquals(Ratio(-2647), answer.changeRatio)
        assertEquals(listOf(BalanceHistory.Share(Money(Amount(125_000), "EUR"), Ratio(10_000))), answer.byCurrency)
    }

    private fun shares(eur: Int, usd: Int): List<BalanceHistory.Share> {
        ledger("e1" to "EUR", "u1" to "USD")
        keep(
            Chart.Balance(JANUARY),
            series(
                """{"byCurrency":${money("EUR" to eur, "USD" to usd)},
                "converted":{"currency":"EUR","total":1,"coveredCurrencies":["EUR","USD"],"ratesAsOf":"2027-01-31",
                    "byCurrency":[{"currency":"EUR","total":$eur,"share":0.6},{"currency":"USD","total":$usd,"share":0.4}]}}""",
            ),
        )
        return balance().byCurrency
    }

    @Test
    fun `each currency has its share of the converted total`() =
        assertEquals(listOf(Ratio(6000), Ratio(4000)), shares(6, 4).map { it.ratio })

    @Test
    fun `debts beside savings leave no shares`() = assertEquals(listOf<Ratio?>(null, null), shares(6, -4).map { it.ratio })

    private fun categories(): CategoryTotals =
        runBlocking { statistics.categories(W1, JANUARY, Kind.EXPENSE, StatisticsFilter()).first() }!!.value

    @Test
    fun `categories are read, a share only where Core gives one`() {
        ledger("e1" to "EUR")
        keep(
            Chart.Categories(JANUARY, Kind.EXPENSE),
            """{"from":"2027-01-01","to":"2027-01-31","kind":"EXPENSE","rows":[
                {"categoryId":"root","total":${own("EUR" to 30)},"selfTotal":{"byCurrency":[]}},
                {"categoryId":"food","parentId":"root","total":{"byCurrency":[{"currency":"EUR","total":30,"ratio":0.5}]},
                    "selfTotal":${own("EUR" to 30)}}]}""",
        )

        assertEquals(
            listOf(
                CategoryTotals.Row(CategoryId("root"), null, CategoryTotals.Part(amount(30), null), null),
                CategoryTotals.Row(
                    CategoryId("food"),
                    CategoryId("root"),
                    CategoryTotals.Part(amount(30), Ratio(5000)),
                    CategoryTotals.Part(amount(30), null),
                ),
            ),
            categories().rows,
        )
    }

    private fun accounts(picked: Set<AccountId>): AccountBalances =
        runBlocking { statistics.accounts(W1, JANUARY, StatisticsFilter(picked)).first() }!!.value

    @Test
    fun `account balances are those picked, or all, with a change only where Core gives one`() {
        ledger("e1" to "EUR", "u1" to "USD")
        keep(
            Chart.Accounts(JANUARY),
            """{"asOf":"2027-01-31","balances":[{"accountId":"e1","currency":"EUR","balance":5},
                {"accountId":"u1","currency":"USD","balance":-7,"change":-2.5}]}""",
        )

        val e1 = AccountBalances.Row(AccountId("e1"), Money(amount(5), "EUR"), null)
        val u1 = AccountBalances.Row(AccountId("u1"), Money(amount(-7), "USD"), Amount(-25_000))
        assertEquals(AccountBalances(LocalDate(2027, 1, 31), listOf(e1, u1)), accounts(emptySet()))
        assertEquals(listOf(u1), accounts(setOf(AccountId("u1"))).rows)
    }

    @Test
    fun `weekdays are read Monday first`() {
        ledger("e1" to "EUR")
        val days = listOf("SUNDAY", "MONDAY", "TUESDAY", "WEDNESDAY", "THURSDAY", "FRIDAY", "SATURDAY")
            .joinToString(",") { """{"weekday":"$it","days":4,"average":${own("EUR" to 3)}}""" }
        keep(
            Chart.Weekdays(JANUARY),
            """{"from":"2027-01-01","to":"2027-01-31","weekdays":[$days],"perDay":${own("EUR" to 2)}}""",
        )

        val answer = runBlocking { statistics.weekdays(W1, JANUARY, StatisticsFilter()).first() }!!.value

        assertEquals(amount(2), answer.perDay)
        assertEquals(DayOfWeek.entries.map { WeekdayAverages.Weekday(it, 4, amount(3)) }, answer.weekdays)
    }

    @Test
    fun `days are read with what was spent on each`() {
        ledger("e1" to "EUR")
        keep(Chart.Days(JANUARY), ONE_CURRENCY)

        val answer = runBlocking { statistics.days(W1, JANUARY, StatisticsFilter()).first() }!!.value

        assertEquals(listOf(DailySpending.Day(LocalDate(2027, 1, 1), amount(250))), answer.days)
    }

    @Test
    fun `a day with a currency that has no rate has each currency's own too`() {
        ledger("e1" to "EUR", "g1" to "GEL")
        val expense = converted(250, listOf("EUR"), "EUR" to 250, "GEL" to 40)
        keep(Chart.Days(JANUARY), cashFlow(nothing, expense, expense))

        val day = runBlocking { statistics.days(W1, JANUARY, StatisticsFilter()).first() }!!.value.days.single()

        assertEquals(listOf(Money(amount(250), "EUR"), Money(amount(40), "GEL")), day.apart)
    }

    @Test
    fun `a period not begun is none`() {
        ledger("e1" to "EUR")

        assertNull(runBlocking { statistics.cashFlow(W1, Period.Month(YearMonth(2027, 3)), StatisticsFilter()).first() })
    }

    @Test
    fun `the last period held is told`() {
        ledger("e1" to "EUR")
        keep(Chart.CashFlow(JANUARY), ONE_CURRENCY)

        assertEquals(JANUARY, runBlocking { statistics.lastHeld(W1, StatisticsFilter()).first() })
    }

    // As Core answers zeros it has no rate for: converting even nothing takes one.
    private val nothing = own("GEL" to 0, "USD" to 0)

    private fun unsupported() = ledger("g1" to "GEL", "u1" to "USD")

    @Test
    fun `cash flow of no money is zeros, with or without a rate`() {
        unsupported()
        keep(Chart.CashFlow(JANUARY), cashFlow(nothing, nothing, nothing, count = 0))

        val answer = cashFlow()!!

        assertEquals(Flows(amount(0), amount(0), amount(0), null), answer.total)
        assertEquals(answer.total, answer.months.single().flows)
        assertEquals(emptyList(), answer.withoutRate)
    }

    @Test
    fun `a balance of no money is zero`() {
        unsupported()
        val totals = """{"byCurrency":[{"currency":"GEL","total":0,"change":0},{"currency":"USD","total":0,"change":0}]}"""
        keep(
            Chart.Balance(JANUARY),
            """{"granularity":"DAY","from":"2027-01-01","to":"2027-01-31",
                "buckets":[{"start":"2027-01-01","balance":$nothing}],"totals":$totals,"opening":$nothing}""",
        )

        val answer = balance()

        assertEquals(listOf(BalanceHistory.Point(LocalDate(2027, 1, 1), amount(0))), answer.points)
        assertEquals(amount(0), answer.closing)
        assertEquals(amount(0), answer.change)
        assertNull(answer.changeRatio)
        assertEquals(emptyList(), answer.withoutRate)
    }

    @Test
    fun `an empty period has no category rows`() {
        unsupported()
        keep(Chart.Categories(JANUARY, Kind.EXPENSE), """{"from":"2027-01-01","to":"2027-01-31","kind":"EXPENSE","rows":[]}""")

        assertEquals(emptyList(), categories().rows)
        assertEquals(emptyList(), categories().withoutRate)
    }

    private fun weekdays(
        days: Int,
        average: String,
        perDay: String
    ): WeekdayAverages {
        val rows = DayOfWeek.entries.joinToString(",") { """{"weekday":"${it.name}","days":$days,"average":$average}""" }
        keep(Chart.Weekdays(JANUARY), """{"from":"2027-01-01","to":"2027-01-31","weekdays":[$rows],"perDay":$perDay}""")
        return runBlocking { statistics.weekdays(W1, JANUARY, StatisticsFilter()).first() }!!.value
    }

    @Test
    fun `a weekday with no days has no average`() {
        unsupported()

        val answer = weekdays(0, """{"byCurrency":[]}""", nothing)

        assertEquals(List(7) { null }, answer.weekdays.map { it.average })
        assertEquals(amount(0), answer.perDay)
        assertEquals(emptyList(), answer.withoutRate)
    }

    @Test
    fun `an average keeps the digits Core gave it`() {
        ledger("e1" to "EUR")

        val answer = weekdays(31, own("EUR" to "45.8065"), own("EUR" to "45.8065"))

        assertEquals(Amount(458_065), answer.perDay)
        assertEquals(Amount(458_065), answer.weekdays.first().average)
    }

    @Test
    fun `days of no money are zeros`() {
        unsupported()
        keep(Chart.Days(JANUARY), cashFlow(nothing, nothing, nothing, count = 0))

        val answer = runBlocking { statistics.days(W1, JANUARY, StatisticsFilter()).first() }!!.value

        assertEquals(listOf(DailySpending.Day(LocalDate(2027, 1, 1), amount(0))), answer.days)
        assertEquals(emptyList(), answer.withoutRate)
    }

    @Test
    fun `an account with nothing in it has a zero balance`() {
        ledger("g1" to "GEL")
        keep(Chart.Accounts(JANUARY), """{"asOf":"2027-01-31","balances":[{"accountId":"g1","currency":"GEL","balance":0}]}""")

        assertEquals(Money(amount(0), "GEL"), accounts(emptySet()).rows.single().balance)
    }
}
