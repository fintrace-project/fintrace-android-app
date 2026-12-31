package com.github.melancholic.fintrace.core.data

import com.github.melancholic.fintrace.core.data.db.Queued_write
import com.github.melancholic.fintrace.core.domain.AccountId
import com.github.melancholic.fintrace.core.domain.Amount
import com.github.melancholic.fintrace.core.domain.AnchorId
import com.github.melancholic.fintrace.core.domain.CategoryContent
import com.github.melancholic.fintrace.core.domain.CategoryId
import com.github.melancholic.fintrace.core.domain.InitialBalance
import com.github.melancholic.fintrace.core.domain.Kind
import com.github.melancholic.fintrace.core.domain.OccurredAt
import com.github.melancholic.fintrace.core.domain.Operation
import com.github.melancholic.fintrace.core.domain.OperationContent
import com.github.melancholic.fintrace.core.domain.OperationId
import com.github.melancholic.fintrace.core.domain.RecordedBalance
import com.github.melancholic.fintrace.core.domain.Refusal
import com.github.melancholic.fintrace.core.domain.SessionState
import com.github.melancholic.fintrace.core.domain.Stopped
import com.github.melancholic.fintrace.core.domain.TransferContent
import com.github.melancholic.fintrace.core.domain.TransferId
import com.github.melancholic.fintrace.core.domain.WorkspaceId
import com.github.melancholic.fintrace.core.domain.Write
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import java.io.IOException
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

// The phone's clock: 07:00:00Z, 09:00 where it is.
class ReplayTest {
    private val phone = Phone()
    private val core = phone.core
    private val outbox = LocalOutbox(phone.store, phone.time)
    private val at = OccurredAt.parse(MOMENT)

    @BeforeTest
    fun pulled() {
        phone.pass()
        core.requests.clear()
    }

    @AfterTest
    fun close() = phone.close()

    private fun submit(vararg writes: Write) = runBlocking { writes.forEach { outbox.submit(WorkspaceId("w1"), it) } }

    private fun content(amount: Long = 30, account: String = "card") =
        OperationContent(AccountId(account), CategoryId("groceries"), Kind.EXPENSE, Amount(amount * 10_000), at, null)

    private fun expense(
        id: String,
        amount: Long = 30,
        account: String = "card"
    ) = Write.CreateOperation(OperationId(id), content(amount, account))

    private fun changed(id: String, amount: Long) = Write.ReviseOperation(OperationId(id), content(amount))

    private fun deleted(id: String) = Write.CancelOperation(OperationId(id))

    private fun recorded(id: String, time: OccurredAt = at) = Write.RecordBalance(AnchorId(id), AccountId("card"), Amount(70_000), time)

    @Test
    fun `an entry one microsecond before a balance keeps it through the queue, the feed and the request`() {
        val before = OccurredAt(at.epochMicros - 1, at.offset)
        val content = OperationContent(AccountId("card"), CategoryId("groceries"), Kind.EXPENSE, Amount(10_000), before, null)

        submit(recorded("b9"), Write.CreateOperation(OperationId("o9"), content))

        val queued = rows().map { readWrite(it.format.toInt(), it.payload) }
        assertEquals(before, (queued.last() as Write.CreateOperation).content.at)
        val shown = runBlocking { LocalLedger(phone.store, TestClock()).feed(AccountId("card"), 50).first().items }
        val balance = shown.indexOfFirst { (it as? RecordedBalance)?.id == AnchorId("b9") }
        val entry = shown.indexOfFirst { (it as? Operation)?.id == OperationId("o9") }
        assertTrue(balance in 0..<entry, "$shown")

        phone.pass()

        assertTrue(before.toString().contains(".999999"))
        assertTrue(before.toString() in core.sent.last().body)
    }

    private fun rows(): List<Queued_write> = phone.database {
        (queuedWriteQueries.applicable("w1").executeAsList() + queuedWriteQueries.refusedWrites().executeAsList()).sortedBy { it.seq }
    }

    private fun states() = rows().map { it.entity_id to it.state }

