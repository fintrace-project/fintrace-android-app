package com.github.melancholic.fintrace.core.data

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import com.github.melancholic.fintrace.core.data.db.LocalDatabase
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
import com.github.melancholic.fintrace.core.domain.Refusal
import com.github.melancholic.fintrace.core.domain.SessionState
import com.github.melancholic.fintrace.core.domain.TransferContent
import com.github.melancholic.fintrace.core.domain.TransferId
import com.github.melancholic.fintrace.core.domain.WorkspaceId
import com.github.melancholic.fintrace.core.domain.Write
import com.github.melancholic.fintrace.core.domain.WriteId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Instant

private val AT = OccurredAt.parse("2027-02-03T09:00:00+02:00")
private val W1 = WorkspaceId("w1")

class LocalOutboxTest {
    private val files = TestFiles()
    private val session = TestSession()
    private val scope = CoroutineScope(Dispatchers.Default)
    private val store = LocalStore(files, session, scope)
    private val outbox = outboxOf(store)

    private fun outboxOf(store: LocalStore) = LocalOutbox(
        store,
        object : Clock {
            override fun now() = Instant.parse("2027-02-03T07:00:00Z")
        },
    )

    @BeforeTest
    fun fill() = write {
        workspace("w1")
        account("card", "Card", balance = 480)
        account("cash", "Cash", balance = 100)
        category("root", "Expenses", code = "EXPENSE_ROOT")
        category("groceries", "Groceries", parent = "root")
        anchor("b1", "card", 500, "2027-02-01T09:00:00+02:00")
        entry("o1", "card", -20, "2027-02-02T09:00:00+02:00")
    }

    @AfterTest
    fun close() {
        scope.cancel()
        files.clear()
    }

    private fun <T> write(block: LocalDatabase.() -> T): T = runBlocking { store.current()!!.write(block) }

    private fun submit(vararg writes: Write) = runBlocking { writes.forEach { outbox.submit(W1, it) } }

    private fun rows(): List<Queued_write> = write {
        (queuedWriteQueries.applicable("w1").executeAsList() + queuedWriteQueries.refusedWrites().executeAsList()).sortedBy { it.seq }
    }

    private fun queued() = rows().map { readWrite(it.format.toInt(), it.payload) }

    private fun mark(
        seq: Long,
        state: String,
        refusal: String? = null
    ) = write {
        val row = queuedWriteQueries.bySeq(seq).executeAsOne()
        queuedWriteQueries.deleteBySeq(seq)
        queuedWriteQueries.insertRow(row.copy(state = state, refusal = refusal))
        rebuild("w1")
    }

    private fun refuse(vararg seqs: Long) = seqs.forEach { mark(it, "REFUSED", """{"code":"NOT_FOUND"}""") }

    private fun content(
        amount: Long,
        account: String = "card",
        category: String = "groceries"
    ) = OperationContent(AccountId(account), CategoryId(category), Kind.EXPENSE, Amount(amount), AT, null)

    private fun create(
        id: String,
        amount: Long,
        account: String = "card",
        category: String = "groceries"
    ) = Write.CreateOperation(OperationId(id), content(amount, account, category))

    private fun revise(
        id: String,
        amount: Long,
        account: String = "card"
    ) = Write.ReviseOperation(OperationId(id), content(amount, account))

    private fun deletion(id: String) = Write.CancelOperation(OperationId(id))

    private fun transfer(amount: Long) = TransferContent(
        TransferContent.Leg(AccountId("card"), Amount(amount)),
        TransferContent.Leg(AccountId("cash"), Amount(amount)),
        AT,
        null
    )

    private fun account(id: String, name: String = "Savings") = Write.CreateAccount(AccountId(id), name, "EUR", null, null)

    private fun category(id: String, parent: String = "root") =
        Write.CreateCategory(CategoryId(id), Kind.EXPENSE, CategoryContent(CategoryId(parent), "Games", null))

    private fun record(id: String, account: String = "card") = Write.RecordBalance(AnchorId(id), AccountId(account), Amount(7), AT)

    private fun refused() = runBlocking { outbox.refused().first() }

    private fun shown(id: String) = runBlocking { LocalLedger(store, TestClock()).operation(OperationId(id)) }

