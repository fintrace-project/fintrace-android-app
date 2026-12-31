package com.github.melancholic.fintrace.core.data

import com.github.melancholic.fintrace.core.domain.AccountId
import com.github.melancholic.fintrace.core.domain.Chart
import com.github.melancholic.fintrace.core.domain.Kind
import com.github.melancholic.fintrace.core.domain.Period
import com.github.melancholic.fintrace.core.domain.SessionState
import com.github.melancholic.fintrace.core.domain.StatisticsFilter
import com.github.melancholic.fintrace.core.domain.Stopped
import com.github.melancholic.fintrace.core.domain.WorkspaceId
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlinx.io.IOException
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

private val JANUARY = Period.Month(YearMonth(2027, 1))
private val W1 = WorkspaceId("w1")
private const val STATISTICS = "workspaces/w1/statistics/"

private const val NONE = """{"byCurrency":[]}"""
private const val CASH_FLOW = """{"granularity":"MONTH","from":"2027-01-01","to":"2027-01-31","buckets":[],
    "totals":{"income":$NONE,"expense":$NONE,"expenseRatio":[],"net":$NONE,"netRatio":[],"count":[],
        "perDay":{"income":$NONE,"expense":$NONE,"net":$NONE}}}"""
private const val SERIES = """{"granularity":"DAY","from":"2027-01-01","to":"2027-01-31","buckets":[],
    "totals":$NONE,"opening":$NONE}"""
private const val CATEGORIES = """{"from":"2027-01-01","to":"2027-01-31","kind":"EXPENSE","rows":[]}"""
private const val ACCOUNTS = """{"asOf":"2027-01-31","balances":[]}"""
private const val WEEKDAYS = """{"from":"2027-01-01","to":"2027-01-31","weekdays":[],"perDay":$NONE}"""

private val SUMMARY = setOf(
    Chart.CashFlow(JANUARY),
    Chart.SixMonths(JANUARY),
    Chart.Balance(JANUARY),
    Chart.Categories(JANUARY, Kind.EXPENSE),
    Chart.Accounts(JANUARY),
    Chart.Weekdays(JANUARY),
)

private fun HttpRequestData.endpoint() = url.encodedPath.substringAfter("/statistics/")

internal fun statisticsBody(request: HttpRequestData) = when (request.endpoint()) {
    "cashflow" -> CASH_FLOW
    "balances/series" -> SERIES
    "categories/totals" -> CATEGORIES
    "balances/accounts" -> ACCOUNTS
    else -> WEEKDAYS
}

private typealias Answering = suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData?

class StatisticsFetchTest {
    private val phone = Phone()

    @BeforeTest
    fun pulled() {
        phone.pass()
        answer { null }
    }

    @AfterTest
    fun close() = phone.close()

    // Statistics requests alone are recorded from here on; `instead` answers in place of the usual body.
    private fun answer(instead: Answering) {
        phone.core.requests.clear()
        phone.core.instead = { _, request ->
            if ("/statistics/" in request.url.encodedPath) {
                instead(request) ?: with(phone.core) { answered(statisticsBody(request)) }
            } else {
                null
            }
        }
    }

    private fun refresh(charts: Set<Chart> = SUMMARY, filter: StatisticsFilter = StatisticsFilter()) =
        runBlocking { phone.statistics.refresh(W1, filter, charts) }

    private fun asked() = phone.core.requests.map { it.endpoint() }.sorted()

    private fun held() = phone.database { heldStatistics("w1") }

    private fun bodyOf(endpoint: Endpoint) = phone.database {
        val request = heldStatistics("w1").single { it.request.endpoint == endpoint }.request
        cachedAnswerQueries.answer("w1", request.key).executeAsOne().body
    }

    private fun parameters(chart: Chart, filter: StatisticsFilter = StatisticsFilter(setOf(AccountId("card")))): String {
        phone.core.requests.clear()
        assertNull(refresh(setOf(chart), filter))
        val url = phone.core.requests.single().url
        val query = url.parameters.entries().map { "${it.key}=${it.value.joinToString(",")}" }.sorted()
        return "${url.encodedPath.removePrefix("/api/v1/")}?${query.joinToString("&")}"
    }