    private fun sent() = core.sent.map { "${it.method} ${it.path}" }

    private fun refused() = runBlocking { outbox.refused().first() }

    // Its place in the queue, not its id: "refuse the second write".
    private fun refuse(vararg codes: Pair<String, String>) {
        core.onWrite = { write, _ ->
            codes.firstOrNull { (part, _) -> part in write.toString() }?.let { (_, code) ->
                with(core) { refusal(if (code == "NOT_FOUND") 404 else 409, code) }
            }
        }
    }

    @Test
    fun `every kind of write is its own request, in the order made`() {
        val opening = InitialBalance(Amount(1_234_500), OccurredAt.parse("2027-02-03T08:30:15+02:00"))
        val transfer = TransferContent(
            TransferContent.Leg(AccountId("card"), Amount(100_000)),
            TransferContent.Leg(AccountId("cash"), Amount(110_000)),
            at,
            "note",
        )
        val child = CategoryContent(CategoryId("root"), "Games", "icon.game")
        // Attempted already, so that none is merged into another.
        listOf(
            expense("o9"), changed("o1", 25), deleted("o1"),
            Write.CreateTransfer(TransferId("t9"), transfer), Write.ReviseTransfer(TransferId("t1"), transfer),
            Write.CancelTransfer(TransferId("t1")),
            Write.CreateAccount(AccountId("a9"), "Savings", "EUR", "icon.pig", opening),
            Write.ReviseAccount(AccountId("card"), "Old card", null),
            Write.ArchiveAccount(AccountId("card")), Write.RestoreAccount(AccountId("card")),
            Write.CreateCategory(CategoryId("c9"), Kind.EXPENSE, child), Write.ReviseCategory(CategoryId("groceries"), child),
            Write.ArchiveCategory(CategoryId("groceries")), Write.RestoreCategory(CategoryId("groceries")),
            recorded("b9"), Write.DeleteBalance(AnchorId("n1"), AccountId("card")),
        ).forEachIndexed { index, write ->
            phone.database {
                val stored = write.stored()
                queuedWriteQueries.insertRow(
                    Queued_write(index + 1L, "w1", stored.type, stored.entityId, 1, stored.payload, 0, "ATTEMPTED", null),
                )
            }
        }

        assertNull(phone.pass())

        val time = "\"occurredAt\":\"2027-02-03T09:00:00+02:00\""
        val legs = "\"source\":{\"accountId\":\"card\",\"amount\":10},\"target\":{\"accountId\":\"cash\",\"amount\":11}"
        val expected = listOf(
            "POST w1/operations" to """{"amount":30,$time,"kind":"EXPENSE","accountId":"card","id":"o9","categoryId":"groceries"}""",
            "PUT w1/operations/o1" to """{"amount":25,$time,"kind":"EXPENSE","accountId":"card","categoryId":"groceries"}""",
            "DELETE w1/operations/o1" to "",
            "POST w1/transfers" to """{$time,$legs,"transferId":"t9","comment":"note"}""",
            "PUT w1/transfers/t1" to """{$time,$legs,"comment":"note"}""",
            "DELETE w1/transfers/t1" to "",
            "POST w1/accounts" to """{"name":"Savings","currency":"EUR","id":"a9","icon":"icon.pig","initialBalance":123.45,
                "initialBalanceAt":"2027-02-03T08:30:15+02:00"}""",
            "PUT w1/accounts/card" to """{"name":"Old card"}""",
            "DELETE w1/accounts/card" to "",
            "POST w1/accounts/card/restore" to "",
            "POST w1/categories" to """{"name":"Games","parentId":"root","id":"c9","icon":"icon.game"}""",
            "PUT w1/categories/groceries" to """{"name":"Games","parentId":"root","icon":"icon.game"}""",
            "DELETE w1/categories/groceries" to "",
            "POST w1/categories/groceries/restore" to "",
            "POST w1/accounts/card/balance-anchors" to """{"value":7,"id":"b9",$time}""",
            "DELETE w1/accounts/card/balance-anchors/n1" to "",
        )
        fun json(text: String) = text.ifEmpty { null }?.let { QueueJson.parseToJsonElement(it) }
        assertEquals(
            expected.map { (request, body) -> request to json(body) },
            core.sent.map { "${it.method} ${it.path}" to json(it.body) },
        )
        assertEquals(emptyList(), rows())
    }