    @Test
    fun `a write is queued and on the screens at once, in the order made`() {
        submit(create("o2", 30), record("b2"), deletion("o1"))

        assertEquals(listOf(create("o2", 30), record("b2"), deletion("o1")), queued())
        assertEquals(setOf("WAITING"), rows().map { it.state }.toSet())
        assertEquals(1_801_638_000_000_000, rows().first().made_at)
        assertEquals(true, shown("o2")?.pending)
        assertNull(shown("o1"))
    }

    @Test
    fun `the queue and what it makes are there after the app starts again`() = runBlocking {
        submit(create("o2", 30))
        val again = LocalStore(files, session, scope)

        assertEquals(1, DeviceData(again).unsettled())
        assertEquals(Amount(30), LocalLedger(again, TestClock()).operation(OperationId("o2"))?.amount)
    }

    @Test
    fun `a write that cannot be applied is not queued either`() {
        failInserts()

        assertFailsWith<Exception> { submit(create("o2", 30)) }

        assertEquals(emptyList(), queued())
    }

    @Test
    fun `nothing is written for a phone signed out`() {
        session.state.value = SessionState.SignedOut

        assertFailsWith<Erased> { submit(create("o2", 30)) }
    }

    @Test
    fun `an entry not yet sent is changed in its place`() {
        submit(create("o2", 30), Write.CreateTransfer(TransferId("t1"), transfer(5)))

        submit(revise("o2", 40), Write.ReviseTransfer(TransferId("t1"), transfer(6)), revise("o1", 25), revise("o1", 26))

        assertEquals(listOf(create("o2", 40), Write.CreateTransfer(TransferId("t1"), transfer(6)), revise("o1", 26)), queued())
        assertEquals(Amount(40), shown("o2")?.amount)
    }

    @Test
    fun `an account and a category not yet sent keep what a change does not name`() {
        val opening = InitialBalance(Amount(9), AT)
        submit(account("a9").copy(initialBalance = opening), Write.ReviseAccount(AccountId("a9"), "Trips", "icon.trip"))
        val games = CategoryContent(CategoryId("groceries"), "Sweets", null)
        submit(category("c9"), Write.ReviseCategory(CategoryId("c9"), games))

        assertEquals(
            listOf(
                Write.CreateAccount(AccountId("a9"), "Trips", "EUR", "icon.trip", opening),
                Write.CreateCategory(CategoryId("c9"), Kind.EXPENSE, games),
            ),
            queued(),
        )
    }

    @Test
    fun `an entry moved to an account made after it is sent after that account`() {
        submit(create("o2", 30), account("a9"), revise("o2", 30, account = "a9"))

        assertEquals(listOf(create("o2", 30), account("a9"), revise("o2", 30, account = "a9")), queued())
        assertEquals("a9", shown("o2")?.account?.id?.value)
    }

    @Test
    fun `what was attempted or landed is followed by a new write`() {
        listOf("ATTEMPTED", "LANDED").forEachIndexed { index, state ->
            val id = "n$index"
            submit(create(id, 30))
            mark(rows().last().seq, state)

            submit(revise(id, 40))

            assertEquals(listOf(create(id, 30), revise(id, 40)), queued().takeLast(2), state)
        }
    }

    @Test
    fun `an archived account's change follows the archiving`() {
        val archive = Write.ArchiveAccount(AccountId("card"))
        submit(archive, Write.ReviseAccount(AccountId("card"), "Old card", null))

        assertEquals(listOf(archive, Write.ReviseAccount(AccountId("card"), "Old card", null)), queued())
    }

    @Test
    fun `deleting what was never sent leaves nothing to send`() {
        submit(create("o2", 30), Write.CreateTransfer(TransferId("t1"), transfer(5)), record("b2"))

        submit(deletion("o2"), Write.CancelTransfer(TransferId("t1")), Write.DeleteBalance(AnchorId("b2"), AccountId("card")))

        assertEquals(emptyList(), queued())
        assertNull(shown("o2"))
    }

    @Test
    fun `deleting what Core has drops its unsent change and is sent`() {
        submit(revise("o1", 25), deletion("o1"))

        assertEquals(listOf(deletion("o1")), queued())
    }

    @Test
    fun `deleting what may have landed is sent behind it, once`() {
        submit(create("o2", 30))
        mark(1, "ATTEMPTED")

        submit(deletion("o2"))
        mark(2, "ATTEMPTED")
        submit(deletion("o2"))

        assertEquals(listOf(create("o2", 30), deletion("o2")), queued())
    }