    @Test
    fun `each chart is asked for with its own path and parameters`() {
        val zone = "timeZone=Europe/Helsinki"
        val days = "from=2027-01-01"
        val to = "to=2027-01-31"

        assertEquals(
            "${STATISTICS}cashflow?accountIds=card&$days&granularity=MONTH&includeArchived=true&includeTransfers=true" +
                "&targetCurrency=EUR&$zone&$to",
            parameters(Chart.CashFlow(JANUARY)),
        )
        assertEquals(
            "${STATISTICS}cashflow?accountIds=card&from=2026-08-01&granularity=MONTH&includeArchived=true" +
                "&includeTransfers=true&targetCurrency=EUR&$zone&$to",
            parameters(Chart.SixMonths(JANUARY)),
        )
        assertEquals(
            "${STATISTICS}cashflow?accountIds=card&$days&granularity=DAY&includeArchived=true&includeTransfers=false" +
                "&targetCurrency=EUR&$zone&$to",
            parameters(Chart.Days(JANUARY)),
        )
        assertEquals(
            "${STATISTICS}balances/series?accountIds=card&$days&granularity=DAY&includeArchived=true" +
                "&targetCurrency=EUR&$zone&$to",
            parameters(Chart.Balance(JANUARY)),
        )
        assertEquals(
            "${STATISTICS}categories/totals?accountIds=card&$days&includeArchived=true&kind=EXPENSE" +
                "&targetCurrency=EUR&$zone&$to",
            parameters(Chart.Categories(JANUARY, Kind.EXPENSE)),
        )
        assertEquals(
            "${STATISTICS}balances/accounts?asOf=2027-01-31&includeArchived=true&since=2027-01-01&$zone",
            parameters(Chart.Accounts(JANUARY)),
        )
        // Since nothing an account's change would only repeat its balance.
        assertEquals(
            "${STATISTICS}balances/accounts?asOf=2027-02-03&includeArchived=true&$zone",
            parameters(Chart.Accounts(Period.AllTime)),
        )
        assertEquals(
            "${STATISTICS}weekdays?accountIds=card&$days&includeArchived=true&targetCurrency=EUR&$zone&$to",
            parameters(Chart.Weekdays(JANUARY)),
        )
        assertEquals(
            "${STATISTICS}balances/series?granularity=MONTH&includeArchived=true&targetCurrency=EUR&$zone&to=2027-02-03",
            parameters(Chart.Balance(Period.AllTime), StatisticsFilter()),
        )
    }

    @Test
    fun `what arrives is what the screens read`() {
        assertNull(refresh())

        assertEquals(6, held().size)
        assertNotNull(runBlocking { phone.statistics.balance(W1, JANUARY, StatisticsFilter()).first() })
    }

    @Test
    fun `the body is kept as Core sent it`() {
        val sent = """{"asOf":"2027-01-31","balances":[],"addedLater":1.50}"""
        answer { with(phone.core) { answered(sent) } }

        assertNull(refresh(setOf(Chart.Accounts(JANUARY))))

        assertEquals(sent, bodyOf(Endpoint.ACCOUNTS))
    }

    @Test
    fun `a fresh answer is not asked for again`() {
        refresh()
        phone.core.requests.clear()

        assertNull(refresh())

        assertEquals(emptyList(), asked())
    }

    @Test
    fun `a new day or a later pull asks again`() {
        val chart = setOf(Chart.Accounts(JANUARY))
        refresh(chart)

        phone.now = Instant.parse("2027-02-04T07:00:00Z")
        phone.clock.today.value = LocalDate(2027, 2, 4)
        refresh(chart)
        assertEquals(2, phone.core.requests.size)

        phone.now += 1.minutes
        phone.database { workspaceQueries.setPulled(1, null, "2027-02-04", phone.now.epochSeconds * 1_000_000, "w1") }
        refresh(chart)
        assertEquals(3, phone.core.requests.size)
    }

