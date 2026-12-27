package com.github.melancholic.fintrace.core.data

import com.github.melancholic.fintrace.core.data.db.Balance_effect
import com.github.melancholic.fintrace.core.data.db.LocalDatabase
import com.github.melancholic.fintrace.core.data.db.Queued_write
import com.github.melancholic.fintrace.core.domain.AccountId
import com.github.melancholic.fintrace.core.domain.Amount
import com.github.melancholic.fintrace.core.domain.Balance
import com.github.melancholic.fintrace.core.domain.Operation
import com.github.melancholic.fintrace.core.domain.OperationId
import com.github.melancholic.fintrace.core.domain.PhoneClock
import com.github.melancholic.fintrace.core.domain.RecordedBalance
import com.github.melancholic.fintrace.core.domain.Transfer
import com.github.melancholic.fintrace.core.domain.TransferId
import com.github.melancholic.fintrace.core.domain.WorkspaceId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant

private class Today : PhoneClock {
    override val today = MutableStateFlow(LocalDate(2027, 2, 3))

    override fun now() = error("not asked")

    override fun at(picked: LocalDateTime) = error("not asked")
}

class LocalLedgerTest {
    private val files = TestFiles()
    private val scope = CoroutineScope(Dispatchers.Default)
    private val store = LocalStore(files, TestSession(), scope)
    private val clock = Today()
    private val ledger = LocalLedger(store, clock)
    private val w1 = WorkspaceId("w1")

    @BeforeTest
    fun fill() = write {
        ownerQueries.insertRow(com.github.melancholic.fintrace.core.data.db.Owner(1, USER, null))
        workspace("w1")
        workspace("w2", position = 1, status = "NEW")
        account("card", "Card", balance = 500)
        account("cash", "Cash", balance = 100)
        category("root", "Expenses", code = "EXPENSE_ROOT")
        category("groceries", "Groceries", parent = "root")
    }

    @AfterTest
    fun close() {
        scope.cancel()
        files.clear()
    }

    private fun write(block: LocalDatabase.() -> Unit) = runBlocking { store.current()!!.write(block) }

    private fun balances() = runBlocking { ledger.accounts(w1).first().associate { it.name to it.balance } }

    @Test
    fun `workspaces never used keep Core's order, with what may be done in them`() = runBlocking {
        write { workspace("w3", position = 2, status = "ARCHIVED", gone = 1) }

        val (first, second, third) = ledger.workspaces().first()

        assertEquals(listOf("w1", "w2", "w3"), listOf(first, second, third).map { it.id.value })
        assertEquals(Instant.fromEpochSeconds(7), first.pulledAt)
        assertTrue(first.writable)
        assertFalse(first.firstWriteClosesImport)
        assertTrue(second.firstWriteClosesImport)
        assertFalse(third.writable)
        assertTrue(third.gone)
    }

    @Test
    fun `workspaces are listed by recent use, whatever the offset they were touched at`() = runBlocking {
        write {
            workspace("w3", position = 2, touchedAt = "2027-02-03T10:00:00+05:00")
            workspace("w4", position = 3, touchedAt = "2027-02-03T09:00:00Z")
            workspace("w5", position = 4, touchedAt = "not a time")
        }

        val ids = ledger.workspaces().first().map { it.id.value }

        assertEquals(listOf("w4", "w3", "w1", "w2", "w5"), ids)
        assertEquals(ids, ledger.workspaceList().first()?.map { it.id.value })
    }

    @Test
    fun `a new workspace with a queued write no longer warns about the import`() = runBlocking {
        write { queuedWriteQueries.insertRow(Queued_write(1, "w2", "account.create", "a1", 1, "{}", 0, "WAITING", null)) }

        assertFalse(ledger.workspaces().first()[1].firstWriteClosesImport)
    }

    @Test
    fun `the opened workspace is remembered, and one that left is none`() = runBlocking {
        assertNull(ledger.openWorkspace().first())

        ledger.open(w1)
        assertEquals(w1, ledger.openWorkspace().first()?.id)

        ledger.open(WorkspaceId("w9"))
        assertNull(ledger.openWorkspace().first())
    }

    @Test
    fun `Core's figure is shown on the day it was computed for, the estimate after it`() {
        write { entry("o1", "card", -20, "2027-02-04T09:00:00+02:00") }
        assertEquals(Balance(Amount(5_000_000), estimated = false, waiting = 0), balances().getValue("Card"))

        clock.today.value = LocalDate(2027, 2, 4)

        assertEquals(Balance(Amount(-200_000), estimated = true, waiting = 0), balances().getValue("Card"))
    }

