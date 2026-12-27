package com.github.melancholic.fintrace.core.data

import com.github.melancholic.fintrace.core.data.db.Queued_write
import com.github.melancholic.fintrace.core.domain.AccountId
import com.github.melancholic.fintrace.core.domain.Amount
import com.github.melancholic.fintrace.core.domain.Balance
import com.github.melancholic.fintrace.core.domain.Money
import com.github.melancholic.fintrace.core.domain.Operation
import com.github.melancholic.fintrace.core.domain.Stopped
import com.github.melancholic.fintrace.core.domain.SyncState
import com.github.melancholic.fintrace.core.domain.Transfer
import com.github.melancholic.fintrace.core.domain.WorkspaceId
import com.github.melancholic.fintrace.core.domain.WorkspaceStatus
import com.github.melancholic.fintrace.core.domain.Write
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.LocalDate
import java.io.IOException
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

// users/current and the list.
private const val EVERY_PASS = 2

class CorePullTest {
    private val phone = Phone()
    private val core = phone.core

    @AfterTest
    fun close() = phone.close()

    private fun change(workspace: FakeWorkspace = core.workspace()) = with(workspace) {
        version++
        touchedAt = "2027-02-03T08:00:0${version}Z"
        accounts = listOf("card" to "Card at home")
        balances = mapOf("card" to "400")
        anchors = emptyMap()
        feed = listOf(operationJson("o2", amount = "30"))
        total = "400"
    }

    private fun names(workspace: String = "w1") = phone.seen(workspace).accounts.map { it.name }

    private fun ids(workspace: String = "w1") = phone.seen(workspace).feed.items.map {
        when (it) {
            is Operation -> it.id.value
            is Transfer -> it.id.value
            else -> error("not in a workspace's feed")
        }
    }

    @Test
    fun `a first pull holds what the screens show`() {
        assertNull(phone.pass())

        val seen = phone.seen()
        assertEquals(listOf("Card", "Cash"), seen.accounts.map { it.name })
        assertEquals(Balance(Amount(5_000_000), estimated = false, waiting = 0), seen.accounts[0].balance)
        assertEquals(Amount(1_005_000), seen.accounts[1].balance.amount)
        assertEquals(listOf("Expenses", "Groceries"), seen.categories)
        assertEquals(listOf("o1", "t1"), ids())
        assertEquals(listOf(Amount(5_700_000), Amount(505_000)), seen.recorded.map { it.value })
        assertEquals(listOf(Money(Amount(6_005_000), "EUR")), seen.totals?.value?.byCurrency)
        assertEquals("2027-02-03T07:00:00Z", phone.workspaces().single().pulledAt.toString())
    }

    @Test
    fun `every request carries the token and the edge's secret, for today in the phone's zone`() {
        phone.pass()

        assertTrue(core.requests.all { it.headers[HttpHeaders.Authorization] == "Bearer token-1" })
        assertTrue(core.requests.all { it.headers["CF-Access-Client-Id"] == "id" })
        val balances = core.requests.first { it.url.encodedPath.endsWith("balances/accounts") }.url.parameters
        assertEquals("2027-02-03", balances["asOf"])
        assertEquals("Europe/Helsinki", balances["timeZone"])
    }

    @Test
    fun `an unchanged workspace makes no detail request`() {
        phone.pass()
        core.requests.clear()

        assertNull(phone.pass())

        assertEquals(listOf("users/current", "workspaces"), core.paths)
    }

    @Test
    fun `a changed workspace is replaced whole, removed rows included`() {
        phone.pass()
        change()

        assertNull(phone.pass())

        assertEquals(listOf("Card at home"), names())
        assertEquals(listOf("o2"), ids())
        assertTrue(phone.seen().recorded.isEmpty())
        assertEquals(Amount(4_000_000), phone.seen().accounts.single().balance.amount)
    }

    @Test
    fun `either half of the pair alone asks for a pull`() {
        phone.pass()
        core.requests.clear()
        core.workspace().touchedAt = "2027-02-03T08:00:00Z"
        phone.pass()
        assertTrue(core.requests.size > EVERY_PASS)

        core.requests.clear()
        core.workspace().version++
        phone.pass()
        assertTrue(core.requests.size > EVERY_PASS)
    }