    @Test
    fun `a pull committing during a request leaves the answer stale, dated when it was asked`() {
        val sentAt = phone.now
        answer {
            phone.now += 1.minutes
            phone.database { workspaceQueries.setPulled(1, null, "2027-02-03", phone.now.epochSeconds * 1_000_000, "w1") }
            null
        }
        val chart = setOf(Chart.Accounts(JANUARY))

        assertNull(refresh(chart))
        assertEquals(sentAt, held().single().at)

        answer { null }
        refresh(chart)
        assertEquals(1, phone.core.requests.size)
    }

    @Test
    fun `one failure does not lose the others`() {
        answer { if (it.endpoint() == "balances/series") with(phone.core) { refusal(500, "") } else null }

        assertEquals(Stopped.Unavailable(500), refresh())

        assertEquals(5, held().size)
    }

    @Test
    fun `a chart Core refuses does not hide the others`() {
        answer { if (it.endpoint() == "categories/totals") with(phone.core) { refusal(400, "INVALID") } else null }

        assertEquals(Stopped.Unavailable(400), refresh())

        assertEquals(5, held().size)
    }

    @Test
    fun `the reason that matters most is told`() {
        answer {
            with(phone.core) {
                when (it.endpoint()) {
                    "balances/series" -> refusal(500, "")
                    "weekdays" -> refusal(403, "")
                    else -> null
                }
            }
        }

        assertEquals(Stopped.NoAccess(403), refresh())
    }

    @Test
    fun `without a network nothing is lost and the reason is told`() {
        answer { throw IOException("no network") }

        assertEquals(Stopped.Offline, refresh())
        assertEquals(emptyList(), held())

        phone.tokens.fails = true
        assertEquals(Stopped.Offline, refresh())
    }

    @Test
    fun `a 401 has the token renewed and the request sent once more`() {
        val chart = setOf(Chart.Accounts(JANUARY))
        answer { if (phone.core.requests.size == 1) with(phone.core) { refusal(401, "") } else null }

        assertNull(refresh(chart))

        assertEquals(listOf("token-1"), phone.tokens.refused)
        assertEquals(2, phone.core.requests.size)
    }

    @Test
    fun `a second 401 needs a sign-in, as no token does`() {
        answer { with(phone.core) { refusal(401, "") } }
        assertEquals(Stopped.SignInNeeded, refresh())

        phone.tokens.token = null
        assertEquals(Stopped.SignInNeeded, refresh())
    }

    @Test
    fun `an unreadable body keeps the old answer`() {
        val chart = setOf(Chart.Accounts(JANUARY))
        refresh(chart)
        phone.now += 1.minutes
        phone.database { workspaceQueries.setPulled(1, null, "2027-02-03", phone.now.epochSeconds * 1_000_000, "w1") }
        answer { with(phone.core) { answered("""{"asOf":"2027-01-31"}""") } }

        assertEquals(Stopped.AppOutdated, refresh(chart))

        assertEquals(ACCOUNTS, bodyOf(Endpoint.ACCOUNTS))
    }

    // Holds every statistics request until the returned gate is opened.
    private fun gate(then: Answering = { null }): CompletableDeferred<Unit> {
        val gate = CompletableDeferred<Unit>()
        answer {
            gate.await()
            then(it)
        }
        return gate
    }

    private suspend fun requests(count: Int) = withTimeout(5_000) { while (phone.core.requests.size < count) delay(5) }

    @Test
    fun `a refresh given up cancels its requests`(): Unit = runBlocking {
        val cancelled = AtomicInteger()
        val gate = CompletableDeferred<Unit>()
        answer {
            try {
                gate.await()
            } catch (e: CancellationException) {
                cancelled.incrementAndGet()
                throw e
            }
            null
        }

        val refreshing = launch(Dispatchers.Default) { phone.statistics.refresh(W1, StatisticsFilter(), SUMMARY) }
        requests(4)
        refreshing.cancelAndJoin()

        withTimeout(5_000) { while (cancelled.get() < 4) delay(5) }
        assertEquals(4, phone.core.requests.size)
        assertEquals(emptyList(), held())
    }

    @Test
    fun `no more than four are asked at once`(): Unit = runBlocking {
        val gate = gate()

        val refreshing = async(Dispatchers.Default) { phone.statistics.refresh(W1, StatisticsFilter(), SUMMARY) }
        requests(4)
        // With no permit left a fifth cannot be on its way.
        assertEquals(0, phone.permits.availablePermits)
        assertEquals(4, phone.core.requests.size)
        gate.complete(Unit)

        assertNull(refreshing.await())
        assertEquals(6, phone.core.requests.size)
    }