    @Test
    fun `a form saved again adds nothing twice, and its last text stands`() {
        submit(create("o2", 30), create("o2", 35))
        assertEquals(listOf(create("o2", 35)), queued())

        submit(create("o1", 45))
        assertEquals(revise("o1", 45), queued().last())
    }

    @Test
    fun `a newer change takes the place of a refused one`() {
        submit(revise("o1", 25))
        refuse(1)

        submit(revise("o1", 26))

        assertEquals(listOf(revise("o1", 26)), queued())
        assertEquals(emptyList(), refused())
    }

    @Test
    fun `a change that meets its create refused is kept with it, a delete drops both`() {
        submit(create("o2", 30))
        refuse(1)

        submit(revise("o2", 40))
        assertEquals(create("o2", 40), refused().single().write)

        submit(deletion("o2"))
        assertEquals(emptyList(), queued())
    }

    @Test
    fun `a refused write is listed with Core's reason and its workspace`() {
        submit(create("o2", 30))
        mark(1, "REFUSED", """{"code":"AMOUNT","traceId":"t","errors":[{"field":"amount","message":"m"}],"later":1}""")

        val listed = refused().single()

        assertEquals(Refusal("AMOUNT", setOf("amount"), "t"), listed.refusal)
        assertEquals(W1, listed.workspace.id)
        assertEquals(Instant.parse("2027-02-03T07:00:00Z"), listed.madeAt)
        assertNull(listed.waitsFor)
        assertNull(shown("o2"))
        assertEquals(listed, runBlocking { outbox.refused(WriteId(1)) })
        assertNull(runBlocking { outbox.refused(WriteId(2)) })
    }

    @Test
    fun `a reason that cannot be read is an unknown one`() {
        submit(create("o2", 30))

        listOf(null, "<html>", "[]", """{"code":7}""").forEach {
            mark(1, "REFUSED", it)
            assertEquals(Refusal("", emptySet(), null), refused().single().refusal, "$it")
        }
    }

    // An account, a category under a new one, an entry on both, and one that needs neither.
    private fun refuseATree() {
        submit(account("a9"), category("c8"), category("c9", parent = "c8"), create("o2", 30, "a9", "c9"), create("o3", 5))
        refuse(1, 2, 3, 4, 5)
    }

    @Test
    fun `what a refused create holds back names it`() {
        refuseATree()

        assertEquals(listOf(null, null, 2L, 1L, null), refused().map { it.waitsFor?.seq })
        assertEquals(listOf(1, 2, 1, 0, 0), refused().map { it.waiting })
    }

    @Test
    fun `resending takes along what waits for it, each in its place`() {
        refuseATree()

        runBlocking { outbox.resend(WriteId(2)) }

        assertEquals(listOf("REFUSED", "WAITING", "WAITING", "WAITING", "REFUSED"), rows().map { it.state })
        assertEquals(listOf(1L, 2L, 3L, 4L, 5L), rows().map { it.seq })
        assertTrue(rows().filter { it.state == "WAITING" }.all { it.refusal == null })
    }

    @Test
    fun `discarding takes along what waits for it`() {
        refuseATree()

        runBlocking { outbox.discard(WriteId(1)) }

        assertEquals(listOf(category("c8"), category("c9", parent = "c8"), create("o3", 5)), queued())
    }

    @Test
    fun `a corrected write keeps its place and its kind, and is sent with what waits for it`() {
        submit(account("a9"), create("o2", 30, account = "a9"))
        refuse(1, 2)

        runBlocking { outbox.correct(WriteId(1), Write.ReviseAccount(AccountId("a9"), "Trips", null)) }

        assertEquals(listOf(account("a9", name = "Trips"), create("o2", 30, account = "a9")), queued())
        assertEquals(listOf("WAITING", "WAITING"), rows().map { it.state })
        assertEquals("a9", shown("o2")?.account?.id?.value)
    }

    @Test
    fun `an entry corrected onto an account made after it goes behind that account`() {
        submit(create("o2", 30), account("a9"))
        refuse(1)

        runBlocking { outbox.correct(WriteId(1), create("o2", 30, account = "a9")) }

        assertEquals(listOf(account("a9"), create("o2", 30, account = "a9")), queued())
    }

