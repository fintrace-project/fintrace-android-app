package com.github.melancholic.fintrace.core.data

import com.github.melancholic.fintrace.core.api.contract.Granularity
import com.github.melancholic.fintrace.core.domain.AccountId
import com.github.melancholic.fintrace.core.domain.Chart
import com.github.melancholic.fintrace.core.domain.Kind
import com.github.melancholic.fintrace.core.domain.Period
import com.github.melancholic.fintrace.core.domain.StatisticsFilter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant

private val TODAY = LocalDate(2027, 2, 3)
private val FEBRUARY = Period.Month(YearMonth(2027, 2))
private val JANUARY = Period.Month(YearMonth(2027, 1))

class StatisticsRequestsTest {
    private val files = TestFiles()
    private val scope = CoroutineScope(Dispatchers.Default)
    private val store = LocalStore(files, TestSession(), scope)
    private val cache = StatisticsCache(store)

    @BeforeTest
    fun ledger() = onFile { it.write { ledger("e1" to "EUR", "e2" to "EUR", "u1" to "USD") } }

    @AfterTest
    fun close() {
        scope.cancel()
        files.clear()
    }

    private fun <T> onFile(block: suspend (LocalFile) -> T): T = runBlocking { block(store.current()!!) }

    private fun asking(chart: Chart, filter: StatisticsFilter = StatisticsFilter()) =
        onFile { file -> file.read { asking("w1", chart, filter, TODAY) } }

    private fun picked(vararg ids: String, currency: String? = null) = StatisticsFilter(ids.map(::AccountId).toSet(), currency)

    private fun keep(chart: Chart, filter: StatisticsFilter = StatisticsFilter()) {
        val request = asking(chart, filter)!!.request
        onFile { cache.keep(it, "w1", request, "{}", Instant.parse("2027-02-03T10:00:00Z")) }
    }

    private fun lastHeld(filter: StatisticsFilter = StatisticsFilter()) = onFile { file -> file.read { lastHeld("w1", filter, TODAY) } }

    @Test
    fun `accounts of one currency answer in their own, whatever is asked for`() {
        val asked = asking(Chart.CashFlow(FEBRUARY), picked("e1", "e2", currency = "USD"))!!

        assertTrue(asked.own)
        assertEquals("EUR", asked.request.currency)
    }

    @Test
    fun `several currencies are converted into one the workspace holds, else into its default`() {
        fun currency(target: String?) = asking(Chart.CashFlow(FEBRUARY), StatisticsFilter(currency = target))!!.request.currency

        assertEquals("USD", currency("USD"))
        assertEquals("EUR", currency("GEL"))
        assertEquals("EUR", currency(null))
    }

    @Test
    fun `an account Core does not know is not asked for`() {
        val asked = asking(Chart.CashFlow(FEBRUARY), picked("u1", "gone"))!!

        assertEquals(setOf(AccountId("u1")), asked.request.accounts)
        assertEquals(true, asked.request.includeTransfers)
    }

    @Test
    fun `accounts Core does not know, picked alone, are not every account`() {
        assertNull(asking(Chart.CashFlow(FEBRUARY), picked("gone")))
        assertNull(asking(Chart.Accounts(FEBRUARY), picked("gone")))
    }

    @Test
    fun `transfers count in cash flow for one account alone, never by day or weekday`() {
        val one = picked("e1")

        assertEquals(true, asking(Chart.CashFlow(FEBRUARY), one)!!.request.includeTransfers)
        assertEquals(true, asking(Chart.SixMonths(FEBRUARY), one)!!.request.includeTransfers)
        assertEquals(false, asking(Chart.CashFlow(FEBRUARY), picked("e1", "e2"))!!.request.includeTransfers)
        assertEquals(false, asking(Chart.Days(FEBRUARY), one)!!.request.includeTransfers)
        assertNull(asking(Chart.Weekdays(FEBRUARY), one)!!.request.includeTransfers)
    }

    @Test
    fun `nothing is asked by day beyond a year`() {
        assertEquals(Granularity.DAY, asking(Chart.Balance(Period.Year(2026)))!!.request.granularity)
        assertEquals(Granularity.MONTH, asking(Chart.Balance(Period.AllTime))!!.request.granularity)
        assertEquals(Granularity.MONTH, asking(Chart.CashFlow(Period.AllTime))!!.request.granularity)
        assertEquals(Granularity.DAY, asking(Chart.Days(Period.Year(2026)))!!.request.granularity)
    }

    @Test
    fun `the days asked for stop at today`() {
        val running = asking(Chart.CashFlow(FEBRUARY))!!
        assertEquals(LocalDate(2027, 2, 1) to TODAY, running.from to running.to)

        val six = asking(Chart.SixMonths(JANUARY))!!
        assertEquals(LocalDate(2026, 8, 1) to LocalDate(2027, 1, 31), six.from to six.to)

        val all = asking(Chart.Balance(Period.AllTime))!!
        assertEquals(null to TODAY, all.from to all.to)
    }

    @Test
    fun `a period not begun asks for nothing`() {
        assertNull(asking(Chart.CashFlow(Period.Month(YearMonth(2027, 3)))))
        assertNull(asking(Chart.SixMonths(Period.Year(2028))))
    }

    @Test
    fun `account balances are asked without the filter`() {
        val asked = asking(Chart.Accounts(JANUARY), picked("u1"))!!

        assertEquals(emptySet(), asked.request.accounts)
        assertEquals("EUR", asked.request.currency)
        assertEquals(setOf(AccountId("u1")), asked.picked)
        assertEquals(asking(Chart.Accounts(JANUARY))!!.request, asked.request)
    }

    @Test
    fun `categories are asked by kind`() = assertEquals(Kind.INCOME, asking(Chart.Categories(JANUARY, Kind.INCOME))!!.request.kind)

    @Test
    fun `nothing held is no period`() = assertNull(lastHeld())

    @Test
    fun `the latest period with cash flow is found, a month before its year`() {
        keep(Chart.CashFlow(Period.Year(2026)))
        assertEquals(Period.Year(2026), lastHeld())

        keep(Chart.CashFlow(Period.Month(YearMonth(2026, 11))))
        keep(Chart.CashFlow(Period.Month(YearMonth(2026, 12))))
        assertEquals(Period.Month(YearMonth(2026, 12)), lastHeld())

        keep(Chart.CashFlow(Period.Year(2027)))
        assertEquals(Period.Year(2027), lastHeld())

        keep(Chart.CashFlow(JANUARY))
        assertEquals(JANUARY, lastHeld())
    }

    @Test
    fun `only cash flow under the same filter counts`() {
        keep(Chart.CashFlow(JANUARY), picked("e1"))
        keep(Chart.CashFlow(Period.AllTime))
        keep(Chart.SixMonths(FEBRUARY))
        keep(Chart.Days(FEBRUARY))
        keep(Chart.Balance(FEBRUARY))

        assertNull(lastHeld())
        assertEquals(JANUARY, lastHeld(picked("e1")))
    }
}