    @Test
    fun `without a network the charts still waiting are not asked for`(): Unit = runBlocking {
        val gate = gate { throw IOException("no network") }

        val refreshing = async(Dispatchers.Default) { phone.statistics.refresh(W1, StatisticsFilter(), SUMMARY) }
        requests(4)
        gate.complete(Unit)

        assertEquals(Stopped.Offline, refreshing.await())
        assertEquals(4, phone.core.requests.size)
    }

    @Test
    fun `without a sign-in the charts still waiting are not asked for`(): Unit = runBlocking {
        val gate = gate { with(phone.core) { refusal(401, "") } }

        val refreshing = async(Dispatchers.Default) { phone.statistics.refresh(W1, StatisticsFilter(), SUMMARY) }
        requests(4)
        gate.complete(Unit)

        assertEquals(Stopped.SignInNeeded, refreshing.await())
        // Each of the four is sent again with a renewed token, and no other.
        assertEquals(8, phone.core.requests.size)
    }

    // The older request is answered last.
    @Test
    fun `an older answer never replaces a newer one`(): Unit = runBlocking {
        val chart = setOf(Chart.Accounts(JANUARY))
        val gates = listOf(CompletableDeferred<Unit>(), CompletableDeferred())
        val calls = AtomicInteger()
        answer {
            val call = calls.getAndIncrement()
            gates[call].await()
            with(phone.core) { answered("""{"asOf":"2027-01-31","balances":[],"call":$call}""") }
        }

        val older = async(Dispatchers.Default) { phone.statistics.refresh(W1, StatisticsFilter(), chart) }
        requests(1)
        phone.now += 1.minutes
        phone.database { workspaceQueries.setPulled(1, null, "2027-02-03", phone.now.epochSeconds * 1_000_000, "w1") }
        val newer = async(Dispatchers.Default) { phone.statistics.refresh(W1, StatisticsFilter(), chart) }
        requests(2)
        gates[1].complete(Unit)
        assertNull(newer.await())
        gates[0].complete(Unit)
        assertNull(older.await())

        assertTrue(""""call":1""" in bodyOf(Endpoint.ACCOUNTS))
        assertEquals(phone.now, held().single().at)
    }

    @Test
    fun `a clock set back does not keep the old answer for good`() {
        val chart = setOf(Chart.Accounts(JANUARY))
        phone.now = Instant.parse("2027-02-03T12:00:00Z")
        refresh(chart)

        phone.now = Instant.parse("2027-02-03T08:00:00Z")
        refresh(chart)

        assertEquals(phone.now, held().single().at)
    }

    @Test
    fun `the day asked for is the clock's, not one still to be told of midnight`() {
        phone.now = Instant.parse("2027-02-04T07:00:00Z")

        refresh(setOf(Chart.Accounts(Period.Month(YearMonth(2027, 2)))))

        assertEquals("2027-02-04", phone.core.requests.single().url.parameters["asOf"])
    }

    @Test
    fun `a request still waiting at midnight asks for the new day`(): Unit = runBlocking {
        val gate = gate()
        val february = Period.Month(YearMonth(2027, 2))
        val charts = setOf(
            Chart.CashFlow(february),
            Chart.SixMonths(february),
            Chart.Balance(february),
            Chart.Categories(february, Kind.EXPENSE),
            Chart.Accounts(february),
            Chart.Weekdays(february),
        )

        val refreshing = async(Dispatchers.Default) { phone.statistics.refresh(W1, StatisticsFilter(), charts) }
        requests(4)
        phone.now = Instant.parse("2027-02-04T07:00:00Z")
        gate.complete(Unit)
        assertNull(refreshing.await())

        val days = phone.core.requests.map { it.url.parameters["to"] ?: it.url.parameters["asOf"] }
        assertEquals(List(4) { "2027-02-03" } + List(2) { "2027-02-04" }, days.sortedBy { it })
    }