    @Test
    fun `a pull cut at each request leaves the old copy`() {
        phone.pass()
        val old = phone.seen()
        change()
        // As many as a whole pull of the changed workspace makes.
        val count = Phone().use {
            change(it.core.workspace())
            it.pass()
            it.core.requests.size
        }

        for (cut in 0 until count) {
            core.requests.clear()
            core.instead = { index, _ -> if (index == cut) throw IOException("cut") else null }

            assertEquals(Stopped.Offline, phone.pass(), "request $cut")
            assertEquals(old, phone.seen(), "request $cut")
        }
        assertEquals(EVERY_PASS + 6, count)

        core.instead = null
        assertNull(phone.pass())
        assertEquals(listOf("o2"), ids())
    }

    private fun assertStops(
        expected: Stopped,
        status: Int,
        type: String = "text/html"
    ) {
        phone.pass()
        val old = phone.seen()
        change()
        for (at in listOf(0, EVERY_PASS + 1)) {
            core.requests.clear()
            core.instead = { index, _ ->
                if (index < at) {
                    null
                } else {
                    respond("<html>no</html>", HttpStatusCode.fromValue(status), headersOf(HttpHeaders.ContentType, type))
                }
            }

            assertEquals(expected, phone.pass(), "from request $at")
            assertEquals(old, phone.seen(), "from request $at")
        }
    }

    @Test
    fun `an edge's 403 page is no access`() = assertStops(Stopped.NoAccess(403), 403)

    @Test
    fun `a limit is unavailability`() = assertStops(Stopped.Unavailable(429), 429)

    @Test
    fun `a gateway's failure is unavailability`() = assertStops(Stopped.Unavailable(502), 502)

    @Test
    fun `a page in place of an answer is unavailability`() = assertStops(Stopped.Unavailable(200), 200)

    @Test
    fun `a 401 asks for a sign-in after one renewal`() {
        assertStops(Stopped.SignInNeeded, 401)

        assertEquals(listOf("token-1", "token-2"), phone.tokens.refused)
    }

    @Test
    fun `a 401 that a renewed token cures is not seen`() {
        core.instead = { _, request ->
            if (request.headers[HttpHeaders.Authorization] == "Bearer token-1") {
                respond("", HttpStatusCode.Unauthorized)
            } else {
                null
            }
        }

        assertNull(phone.pass())
    }

    @Test
    fun `a timeout is being offline`() {
        core.instead = { _, request -> throw HttpRequestTimeoutException(request) }

        assertEquals(Stopped.Offline, phone.pass())
        assertTrue(phone.workspaces().isEmpty())
    }

    @Test
    fun `without a token nothing is asked`() {
        phone.tokens.token = null
        assertEquals(Stopped.SignInNeeded, phone.pass())

        phone.tokens.fails = true
        assertEquals(Stopped.Offline, phone.pass())

        assertTrue(core.requests.isEmpty())
    }

    @Test
    fun `cancellation is not an outcome`() {
        core.instead = { _, _ -> throw CancellationException("stop") }

        assertFailsWith<CancellationException> { phone.pass() }
    }

    private fun list() = runBlocking { phone.ledger.workspaceList().first() }

    @Test
    fun `an empty list is told apart from one never fetched, also after a restart`() {
        core.workspaces.clear()
        core.instead = { index, _ -> if (index == 1) throw IOException("no network") else null }
        phone.pass()
        assertNull(list())

        core.instead = null
        phone.pass()

        assertEquals(emptyList(), list())
        val again = LocalStore(phone.files, phone.session, phone.scope)
        assertEquals(emptyList(), runBlocking { LocalLedger(again, phone.clock).workspaceList().first() })
    }

    @Test
    fun `another user's token writes nothing`() {
        core.user = "u2"

        assertEquals(Stopped.AnotherUser, phone.pass())

        assertEquals(1, core.requests.size)
        assertTrue(phone.workspaces().isEmpty())
        assertNull(phone.database { ownerQueries.read().executeAsOneOrNull() })
    }

    @Test
    fun `another user signing in during a pull gets nothing into the first one's file`() {
        core.instead = { index, _ ->
            if (index == EVERY_PASS + 1) phone.session.state.value = signedIn("u2")
            null
        }

        assertEquals(Stopped.AnotherUser, phone.pass())

        phone.session.state.value = signedIn()
        assertTrue(phone.seen().accounts.isEmpty())
    }