    @Test
    fun `an account a write moves is estimated, with what waits counted`() {
        write {
            entry("o1", "card", -20, "2027-02-03T09:00:00+02:00")
            queuedWriteQueries.insertRow(Queued_write(1, "w1", "operation.create", "o1", 1, "{}", 0, "WAITING", null))
            balanceEffectQueries.insertRow(Balance_effect(1, "card"))
        }

        assertEquals(Balance(Amount(-200_000), estimated = true, waiting = 1), balances().getValue("Card"))
        assertFalse(balances().getValue("Cash").estimated)
    }

    @Test
    fun `the categories make a tree`() = runBlocking {
        val tree = ledger.categories(w1).first()

        assertEquals(2, tree.all.size)
        assertEquals("Expenses", tree.root(com.github.melancholic.fintrace.core.domain.Kind.EXPENSE).name)
    }

    @Test
    fun `the workspace's feed has a transfer once and says whether older entries are left`() = runBlocking {
        write {
            entry("o1", "card", -20, "2027-02-03T09:00:00+02:00")
            transfer("t1", "card", "cash", 50, "2027-02-04T09:00:00+02:00")
        }

        val one = ledger.feed(w1, 1).first()
        assertTrue(one.hasOlder)
        val transfer = one.items.single() as Transfer
        assertEquals("card" to "cash", transfer.source.account.id.value to transfer.target.account.id.value)
        assertEquals(Amount(500_000), transfer.source.amount)
        assertTrue(transfer.planned)

        val both = ledger.feed(w1, 2).first()
        assertFalse(both.hasOlder)
        val operation = both.items[1] as Operation
        assertEquals("Groceries", operation.category.name)
        assertEquals(Amount(200_000), operation.amount)
        assertFalse(operation.planned)
        assertEquals("2027-02-03T09:00:00+02:00", operation.at.toString())
    }

    @Test
    fun `at one instant the later id is first, in both feeds`() = runBlocking {
        val at = "2027-02-03T09:00:00+02:00"
        write {
            entry("o1", "card", -1, at)
            entry("o3", "card", -3, at)
            entry("o2", "card", -2, at)
            anchor("n1", "card", 10, at)
        }

        val workspace = ledger.feed(w1, 10).first().items.map { (it as Operation).id.value }
        val account = ledger.feed(AccountId("card"), 10).first().items

        assertEquals(listOf("o3", "o2", "o1"), workspace)
        assertEquals("n1", (account.first() as RecordedBalance).id.value)
        assertEquals(workspace, account.drop(1).map { (it as Operation).id.value })
    }

    @Test
    fun `an account's feed reads a transfer from either side`() = runBlocking {
        write { transfer("t1", "card", "cash", 50, "2027-02-03T09:00:00+02:00") }

        listOf("card", "cash").forEach {
            val transfer = ledger.feed(AccountId(it), 10).first().items.single() as Transfer
            assertEquals("card" to "cash", transfer.source.account.id.value to transfer.target.account.id.value)
        }
    }

    @Test
    fun `only the newest recorded balance can be deleted`() = runBlocking {
        write {
            anchor("n1", "card", 10, "2027-02-01T09:00:00+02:00")
            anchor("n2", "card", 30, "2027-02-02T09:00:00+02:00", difference = -5)
        }

        val (newest, older) = ledger.recordedBalances(AccountId("card")).first()

        assertTrue(newest.deletable)
        assertEquals(Amount(-50_000), newest.difference)
        assertFalse(older.deletable)
        assertEquals(newest, ledger.feed(AccountId("card"), 1).first().items.single())
    }

    @Test
    fun `an entry is read once to fill a form`() = runBlocking {
        write {
            entry("o1", "card", -20, "2027-02-03T09:00:00+02:00")
            transfer("t1", "card", "cash", 50, "2027-02-03T09:00:00+02:00")
        }

        assertEquals(Amount(200_000), ledger.operation(OperationId("o1"))?.amount)
        assertEquals("1.000000", ledger.transfer(TransferId("t1"))?.rate)
        assertNull(ledger.operation(OperationId("t1")))
        assertNull(ledger.transfer(TransferId("o1")))
    }

    @Test
    fun `a flow answers again after a change`() = runBlocking {
        val names = MutableStateFlow(0)
        val collector = launch { ledger.accounts(w1).collect { names.value = it.size } }
        withTimeout(5_000) { names.first { it == 2 } }

        store.current()!!.write { account("bank", "Bank", balance = 1) }

        withTimeout(5_000) { names.first { it == 3 } }
        collector.cancel()
    }
}