    @Test
    fun `an answer asked for before midnight and sent after it is not fresh`() {
        val chart = setOf(Chart.Accounts(Period.Month(YearMonth(2027, 2))))
        // Midnight in Helsinki passes while the token is renewed.
        phone.now = Instant.parse("2027-02-03T21:59:59Z")
        phone.tokens.whileRead = { phone.now = Instant.parse("2027-02-03T22:00:01Z") }
        refresh(chart)

        phone.tokens.whileRead = {}
        refresh(chart)

        assertEquals(listOf("2027-02-03", "2027-02-04"), phone.core.requests.map { it.url.parameters["asOf"] })
    }

    @Test
    fun `a user changing while the token is read stops the refresh`() {
        phone.tokens.whileRead = { phone.session.state.value = signedIn("u2") }
        assertEquals(Stopped.AnotherUser, refresh(setOf(Chart.Accounts(JANUARY))))

        phone.session.state.value = signedIn()
        phone.tokens.whileRead = { phone.session.state.value = SessionState.SignedOut }
        assertEquals(Stopped.SignInNeeded, refresh(setOf(Chart.Accounts(JANUARY))))

        assertEquals(emptyList(), asked())
    }

    @Test
    fun `several accounts are asked for in one request`() {
        assertEquals(
            "${STATISTICS}cashflow?accountIds=card,cash&from=2027-01-01&granularity=MONTH&includeArchived=true" +
                "&includeTransfers=false&targetCurrency=EUR&timeZone=Europe/Helsinki&to=2027-01-31",
            parameters(Chart.CashFlow(JANUARY), StatisticsFilter(setOf(AccountId("cash"), AccountId("card")))),
        )
    }

    @Test
    fun `a workspace gone from Core's list is not asked about`() {
        phone.database { workspaceQueries.setGone("w1") }

        assertNull(refresh())

        assertEquals(emptyList(), asked())
    }

    @Test
    fun `an answer for a workspace gone meanwhile writes nothing`() {
        assertNull(duringARequest { phone.store.current()!!.write { workspaceQueries.setGone("w1") } })

        assertEquals(emptyList(), held())
    }

    private fun duringARequest(change: suspend () -> Unit): Stopped? = runBlocking {
        val gate = gate()
        val refreshing = async(Dispatchers.Default) {
            phone.statistics.refresh(W1, StatisticsFilter(), setOf(Chart.Accounts(JANUARY)))
        }
        requests(1)
        change()
        gate.complete(Unit)
        refreshing.await()
    }

    @Test
    fun `an answer that outlives a sign-out writes nothing`() {
        assertEquals(Stopped.SignInNeeded, duringARequest { phone.session.state.value = SessionState.SignedOut })

        phone.session.state.value = signedIn()
        assertEquals(emptyList(), held())
    }

    @Test
    fun `an answer for one user writes nothing to another`() {
        assertEquals(Stopped.AnotherUser, duringARequest { phone.session.state.value = signedIn("u2") })

        assertEquals(emptyList(), held())
    }

    @Test
    fun `an answer that outlives the local copy writes nothing`() {
        assertEquals(Stopped.SignInNeeded, duringARequest { phone.store.erase() })

        assertEquals(false, phone.files.file(USER).exists())
    }

    @Test
    fun `an answer that outlives its workspace writes nothing`() {
        assertNull(duringARequest { phone.store.current()!!.write { workspaceQueries.deleteById("w1") } })

        assertEquals(emptyList(), held())
    }

    @Test
    fun `before the first pull nothing is asked`() {
        phone.database { workspaceQueries.setPulled(null, null, null, null, "w1") }

        assertNull(refresh())

        assertEquals(emptyList(), asked())
    }

    @Test
    fun `an archived workspace still reads`() {
        phone.database { workspaceQueries.updateListed(0, "Personal", "ARCHIVED", "EUR", 1, null, "w1") }

        assertNull(refresh())

        assertEquals(6, asked().size)
    }

    @Test
    fun `a period not begun asks nothing`() {
        assertNull(refresh(setOf(Chart.CashFlow(Period.Month(YearMonth(2027, 3))))))

        assertEquals(emptyList(), asked())
    }
}