    @Test
    fun `a new day refreshes balances and totals alone`() {
        phone.pass()
        core.requests.clear()
        phone.clock.today.value = LocalDate(2027, 2, 4)
        core.workspace().balances = mapOf("card" to "450", "cash" to "100.5")
        core.workspace().total = "550.5"

        assertNull(phone.pass())

        assertEquals(
            listOf("workspaces/w1/statistics/balances/accounts", "workspaces/w1/statistics/balances/currencies"),
            core.paths.drop(EVERY_PASS),
        )
        assertEquals(Balance(Amount(4_500_000), estimated = false, waiting = 0), phone.seen().accounts[0].balance)
        assertEquals(Amount(5_505_000), phone.seen().totals!!.value.byCurrency.single().amount)
    }

    @Test
    fun `a workspace off the list is deleted`() {
        core.workspaces += FakeWorkspace("w2")
        phone.pass()
        core.workspaces.removeAt(1)

        assertNull(phone.pass())

        assertEquals(listOf("w1"), phone.workspaces().map { it.id.value })
        assertTrue(phone.seen("w2").feed.items.isEmpty())
        assertNull(phone.seen("w2").totals)
        assertEquals(2, phone.seen("w1").accounts.size)
    }

    private fun queue(state: String, workspace: String = "w1") = phone.database {
        val write = Write.CreateAccount(AccountId("a9"), "Savings", "EUR", null, null).stored()
        queuedWriteQueries.insertRow(Queued_write(1, workspace, write.type, write.entityId, 1, write.payload, 0, state, null))
    }

    @Test
    fun `a workspace off the list with writes to settle is kept as gone`() {
        phone.pass()
        queue("REFUSED")
        core.workspaces.clear()

        phone.pass()

        assertTrue(phone.workspaces().single().gone)
        assertEquals(listOf("Card", "Cash"), names())
        assertEquals(1, phone.database { queuedWriteQueries.unsettled().executeAsOne() })

        core.workspaces += FakeWorkspace("w1")
        phone.pass()
        assertEquals(false, phone.workspaces().single().gone)
    }

    @Test
    fun `a pull keeps queued writes and their layer, and drops the landed ones`() {
        phone.pass()
        queue("WAITING")
        phone.database {
            queuedWriteQueries.insertRow(Queued_write(2, "w1", "operation.create", "o9", 1, "{}", 0, "LANDED", null))
            rebuild("w1")
        }
        change()
        core.onWrite = { _, _ -> respond("", HttpStatusCode.ServiceUnavailable) }

        assertEquals(Stopped.Unavailable(503), phone.pass())

        assertEquals(listOf("Card at home", "Savings"), names())
        assertEquals(1, phone.database { queuedWriteQueries.unsettled().executeAsOne() })
        assertEquals(1, phone.database { queuedWriteQueries.applicable("w1").executeAsList().size })
    }

    @Test
    fun `an importing workspace is listed and not pulled`() {
        core.workspace().status = "IMPORTING"

        assertNull(phone.pass())

        assertEquals(EVERY_PASS, core.requests.size)
        assertEquals(WorkspaceStatus.IMPORTING, phone.workspaces().single().status)
        assertNull(phone.workspaces().single().pulledAt)
    }

    private fun listOfThree() {
        core.workspaces.clear()
        // The newest is the second here: as text its time sorts before the first's.
        core.workspaces += FakeWorkspace("w1", touchedAt = "2027-02-03T10:00:00+05:00")
        core.workspaces += FakeWorkspace("w2", touchedAt = "2027-02-03T09:00:00Z")
        core.workspaces += FakeWorkspace("w3")
    }

    private fun pulled() = core.paths.filter { it.endsWith("/feed") }.map { it.split("/")[1] }

    private fun reports(): List<SyncState.Progress> = buildList { runBlocking { phone.pull.pass { add(it) } } }

    @Test
    fun `workspaces are pulled by recent use, those never touched last`() {
        listOfThree()
        core.workspaces.add(0, FakeWorkspace("w0"))

        assertNull(phone.pass())

        assertEquals(listOf("w2", "w1", "w0", "w3"), pulled())
    }