    @Test
    fun `a correction of another thing is refused, a settled write is left alone`() {
        submit(create("o2", 30), create("o3", 5))
        refuse(1)

        assertFailsWith<IllegalArgumentException> { runBlocking { outbox.correct(WriteId(1), create("o3", 5)) } }
        assertFailsWith<IllegalArgumentException> { runBlocking { outbox.correct(WriteId(1), deletion("o2")) } }
        runBlocking {
            outbox.discard(WriteId(2))
            outbox.resend(WriteId(9))
        }

        assertEquals(listOf("REFUSED", "WAITING"), rows().map { it.state })
    }

    // The form checks that the write is still refused, and it may be settled before the correction lands.
    @Test
    fun `a correction that comes too late queues nothing`() {
        submit(create("o2", 30), create("o3", 5))
        refuse(1)
        runBlocking { outbox.discard(WriteId(1)) }

        runBlocking {
            outbox.correct(WriteId(1), create("o2", 31))
            outbox.correct(WriteId(2), create("o3", 6))
        }

        assertEquals(listOf<Write>(create("o3", 5)), queued())
    }

    @Test
    fun `a time keeps its microseconds and offset through a correction`() {
        val at = OccurredAt.parse("2027-02-01T20:59:59.999999+03:00")
        val booking = Write.CreateOperation(OperationId("o2"), content(30).copy(at = at))
        submit(booking)
        refuse(1)

        val held = refused().single().write as Write.CreateOperation
        runBlocking { outbox.correct(WriteId(1), held.copy(content = held.content.copy(amount = Amount(31)))) }

        assertEquals(at, (queued().single() as Write.CreateOperation).content.at)
    }

    @Test
    fun `a new entry saved again as the other type replaces the first while it is not sent`() {
        val transfer = Write.CreateTransfer(TransferId("o2"), transfer(5))
        submit(create("o2", 30), transfer)
        assertEquals(listOf<Write>(transfer), queued())

        refuse(rows().single().seq)
        submit(create("o2", 30))
        assertEquals(listOf<Write>(create("o2", 30)), queued())

        mark(rows().single().seq, "ATTEMPTED")
        assertFailsWith<IllegalArgumentException> { submit(transfer) }
        assertEquals(listOf<Write>(create("o2", 30)), queued())
    }

    @Test
    fun `an account, a category and a balance saved again are made once, as saved last`() {
        val value = record("b2").copy(value = Amount(8))
        submit(account("a9"), category("c9"), record("b2"))

        submit(account("a9", name = "Trips"), category("c9", parent = "groceries"), value)

        assertEquals(listOf(account("a9", name = "Trips"), category("c9", parent = "groceries"), value), queued())
    }

    @Test
    fun `once sent, an account saved again is changed and a balance cannot be`() {
        submit(account("a9"), record("b2"))
        mark(1, "ATTEMPTED")
        mark(2, "ATTEMPTED")

        submit(account("a9", name = "Trips"), record("b2"))
        assertFailsWith<IllegalArgumentException> { submit(record("b2").copy(value = Amount(8))) }

        assertEquals(listOf(account("a9"), record("b2"), Write.ReviseAccount(AccountId("a9"), "Trips", null)), queued())
    }

    @Test
    fun `an opening balance goes only with its account, landed or not`() {
        submit(account("a9").copy(initialBalance = InitialBalance(Amount(9), AT)))

        listOf("WAITING", "LANDED").forEach { state ->
            mark(1, state)
            val balances = runBlocking { LocalLedger(store, TestClock()).recordedBalances(AccountId("a9")).first() }
            assertEquals(listOf(false), balances.map { it.deletable }, state)
        }
        submit(Write.DeleteBalance(AnchorId("a9"), AccountId("a9")))
        assertEquals("account.create", rows().first().type)
    }

    @Test
    fun `an entry resent goes behind the account restored for it`() {
        submit(create("o2", 30))
        refuse(1)
        val restore = Write.RestoreAccount(AccountId("card"))
        submit(restore)

        runBlocking { outbox.resend(WriteId(1)) }

        assertEquals(listOf(restore, create("o2", 30)), queued())
        assertEquals(listOf("WAITING", "WAITING"), rows().map { it.state })
    }