    @Test
    fun `what landed is pulled whatever the list says, and is then no longer the phone's`() {
        submit(expense("o9"))
        core.workspace().feed += operationJson("o9", amount = "30")
        core.workspace().balances = mapOf("card" to "470", "cash" to "100.5")

        assertNull(phone.pass())

        assertEquals(emptyList(), rows())
        val card = phone.seen().accounts[0].balance
        assertEquals(Amount(4_700_000) to 0, card.amount to card.waiting)
        core.requests.clear()
        phone.pass()
        assertEquals(listOf("users/current", "workspaces"), core.paths)
    }

    @Test
    fun `a write landed and not yet pulled stays on the screens, not as pending`() {
        submit(expense("o9"))
        core.instead = { _, request -> if (request.url.encodedPath.endsWith("/feed")) throw IOException("cut") else null }

        assertEquals(Stopped.Offline, phone.pass())

        assertEquals(listOf("o9" to "LANDED"), states())
        val card = phone.seen().accounts[0].balance
        assertEquals(Amount(4_700_000) to 0, card.amount to card.waiting)
        core.instead = null
        assertNull(phone.pass())
        assertEquals(1, core.sent.size)
    }

    @Test
    fun `an answer lost after Core saved the entry makes no second one`() {
        submit(expense("o9"), expense("o8"))
        core.onWrite = { _, commit ->
            commit()
            throw IOException("lost")
        }
        assertEquals(Stopped.Offline, phone.pass())
        assertEquals(listOf("o9" to "ATTEMPTED", "o8" to "WAITING"), states())

        core.onWrite = null
        assertNull(phone.pass())

        assertEquals(setOf("o9", "o8"), core.taken)
        assertEquals(3, core.sent.size)
        assertEquals(emptyList(), refused())
    }

    @Test
    fun `whatever is no verdict of Core keeps every write`() {
        submit(expense("o9"), expense("o8"))
        val page = headersOf(HttpHeaders.ContentType, "text/html")
        listOf(
            403 to Stopped.NoAccess(403),
            429 to Stopped.Unavailable(429),
            502 to Stopped.Unavailable(502),
            404 to Stopped.Unavailable(404),
            200 to Stopped.Unavailable(200),
            302 to Stopped.Unavailable(302),
        ).forEach { (status, stopped) ->
            core.onWrite = { _, _ -> respond("<html>", HttpStatusCode.fromValue(status), page) }

            assertEquals(stopped, phone.pass(), "$status")
            assertEquals(listOf("o9" to "ATTEMPTED", "o8" to "WAITING"), states(), "$status")
        }
    }

    @Test
    fun `a write Core fails on does not keep the phone from pulling`() {
        submit(expense("o9"))
        core.workspace().version++
        core.workspace().accounts += "new" to "New"
        core.onWrite = { _, _ -> respond("", HttpStatusCode.InternalServerError) }

        assertEquals(Stopped.Unavailable(500), phone.pass())

        assertTrue(phone.seen().accounts.any { it.name == "New" })
    }

    @Test
    fun `a pass killed between two sends goes on from the second`() {
        submit(expense("o9"), expense("o8"))
        core.onWrite = { write, _ -> if ("o8" in write.body) throw CancellationException("killed") else null }
        assertFailsWith<CancellationException> { phone.pass() }
        assertEquals(listOf("o9" to "LANDED", "o8" to "ATTEMPTED"), states())

        core.onWrite = null
        assertNull(phone.pass())

        assertEquals(listOf("o9", "o8", "o8"), core.sent.map { if ("o9" in it.body) "o9" else "o8" })
    }