    @Test
    fun `the open workspace is pulled first, and one opened during the pass comes next`() {
        listOfThree()
        phone.pass()
        runBlocking { phone.ledger.open(WorkspaceId("w3")) }
        core.workspaces.forEach { it.version++ }
        core.requests.clear()
        core.instead = { _, request ->
            if (request.url.encodedPath.endsWith("w3/feed")) phone.ledger.open(WorkspaceId("w1"))
            null
        }

        assertNull(phone.pass())

        assertEquals(listOf("w3", "w1", "w2"), pulled())
    }

    @Test
    fun `progress counts the workspaces the pass asks Core for`() {
        listOfThree()
        core.workspace("w3").status = "IMPORTING"

        assertEquals(
            listOf(SyncState.Progress(0, 2, WorkspaceId("w2")), SyncState.Progress(1, 2, WorkspaceId("w1"))),
            reports(),
        )
        assertEquals(emptyList(), reports())

        phone.clock.today.value = LocalDate(2027, 2, 4)
        assertEquals(2, reports().size)
    }

    @Test
    fun `a workspace that failed counts as done`() {
        core.workspaces += FakeWorkspace("w2")
        failing(500)

        assertEquals(listOf(0, 1), reports().map { it.done })
    }

    @Test
    fun `a system code added later is none`() {
        core.workspace().rootCode = "\"SAVINGS_ROOT\""

        assertNull(phone.pass())

        assertEquals(listOf("Expenses", "Groceries"), phone.seen().categories)
    }

    private fun assertOutdated(breaking: FakeWorkspace.() -> Unit) {
        core.workspaces += FakeWorkspace("w2")
        phone.pass()
        val old = phone.seen("w1")
        change(core.workspace("w1"))
        core.workspace("w1").breaking()
        change(core.workspace("w2"))

        assertEquals(Stopped.AppOutdated, phone.pass())

        assertEquals(old, phone.seen("w1"))
        assertEquals(listOf("Card at home"), names("w2"))
    }

    @Test
    fun `a kind added later keeps that workspace's old copy alone`() = assertOutdated { categoryKind = "LOAN" }

    @Test
    fun `a feed item added later keeps that workspace's old copy alone`() =
        assertOutdated { feed = listOf("""{"type":"LOAN","cursor":"c","id":"l1"}""") }

    @Test
    fun `a status added later keeps that workspace's old copy alone`() = assertOutdated { status = "FROZEN" }

    @Test
    fun `an amount wider than the phone holds keeps the old copy`() = assertOutdated { balances = mapOf("card" to "999999999999999.9999") }

    @Test
    fun `a workspace deleted between the list and its pull does not stop the others`() {
        core.workspaces += FakeWorkspace("w2")
        core.instead = { _, request ->
            if (request.url.encodedPath.startsWith("/api/v1/workspaces/w1/")) {
                respond(
                    """{"code":"NOT_FOUND"}""",
                    HttpStatusCode.NotFound,
                    headersOf(HttpHeaders.ContentType, "application/problem+json"),
                )
            } else {
                null
            }
        }

        assertEquals(Stopped.Unavailable(404), phone.pass())

        assertEquals(listOf("Card", "Cash"), names("w2"))
    }

    private fun failing(status: Int, workspace: String = "w1") {
        core.instead = { _, request ->
            if (request.url.encodedPath.startsWith("/api/v1/workspaces/$workspace/")) {
                respond("", HttpStatusCode.fromValue(status))
            } else {
                null
            }
        }
    }

    @Test
    fun `a server's failure over one workspace does not stop the others`() {
        core.workspaces += FakeWorkspace("w2")
        failing(500)

        assertEquals(Stopped.Unavailable(500), phone.pass())

        assertEquals(listOf("Card", "Cash"), names("w2"))
    }

    @Test
    fun `a refusal by the edge or a limit stops the pass where it is`() {
        core.workspaces += FakeWorkspace("w2")

        listOf(401, 403, 429).forEach { status ->
            core.requests.clear()
            failing(status)

            phone.pass()

            assertTrue(core.paths.none { it.startsWith("workspaces/w2/") }, "$status")
        }
    }

    @Test
    fun `an answer that cannot be saved is a failure of the phone's own`() {
        phone.pass()
        val old = phone.seen()
        change()
        core.workspace().accounts = listOf("card" to "Card", "card" to "Card")

        assertEquals(Stopped.Failed, phone.pass())

        assertEquals(old, phone.seen())
    }