    @Test
    fun `an entry moved to a category made after it is sent after that category`() {
        val moved = Write.ReviseOperation(OperationId("o2"), content(30, category = "c9"))
        submit(create("o2", 30), category("c9"), moved)

        assertEquals(listOf(create("o2", 30), category("c9"), moved), queued())
    }

    @Test
    fun `another workspace's account does not keep an entry from being changed in place`() {
        write { workspace("w2", position = 1) }
        submit(create("o2", 30))
        runBlocking { outbox.submit(WorkspaceId("w2"), account("a9")) }

        submit(revise("o2", 40))

        assertEquals(listOf<Write>(create("o2", 40)), queuedIn("w1"))
        assertEquals(listOf<Write>(account("a9")), queuedIn("w2"))
    }

    private fun queuedIn(workspace: String) = write {
        queuedWriteQueries.applicable(workspace).executeAsList().map { readWrite(it.format.toInt(), it.payload) }
    }

    @Test
    fun `deleting drops a refused change, and follows a create that landed`() {
        submit(revise("o1", 25), create("o2", 30))
        refuse(1)
        mark(2, "LANDED")

        submit(deletion("o1"), deletion("o2"))

        assertEquals(listOf(create("o2", 30), deletion("o1"), deletion("o2")), queued())
    }

    @Test
    fun `a refused write this version cannot read hides no other`() {
        submit(create("o2", 30))
        refuse(1)
        write { queuedWriteQueries.insertRow(Queued_write(9, "w1", "loan.create", "x", 9, "{}", 0, "REFUSED", null)) }

        assertEquals(listOf(1L), refused().map { it.id.seq })
    }

    @Test
    fun `a resend that cannot be applied leaves the write refused`() {
        submit(create("o2", 30))
        refuse(1)
        failInserts()

        assertFailsWith<Exception> { runBlocking { outbox.resend(WriteId(1)) } }

        assertEquals("REFUSED", rows().single().state)
    }

    @Test
    fun `opening the file makes the screens' rows anew, and opens it all the same when that fails`() {
        submit(create("o2", 30))
        write { entryRowQueries.deleteLayer("w1", 1) }
        assertNull(shown("o2"))

        val again = LocalStore(files, session, scope)
        assertEquals(Amount(30), runBlocking { LocalLedger(again, TestClock()).operation(OperationId("o2"))?.amount })

        failInserts()
        val full = LocalStore(files, session, scope)
        assertEquals(Amount(30), runBlocking { LocalLedger(full, TestClock()).operation(OperationId("o2"))?.amount })
    }

    // As a full disk does.
    private fun failInserts() = JdbcSqliteDriver("jdbc:sqlite:${files.file(USER).path}").use {
        it.execute(null, "CREATE TRIGGER full BEFORE INSERT ON entry_row BEGIN SELECT RAISE(ABORT, 'full'); END", 0)
    }

    @Test
    fun `an operation shown from the queue is the one typed`() {
        submit(create("o2", 30))

        val shown: Operation? = shown("o2")

        assertEquals(content(30), shown?.run { OperationContent(account.id, category.id, kind, amount, at, comment) })
    }

    private fun refusedForAnArchivedAccount(vararg writes: Write) {
        submit(*writes)
        mark(1, "REFUSED", """{"code":"ACCOUNT_ARCHIVED"}""")
    }

    private val restore = Write.RestoreAccount(AccountId("card"))

    @Test
    fun `a balance sent again goes behind the restore of its account`() {
        refusedForAnArchivedAccount(record("b2"))
        submit(restore)

        runBlocking { outbox.resend(WriteId(1)) }

        assertEquals(listOf<Write>(restore, record("b2")), queued())
    }

    @Test
    fun `an entry sent again goes behind the restore of its account`() {
        refusedForAnArchivedAccount(create("o9", 30))
        submit(restore)

        runBlocking { outbox.resend(WriteId(1)) }

        assertEquals(listOf<Write>(restore, create("o9", 30)), queued())
    }

    // Core takes a balance after the newest alone, and deletes the newest alone.
    @Test
    fun `a balance that moves keeps its order with the account's other balances`() {
        val older = Write.DeleteBalance(AnchorId("b1"), AccountId("card"))
        refusedForAnArchivedAccount(record("b2"))
        submit(older, record("b3"), record("c1", account = "cash"), restore)

        runBlocking { outbox.resend(WriteId(1)) }

        assertEquals(listOf(older, record("c1", account = "cash"), restore, record("b2"), record("b3")), queued())
    }