    @Test
    fun `a token expired halfway is renewed once, then a sign-in is asked for`() {
        submit(expense("o9"), expense("o8"))
        core.onWrite = { write, _ ->
            if ("o8" in write.body && write.token == "Bearer token-1") respond("", HttpStatusCode.Unauthorized) else null
        }
        assertNull(phone.pass())
        assertEquals(setOf("o9", "o8"), core.taken)

        submit(expense("o7"))
        core.onWrite = { _, _ -> respond("", HttpStatusCode.Unauthorized) }
        assertEquals(Stopped.SignInNeeded, phone.pass())
        assertEquals(listOf("o7" to "ATTEMPTED"), states())
    }

    @Test
    fun `another user signed in meanwhile sends nothing of this one's`() {
        submit(expense("o9"), expense("o8"))
        core.onWrite = { _, _ ->
            phone.session.state.value = signedIn("u2")
            null
        }

        phone.pass()

        assertEquals(1, core.sent.size)
    }

    @Test
    fun `a refused write is listed with its reason, and so is one that needs it, the rest is sent`() {
        submit(Write.CreateAccount(AccountId("a9"), "Savings", "EUR", null, null), expense("o9", account = "a9"), expense("o8"))
        core.onWrite = { write, _ ->
            val type = headersOf(HttpHeaders.ContentType, "application/problem+json")
            when {
                "Savings" in write.body -> respond(
                    """{"code":"VALIDATION_FAILED","traceId":"t1","errors":[{"field":"name","message":"m"}]}""",
                    HttpStatusCode.BadRequest,
                    type,
                )

                "a9" in write.body -> with(core) { refusal(404, "NOT_FOUND") }

                else -> null
            }
        }

        assertNull(phone.pass())

        val (account, entry) = refused()
        assertEquals(Refusal("VALIDATION_FAILED", setOf("name"), "t1"), account.refusal)
        assertEquals("NOT_FOUND" to account.id, entry.refusal.code to entry.waitsFor)
        assertEquals(setOf("o8"), core.taken)
        assertTrue(phone.seen().accounts.none { it.name == "Savings" })
    }

    @Test
    fun `deleting what Core no longer has is done, changing it is refused`() {
        submit(deleted("o1"), Write.DeleteBalance(AnchorId("n1"), AccountId("card")), Write.ReviseAccount(AccountId("card"), "Old", null))
        refuse("w1" to "NOT_FOUND")

        assertNull(phone.pass())

        assertEquals(listOf("card" to "REFUSED"), states())
    }

    @Test
    fun `an unknown route keeps the deletion and what is behind it, and the phone still pulls`() {
        submit(deleted("o1"), expense("o9"))
        core.workspace().version++
        core.workspace().accounts += "new" to "New"
        core.onWrite = { _, _ -> with(core) { refusal(404, "ROUTE_NOT_FOUND") } }

        assertEquals(Stopped.CoreOutdated, phone.pass())

        assertEquals(listOf("o1" to "ATTEMPTED", "o9" to "WAITING"), states())
        assertTrue(phone.seen().accounts.any { it.name == "New" })

        core.onWrite = null
        assertNull(phone.pass())
        assertEquals(emptyList(), states())
    }

    @Test
    fun `only NOT_FOUND says a deletion is done`() {
        submit(deleted("o1"))
        core.onWrite = { _, _ -> with(core) { refusal(404, "ADDED_LATER") } }

        phone.pass()

        assertEquals(listOf("ADDED_LATER"), refused().map { it.refusal.code })
    }

    // The first write is refused while the others are already behind it.
    private fun refusedWithBehind(first: Write, vararg behind: Write) {
        submit(first)
        core.onWrite = { _, _ -> throw IOException("lost") }
        phone.pass()
        submit(*behind)
        core.sent.clear()
        refuse("" to "CATEGORY_ARCHIVED")
        phone.pass()
    }

    @Test
    fun `a refused create is listed once with its newest content`() {
        refusedWithBehind(expense("o9", 30), changed("o9", 40))

        assertEquals(expense("o9", 40), refused().single().write)
        assertEquals(1, core.sent.size)
    }