    @Test
    fun `a setting that cannot be sent is a failure of the phone's own`() {
        phone.connection.settings.value = phone.connection.settings.value.copy(accessClientSecret = "secret\n")

        assertEquals(Stopped.Failed, phone.pass())

        assertTrue(core.requests.isEmpty())
    }

    @Test
    fun `a file that cannot be opened is a failure of the phone's own`() {
        phone.files.broken = true

        assertEquals(Stopped.Failed, phone.pass())
    }

    @Test
    fun `an answer that is not the expected one asks for a newer app`() {
        core.instead = { _, _ ->
            respond("{}", headers = headersOf(HttpHeaders.ContentType, "application/json"))
        }

        assertEquals(Stopped.AppOutdated, phone.pass())
    }

    @Test
    fun `a new day's figure shows under a queued rename`() {
        phone.pass()
        phone.database {
            val write = Write.ReviseAccount(AccountId("card"), "Renamed", null).stored()
            queuedWriteQueries.insertRow(Queued_write(1, "w1", write.type, write.entityId, 1, write.payload, 0, "WAITING", null))
            rebuild("w1")
        }
        phone.clock.today.value = LocalDate(2027, 2, 4)
        core.workspace().balances = mapOf("card" to "450", "cash" to "100.5")
        core.onWrite = { _, _ -> respond("", HttpStatusCode.ServiceUnavailable) }

        phone.pass()

        val card = phone.seen().accounts.single { it.name == "Renamed" }
        assertEquals(Amount(4_500_000), card.balance.amount)
    }

    @Test
    fun `a figure too wide on a new day asks for a newer app`() {
        phone.pass()
        phone.clock.today.value = LocalDate(2027, 2, 4)
        core.workspace().balances = mapOf("card" to "999999999999999.9999")

        assertEquals(Stopped.AppOutdated, phone.pass())
    }

    @Test
    fun `amounts keep four decimals and fifteen digits`() {
        core.workspace().feed = listOf(operationJson("o1", amount = "12345678901.2345"), operationJson("o0", "0.0001"))
        core.workspace().balances = mapOf("card" to "-123456789012345.6789", "cash" to "0")

        phone.pass()

        val seen = phone.seen()
        assertEquals(Amount(-1_234_567_890_123_456_789), seen.accounts[0].balance.amount)
        assertEquals(
            listOf(Amount(123_456_789_012_345), Amount(1)),
            seen.feed.items.map { (it as Operation).amount },
        )
    }

    @Test
    fun `an entry counts on the day of its own offset`() {
        // The 3rd at 22:00 in UTC: the phone's day, but not the entry's.
        core.workspace().feed = listOf(operationJson("o1", at = "2027-02-04T12:00:00+14:00"))

        phone.pass()

        val entry = phone.seen().feed.items.single() as Operation
        assertTrue(entry.planned)
        assertEquals("2027-02-04T12:00:00+14:00", entry.at.toString())
    }

    @Test
    fun `the feed is paged to its end`() {
        core.workspace().feed = (1..2_500).map { operationJson("o%04d".format(it)) }

        phone.pass()

        assertEquals(2_500, ids().size)
        val pages = core.requests.filter { it.url.encodedPath.endsWith("/feed") }
        assertEquals(listOf(null, "1000", "2000"), pages.map { it.url.parameters["older"] })
        assertTrue(pages.all { it.url.parameters["size"] == "1000" })
    }

    @Test
    fun `an entry that came on two pages is kept once, as it came last`() {
        core.workspace().feed = (1..1_000).map { operationJson("o%04d".format(it)) } + operationJson("o0001", "99")

        assertNull(phone.pass())

        assertEquals(1_000, ids().size)
        val twice = phone.seen().feed.items.map { it as Operation }.single { it.id.value == "o0001" }
        assertEquals(Amount(990_000), twice.amount)
    }

    @Test
    fun `a signed out phone asks nothing`() {
        phone.session.state.value = com.github.melancholic.fintrace.core.domain.SessionState.SignedOut

        assertEquals(Stopped.SignInNeeded, phone.pass())

        assertTrue(core.requests.isEmpty())
    }
}
