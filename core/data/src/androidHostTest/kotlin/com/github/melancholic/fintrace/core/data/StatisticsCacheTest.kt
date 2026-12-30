package com.github.melancholic.fintrace.core.data

import com.github.melancholic.fintrace.core.api.contract.Granularity
import com.github.melancholic.fintrace.core.data.db.Workspace
import com.github.melancholic.fintrace.core.domain.AccountId
import com.github.melancholic.fintrace.core.domain.Kind
import com.github.melancholic.fintrace.core.domain.Period
import com.github.melancholic.fintrace.core.domain.StatisticsFilter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.YearMonth
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Instant

private val MONTH = Period.Month(YearMonth(2027, 2))
private val NOW = Instant.parse("2027-02-03T12:00:00Z")
private const val MEGABYTE = 1024 * 1024

private fun request(
    period: Period = MONTH,
    endpoint: Endpoint = Endpoint.CASH_FLOW,
    currency: String = "EUR",
    accounts: Set<AccountId> = emptySet(),
    granularity: Granularity? = null,
    kind: Kind? = null,
    includeTransfers: Boolean? = null,
) = StatisticsRequest(endpoint, Span.of(period), currency, accounts, granularity, kind, includeTransfers)

private fun month(number: Int) = request(Period.Month(YearMonth(2027, number)))

private fun accounts(vararg ids: String) = ids.map(::AccountId).toSet()

class StatisticsCacheTest {
    private val files = TestFiles()
    private val scope = CoroutineScope(Dispatchers.Default)
    private val store = LocalStore(files, TestSession(), scope)
    private var now = NOW
    private val cache = StatisticsCache(
        store,
        object : Clock {
            override fun now() = now
        },
        { TimeZone.UTC },
    )

    @AfterTest
    fun close() {
        scope.cancel()
        files.clear()
    }

    private fun <T> onFile(block: suspend (LocalFile) -> T): T = runBlocking { block(store.current()!!) }

    private fun keep(
        request: StatisticsRequest,
        body: String = "body",
        at: Instant = NOW,
        workspace: String = "w1"
    ) = onFile { cache.keep(it, workspace, request, body, at) }

    private fun held(workspace: String = "w1") = onFile { file ->
        file.read { heldStatistics(workspace) }.map { it.request }.toSet()
    }

    private fun workspace(pulledAt: Long?) = onFile { file ->
        file.write { workspaceQueries.insertRow(Workspace("w1", 0, "Home", "ACTIVE", "EUR", 1, null, 1, null, null, pulledAt, 0)) }
    }

    private fun read(request: StatisticsRequest) = runBlocking { cache.watch("w1", { request }) { it }.first() }

    @Test
    fun `the key is written in one order`() = assertEquals(
        "statistics/cashflow?from=2027-02-01&to=2027-02-28&granularity=DAY&includeTransfers=true&targetCurrency=EUR&accountIds=a1",
        request(accounts = accounts("a1"), granularity = Granularity.DAY, includeTransfers = true).key,
    )

    @Test
    fun `the order accounts were picked in does not matter`() =
        assertEquals(request(accounts = accounts("a1", "a2")).key, request(accounts = accounts("a2", "a1")).key)

    @Test
    fun `a running period keeps its key the next day`() {
        val day = LocalDate(2027, 2, 3)
        val next = LocalDate(2027, 2, 4)

        listOf(MONTH, Period.Year(2027), Period.AllTime).forEach {
            assertEquals(Span.sixMonths(it, day), Span.sixMonths(it, next))
        }
        assertEquals(Span.Days(LocalDate(2027, 2, 1), LocalDate(2027, 2, 28)), Span.of(MONTH))
        assertEquals(Span.AllTime, Span.of(Period.AllTime))
    }

    @Test
    fun `six months are kept by their last one, none for a period not begun`() {
        val today = LocalDate(2027, 2, 3)

        assertEquals(Span.Months(YearMonth(2027, 2)), Span.sixMonths(Period.Year(2027), today))
        assertEquals(Span.Months(YearMonth(2026, 12)), Span.sixMonths(Period.Year(2026), today))
        assertNull(Span.sixMonths(Period.Month(YearMonth(2027, 3)), today))
    }

    @Test
    fun `whatever tells two requests apart changes the key`() {
        val requests = listOf(
            request(),
            request(Period.Month(YearMonth(2027, 3))),
            request(Period.Year(2027)),
            request(Period.AllTime),
            request().copy(span = Span.Months(YearMonth(2027, 2))),
            request(endpoint = Endpoint.SERIES),
            request(endpoint = Endpoint.CATEGORIES),
            request(endpoint = Endpoint.ACCOUNTS),
            request(endpoint = Endpoint.WEEKDAYS),
            request(currency = "USD"),
            request(accounts = accounts("a1")),
            request(accounts = accounts("a2")),
            request(accounts = accounts("a1", "a2")),
            request(granularity = Granularity.DAY),
            request(granularity = Granularity.MONTH),
            request(kind = Kind.INCOME),
            request(kind = Kind.EXPENSE),
            request(includeTransfers = true),
            request(includeTransfers = false),
        )

        assertEquals(requests.size, requests.map { it.key }.toSet().size)
        requests.forEach { assertEquals(it, StatisticsRequest.parse(it.key)) }
    }

    @Test
    fun `a filter without a currency takes the workspace's`() {
        workspace(pulledAt = null)

        onFile { file ->
            assertEquals("EUR", file.read { currencyOf("w1", StatisticsFilter()) })
            assertEquals("USD", file.read { currencyOf("w1", StatisticsFilter(currency = "USD")) })
            assertNull(file.read { currencyOf("w2", StatisticsFilter()) })
        }
    }