    @Test
    fun `a refused create deleted meanwhile is nowhere`() {
        submit(expense("o9"))
        core.onWrite = { _, _ ->
            // Made while the create is on its way.
            outbox.submit(WorkspaceId("w1"), deleted("o9"))
            with(core) { refusal(409, "CATEGORY_ARCHIVED") }
        }

        assertNull(phone.pass())

        assertEquals(emptyList(), rows())
        assertEquals(1, core.sent.size)
    }

    @Test
    fun `one that may have landed before is still deleted`() {
        submit(expense("o9"))
        core.onWrite = { _, _ -> throw IOException("lost") }
        phone.pass()
        submit(deleted("o9"))
        core.sent.clear()
        refuse("POST" to "WORKSPACE_READ_ONLY")

        assertNull(phone.pass())

        assertEquals(listOf("POST w1/operations", "DELETE w1/operations/o9"), sent())
        assertEquals(emptyList(), rows())
    }

    @Test
    fun `a refused change gives way to a newer one or to a delete`() {
        refusedWithBehind(changed("o1", 30), changed("o1", 40))
        assertEquals(changed("o1", 40), refused().single().write)

        core.onWrite = null
        submit(deleted("o1"))
        phone.pass()
        refusedWithBehind(changed("o1", 30), deleted("o1"))
        assertEquals(deleted("o1"), refused().single().write)
    }

    @Test
    fun `a create answered with another id has landed, and stops the rest`() {
        submit(expense("o9"), expense("o8"))
        listOf("""{"id":"other"}""", "{}", "[]").forEachIndexed { index, body ->
            core.onWrite = { _, _ -> with(core) { answered(body) } }
            core.sent.clear()
            submit(expense("n$index"))

            assertEquals(Stopped.CoreOutdated, phone.pass(), body)
            assertEquals(1, core.sent.size)
        }
        assertEquals(listOf("n1", "n2"), rows().map { it.entity_id })
    }

    @Test
    fun `a write this version cannot read holds the queue and not the pull`() {
        phone.database { queuedWriteQueries.insertRow(Queued_write(1, "w1", "loan.create", "x", 9, "{}", 0, "WAITING", null)) }
        submit(expense("o9"))
        core.workspace().version++

        assertEquals(Stopped.AppOutdated, phone.pass())

        assertEquals(emptyList(), core.sent.map { it.path })
        assertEquals(listOf("x" to "WAITING", "o9" to "WAITING"), states())
        assertTrue("workspaces/w1/feed" in core.paths)
    }

    @Test
    fun `a balance waits for Core's clock with what is behind it, not with what is before`() {
        core.date = "Wed, 03 Feb 2027 06:59:50 GMT"
        submit(expense("o9"), recorded("b9"), expense("o8"))

        assertEquals(Stopped.Until(phone.now), phone.pass()?.let { it as Stopped.Until }?.copy(time = phone.now))
        assertEquals(listOf("POST w1/operations"), sent())
        // Not marked: it can still be changed in its place.
        assertEquals(listOf("b9" to "WAITING", "o8" to "WAITING"), states())

        phone.now += 11.seconds
        core.date = "Wed, 03 Feb 2027 07:00:01 GMT"
        assertNull(phone.pass())
        assertEquals(listOf("POST w1/operations", "POST w1/accounts/card/balance-anchors", "POST w1/operations"), sent())
    }

    @Test
    fun `it says when to try again on the phone's clock`() {
        core.date = "Wed, 03 Feb 2027 06:59:50 GMT"
        submit(recorded("b9"))

        assertEquals(Stopped.Until(Instant.parse("2027-02-03T07:00:10Z")), phone.pass())
    }

    @Test
    fun `a clock far ahead asks to be set for a balance and never for an expense`() {
        core.date = "Wed, 03 Feb 2027 06:00:00 GMT"
        submit(expense("o9"))
        assertNull(phone.pass())

        submit(Write.CreateAccount(AccountId("a9"), "Savings", "EUR", null, InitialBalance(Amount(10_000), at)))
        assertEquals(Stopped.ClockAhead(1.hours), phone.pass())

        submit(Write.CreateAccount(AccountId("a9"), "Savings", "EUR", null, null))
        assertNull(phone.pass())
    }