    private fun recordAt(id: String, at: String) = Write.RecordBalance(AnchorId(id), AccountId("card"), Amount(7), OccurredAt.parse(at))

    private val archive = Write.ArchiveAccount(AccountId("card"))

    private fun refusedThen(refused: Write, vararg later: Write) {
        submit(refused)
        mark(1, "REFUSED", """{"code":"INTERNAL"}""")
        submit(*later)
    }

    private fun resend() = runBlocking { outbox.resend(WriteId(1)) }

    @Test
    fun `a balance sent again stays before the archive made after it`() {
        refusedThen(record("b2"), record("b3"), archive)

        resend()

        assertEquals(listOf(record("b2"), record("b3"), archive), queued())
    }

    @Test
    fun `an entry sent again stays before the archive made after it`() {
        refusedThen(create("o9", 30), category("c9"), archive)

        resend()

        assertEquals(listOf(create("o9", 30), category("c9"), archive), queued())
    }

    @Test
    fun `with a restore and an archive queued the write goes between them`() {
        refusedThen(create("o9", 30), restore, archive)

        resend()

        assertEquals(listOf(restore, create("o9", 30), archive), queued())
    }

    @Test
    fun `a write that needs nothing made after it keeps its place`() {
        refusedThen(create("o9", 30), category("c9"), account("a9"))

        resend()

        assertEquals(listOf(create("o9", 30), category("c9"), account("a9")), queued())
    }

    @Test
    fun `what is being sent is not moved, the write goes behind it`() {
        refusedThen(create("o9", 30), restore)
        mark(2, "ATTEMPTED")

        resend()

        assertEquals(listOf(restore, create("o9", 30)), queued())
        assertEquals(listOf("ATTEMPTED", "WAITING"), rows().map { it.state })
    }

    @Test
    fun `where the order would move what is being sent, the write stays`() {
        val early = recordAt("b2", "2027-02-02T10:00:00+02:00")
        refusedThen(early, recordAt("b3", "2027-02-03T07:00:00+02:00"))
        mark(2, "ATTEMPTED")

        resend()

        assertEquals(early, queued().first())
    }

    private val early = recordAt("b2", "2027-02-02T10:00:00+02:00")
    private val between = recordAt("b3", "2027-02-03T07:00:00+02:00")
    private val late = recordAt("b2", "2027-02-03T08:00:00+02:00")

    @Test
    fun `a balance corrected to a later time goes behind one dated before it`() {
        refusedThen(early, between)

        runBlocking { outbox.correct(WriteId(1), late) }

        assertEquals(listOf<Write>(between, late), queued())
    }

    @Test
    fun `balances go by their time, between the restore and the archive of their account`() {
        val other = record("c1", account = "cash")
        refusedThen(early, between, other, restore, archive)

        runBlocking { outbox.correct(WriteId(1), late) }

        assertEquals(listOf(other, restore, between, late, archive), queued())
    }

    // Core takes no balance older than the newest, and deletes the newest alone.
    private val gone = Write.DeleteBalance(AnchorId("b1"), AccountId("card"))

    @Test
    fun `a balance sent again goes behind the deletion of the newer one`() {
        val older = recordAt("b2", "2027-02-01T08:00:00+02:00")
        refusedThen(older, gone)

        resend()

        assertEquals(listOf<Write>(gone, older), queued())
    }

    @Test
    fun `a balance corrected to a later time goes behind a deletion too`() {
        refusedThen(early, gone)

        runBlocking { outbox.correct(WriteId(1), late) }

        assertEquals(listOf<Write>(gone, late), queued())
    }

    @Test
    fun `a balance goes behind a deletion being sent, which stays as it is`() {
        refusedThen(early, gone)
        mark(2, "ATTEMPTED")

        resend()

        assertEquals(listOf<Write>(gone, early), queued())
        assertEquals(listOf("ATTEMPTED", "WAITING"), rows().map { it.state })
    }

    @Test
    fun `two refused balances sent again newest first keep their order`() {
        submit(record("b2"), record("b3"))
        refuse(1, 2)
        submit(restore)

        runBlocking {
            outbox.resend(WriteId(2))
            outbox.resend(WriteId(1))
        }

        assertEquals(listOf(restore, record("b2"), record("b3")), queued())
    }
}