    @Test
    fun `an answer is read with the time it was fetched`() {
        assertNull(read(request()))

        keep(request())

        assertEquals("body", read(request())!!.value)
        assertEquals(NOW, read(request())!!.at)
    }

    @Test
    fun `an answer this version cannot read is none`() {
        keep(request())

        assertNull(runBlocking { cache.watch("w1", { request() }) { error("unreadable") }.first() })
    }

    @Test
    fun `no request is no answer`() = assertNull(runBlocking { cache.watch("w1", { null }) { it }.first() })

    @Test
    fun `a newer answer follows the first`(): Unit = runBlocking {
        val file = store.current()!!
        cache.keep(file, "w1", request(), "first", NOW)
        val seen = Channel<String?>(Channel.UNLIMITED)
        val watching = launch(Dispatchers.Default) { cache.watch("w1", { request() }) { it }.collect { seen.send(it?.value) } }

        withTimeout(5_000) {
            assertEquals("first", seen.receive())
            async { cache.keep(file, "w1", request(), "second", NOW.plus(kotlin.time.Duration.parse("1s"))) }.await()
            assertEquals("second", seen.receive())
        }
        watching.cancel()
    }

    private fun fresh() = onFile { cache.isFresh(it, "w1", request()) }

    @Test
    fun `an answer never fetched is not fresh`() = assertFalse(fresh())

    @Test
    fun `an answer is fresh from the last pull on`() {
        val pulled = Instant.parse("2027-02-03T10:00:00Z")
        workspace(pulled.epochSeconds * 1_000_000)

        keep(request(), at = pulled)
        assertTrue(fresh())

        keep(request(), at = Instant.fromEpochSeconds(pulled.epochSeconds - 1, 999_999_000))
        assertFalse(fresh())
    }

    @Test
    fun `an answer of yesterday is not fresh`() {
        workspace(pulledAt = null)

        keep(request(), at = Instant.parse("2027-02-03T00:00:00Z"))
        assertTrue(fresh())

        keep(request(), at = Instant.parse("2027-02-02T23:59:59Z"))
        assertFalse(fresh())
    }

    @Test
    fun `the day is the phone's, not UTC's`() {
        val ahead = StatisticsCache(
            store,
            object : Clock {
                override fun now() = NOW
            },
            { TimeZone.of("UTC+14") }
        )
        keep(request(), at = Instant.parse("2027-02-03T09:00:00Z"))

        assertTrue(fresh())
        assertFalse(onFile { ahead.isFresh(it, "w1", request()) })
    }

    @Test
    fun `an answer from the future is not fresh`() {
        keep(request(), at = NOW)
        assertTrue(fresh())

        now = Instant.parse("2027-02-03T11:59:59Z")
        assertFalse(fresh())
    }

    @Test
    fun `over the limit the oldest fetched go first`() {
        val body = "x".repeat(2 * MEGABYTE)
        // Kept out of order: the age is what counts.
        listOf(3 to 3, 1 to 1, 4 to 4, 2 to 2).forEach { (number, second) ->
            keep(month(number), body, Instant.fromEpochSeconds(second.toLong()))
        }
        assertEquals(setOf(month(1), month(2), month(3), month(4)), held())

        keep(month(5), body, Instant.fromEpochSeconds(5), workspace = "w2")

        assertEquals(setOf(month(2), month(3), month(4)), held())
        assertEquals(setOf(month(5)), held("w2"))
    }

    @Test
    fun `the answer just written stays, however old it looks`() {
        val body = "x".repeat(2 * MEGABYTE)
        (1..4).forEach { keep(month(it), body, Instant.fromEpochSeconds(it + 10L)) }

        keep(month(5), body, Instant.fromEpochSeconds(1))

        assertEquals(setOf(month(2), month(3), month(4), month(5)), held())
    }

    @Test
    fun `no other row is pruned`() {
        val body = "x".repeat(2 * MEGABYTE)
        onFile { file ->
            file.write {
                keepTotals("w1", "asOf=x", body, 1)
                mark("w1", 1)
            }
        }

        (1..6).forEach { keep(month(it), body, Instant.fromEpochSeconds(it.toLong() + 10)) }

        onFile { file ->
            file.read {
                assertEquals(body, cachedAnswerQueries.latest("w1", "balances/currencies?%").executeAsOne().body)
                assertEquals(1, cachedAnswerQueries.ofRequest("import-block").executeAsList().size)
            }
        }
        assertEquals((3..6).map(::month).toSet(), held())
    }

    @Test
    fun `the totals and the statistics leave each other's rows`() {
        keep(request(endpoint = Endpoint.SERIES))
        onFile { file -> file.write { keepTotals("w1", "asOf=x", "totals", 1) } }
        keep(request())

        assertEquals(setOf(request(), request(endpoint = Endpoint.SERIES)), held())
        assertEquals(
            "totals",
            onFile { file ->
                file.read { cachedAnswerQueries.latest("w1", "balances/currencies?%").executeAsOne().body }
            }
        )
    }

    @Test
    fun `a body too large is refused and the old one kept`() {
        assertTrue(keep(request(), "x".repeat(2 * MEGABYTE)))
        // Two bytes each: under the limit in characters, over it in bytes.
        assertFalse(keep(request(), "é".repeat(MEGABYTE + 1), NOW.plus(kotlin.time.Duration.parse("1s"))))

        val kept = read(request())!!
        assertEquals(NOW, kept.at)
        assertNotEquals('é', kept.value.first())
    }
}