    @Test
    fun `a balance made while the clock was wrong is refused once it is right, and holds nothing`() {
        core.date = "Wed, 03 Feb 2027 07:00:00 GMT"
        submit(recorded("b9", OccurredAt.parse("2027-02-04T09:00:00+02:00")), expense("o9"))
        refuse("balance-anchors" to "VALIDATION_FAILED")

        assertNull(phone.pass())

        assertEquals("VALIDATION_FAILED", refused().single().refusal.code)
        assertEquals(setOf("o9"), core.taken)
    }

    @Test
    fun `a balance up to five minutes early waits, one later than that is sent`() {
        core.date = "Wed, 03 Feb 2027 07:00:00 GMT"
        submit(recorded("b9", OccurredAt.parse("2027-02-03T09:05:00+02:00")))
        assertEquals(Stopped.Until(Instant.parse("2027-02-03T07:05:00Z")), phone.pass())

        submit(Write.DeleteBalance(AnchorId("b9"), AccountId("card")), recorded("b8", OccurredAt.parse("2027-02-03T09:05:01+02:00")))
        assertNull(phone.pass())
    }

    @Test
    fun `a correction of what had landed after all reaches Core as a change`() {
        // The first answer was lost, the second a refusal of the workspace, not of the entry.
        refusedWithBehind(expense("o9", 30))
        core.taken += "o9"
        core.onWrite = null
        core.sent.clear()

        runBlocking { outbox.correct(refused().single().id, expense("o9", 40)) }
        assertNull(phone.pass())

        assertEquals(listOf("POST w1/operations", "PUT w1/operations/o9"), sent())
        assertTrue("\"amount\":40" in core.sent.last().body)
        assertEquals(emptyList(), rows())
    }

    @Test
    fun `only a create may be taken and only a removal may be missing`() {
        submit(changed("o1", 25))
        refuse("" to "ID_TAKEN")
        phone.pass()
        submit(Write.ArchiveAccount(AccountId("cash")), Write.ArchiveCategory(CategoryId("groceries")))
        refuse("" to "NOT_FOUND")
        phone.pass()

        assertEquals(listOf("ID_TAKEN", "NOT_FOUND", "NOT_FOUND"), refused().map { it.refusal.code })
    }

    @Test
    fun `a refusal, too, has the workspace pulled`() {
        submit(changed("o1", 25))
        refuse("" to "CATEGORY_ARCHIVED")

        phone.pass()

        assertTrue("workspaces/w1/feed" in core.paths)
    }

    @Test
    fun `without a network nothing more is asked`() {
        submit(expense("o9"))
        core.onWrite = { _, _ -> throw IOException("no network") }

        assertEquals(Stopped.Offline, phone.pass())

        assertEquals(listOf("users/current"), core.paths)
    }

    @Test
    fun `signing out during a send leaves nothing behind and says no write landed`() {
        submit(expense("o9"), expense("o8"))
        core.onWrite = { _, _ ->
            phone.store.erase()
            phone.session.state.value = SessionState.SignedOut
            null
        }

        assertEquals(Stopped.SignInNeeded, phone.pass())

        assertEquals(1, core.sent.size)
        assertTrue(!phone.files.file(USER).exists())
    }

    @Test
    fun `resending and correcting ask for a pass as a new write does`() {
        var asked = 0
        val outbox = LocalOutbox(phone.store, phone.time) {
            asked++
            error("no background work")
        }
        runBlocking {
            outbox.submit(WorkspaceId("w1"), expense("o9"))
            refuse("" to "CATEGORY_ARCHIVED")
            phone.pass()
            outbox.resend(refused().single().id)
            phone.pass()
            outbox.correct(refused().single().id, expense("o9", 40))
        }

        assertEquals(3, asked)
        assertEquals(listOf("o9" to "WAITING"), states())
    }
}
