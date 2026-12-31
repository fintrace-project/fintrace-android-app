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
import com.github.melancholic.fintrace.core.domain.OperationContent
import com.github.melancholic.fintrace.core.domain.OperationId
import com.github.melancholic.fintrace.core.domain.TransferContent
import com.github.melancholic.fintrace.core.domain.TransferId
import com.github.melancholic.fintrace.core.domain.Write
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

private const val TODAY = "2027-02-03"
private const val MORNING = "2027-02-03T09:00:00+02:00"

// Amounts are whole units.
class RebuildTest {
    private val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
    private val database = LocalDatabase(driver)
    private var seq = 0L

    @BeforeTest
    fun fill() {
        databaseSchema.create(driver)
        with(database) {
            workspace("w1")
            account("card", "Card", balance = 480)
            account("cash", "Cash", balance = 100)
            category("root", "Expenses", code = "EXPENSE_ROOT")
            category("groceries", "Groceries", parent = "root")
            category("bread", "Bread", parent = "groceries")
            category("rye", "Rye", parent = "bread")
            category("fun", "Fun", parent = "root")
            anchor("b1", "card", 500, "2027-02-01T09:00:00+02:00")
            anchor("b2", "cash", 100, "2027-02-01T09:00:00+02:00")
            entry("o1", "card", -20, "2027-02-02T09:00:00+02:00")
        }
    }

    @AfterTest
    fun close() = driver.close()

    private fun queue(
        write: Write,
        state: String = "WAITING",
        workspace: String = "w1"
    ) {
        val stored = write.stored()
        database.queuedWriteQueries.insertRow(
            Queued_write(++seq, workspace, stored.type, stored.entityId, stored.format.toLong(), stored.payload, 0, state, null),
        )
    }

    private fun applied(vararg writes: Write) {
        writes.forEach { queue(it) }
        database.rebuild("w1")
    }

    private fun units(value: Long) = Amount(value * 10_000)

    private fun expense(
        amount: Long,
        account: String = "card",
        at: String = MORNING,
        kind: Kind = Kind.EXPENSE
    ) = OperationContent(AccountId(account), CategoryId("groceries"), kind, units(amount), OccurredAt.parse(at), null)

    private fun moved(
        amount: Long,
        from: String = "card",
        to: String = "cash",
        arriving: Long = amount
    ) = TransferContent(
        TransferContent.Leg(AccountId(from), units(amount)),
        TransferContent.Leg(AccountId(to), units(arriving)),
        OccurredAt.parse(MORNING),
        "note",
    )

    private fun accounts() = database.accountRowQueries.accounts(TODAY, "w1").executeAsList().associateBy { it.id }

    private fun balances() = accounts().mapValues { it.value.estimate / 10_000 }

    private fun waiting() = accounts().mapValues { it.value.waiting }

    private fun feed() = database.entryRowQueries.workspaceFeed("w1", 100).executeAsList()

    private fun categories() = database.categoryRowQueries.ofWorkspace("w1").executeAsList().associateBy { it.id }

    @Test
    fun `a new expense and income are on the feed as pending, and in the balance`() {
        applied(
            Write.CreateOperation(OperationId("o2"), expense(30)),
            Write.CreateOperation(OperationId("o3"), expense(50, kind = Kind.INCOME)),
        )

        assertEquals(mapOf("card" to 500L, "cash" to 100L), balances())
        assertEquals(mapOf("card" to 2L, "cash" to 0L), waiting())
        assertEquals(listOf("o3" to 1L, "o2" to 1L, "o1" to 0L), feed().map { it.id to it.pending })
    }

    @Test
    fun `an expense moved to another account moves both balances`() {
        applied(Write.ReviseOperation(OperationId("o1"), expense(25, account = "cash")))

        assertEquals(mapOf("card" to 500L, "cash" to 75L), balances())
        assertEquals(mapOf("card" to 1L, "cash" to 1L), waiting())
        assertEquals("cash", feed().single().account_id)
    }

    @Test
    fun `a cancelled operation is gone from the feed and the balance`() {
        applied(Write.CancelOperation(OperationId("o1")))

        assertEquals(500, balances()["card"])
        assertEquals(1, waiting()["card"])
        assertEquals(emptyList(), feed())
    }

    private fun changedDays() = database.entryRowQueries.changedExpenseDays("w1").executeAsList().toSet()

    @Test
    fun `an expense added, moved to another day or cancelled changes the days it was and is on`() {
        assertEquals(emptySet(), changedDays())

        applied(Write.CreateOperation(OperationId("o2"), expense(30)))
        assertEquals(setOf("2027-02-03"), changedDays())

        applied(Write.ReviseOperation(OperationId("o1"), expense(25, at = "2027-01-31T09:00:00+02:00")))
        assertEquals(setOf("2027-01-31", "2027-02-02", "2027-02-03"), changedDays())

        applied(Write.CancelOperation(OperationId("o1")))
        assertEquals(setOf("2027-01-31", "2027-02-02", "2027-02-03"), changedDays())
    }

    @Test
    fun `an income or a transfer changes no day's expenses, a landed expense does until it is pulled`() {
        applied(
            Write.CreateOperation(OperationId("o2"), expense(50, kind = Kind.INCOME)),
            Write.CreateTransfer(TransferId("t1"), moved(10)),
        )
        assertEquals(emptySet(), changedDays())

        queue(Write.CancelOperation(OperationId("o1")), state = "LANDED")
        database.rebuild("w1")

        assertEquals(setOf("2027-02-02"), changedDays())
    }

    @Test
    fun `a transfer is made, changed and cancelled with both its sides`() {
        applied(Write.CreateTransfer(TransferId("t1"), moved(10, arriving = 11)))
        assertEquals(mapOf("card" to 470L, "cash" to 111L), balances())
        assertEquals(listOf("t1", "o1"), feed().map { it.id })
        assertEquals("note", feed().first().comment)

        applied(Write.ReviseTransfer(TransferId("t1"), moved(5, from = "cash", to = "card")))
        assertEquals(mapOf("card" to 485L, "cash" to 95L), balances())
        assertEquals(mapOf("card" to 2L, "cash" to 2L), waiting())

        applied(Write.CancelTransfer(TransferId("t1")))
        assertEquals(mapOf("card" to 480L, "cash" to 100L), balances())
        assertEquals(listOf("o1"), feed().map { it.id })
    }

    @Test
    fun `a new account opens with its balance, and takes an expense made after it`() {
        applied(
            Write.CreateAccount(
                AccountId("a9"),
                "Savings",
                "EUR",
                null,
                InitialBalance(units(200), OccurredAt.parse("2027-02-02T09:00:00+02:00"))
            ),
            Write.CreateOperation(OperationId("o2"), expense(30, account = "a9")),
        )

        assertEquals(170, balances()["a9"])
        assertEquals(2, waiting()["a9"])
        assertNull(accounts().getValue("a9").core_balance)
        assertEquals("a9", database.anchorRowQueries.ofAccount("a9").executeAsOne().id)
    }

    @Test
    fun `an account is renamed, archived and restored with Core's figure kept`() {
        applied(
            Write.ReviseAccount(AccountId("card"), "Card at home", "icon.card"),
            Write.ArchiveAccount(AccountId("card")),
        )

        val card = accounts().getValue("card")
        assertEquals("Card at home" to "icon.card", card.name to card.icon)
        assertEquals(1, card.archived)
        assertEquals(4_800_000, card.core_balance)
        assertEquals(false, card.moved)

        applied(Write.RestoreAccount(AccountId("card")))
        assertEquals(0, accounts().getValue("card").archived)
    }

    @Test
    fun `a category is added, changed and moved`() {
        applied(
            Write.CreateCategory(CategoryId("c9"), Kind.EXPENSE, CategoryContent(CategoryId("fun"), "Games", null)),
            Write.ReviseCategory(CategoryId("bread"), CategoryContent(CategoryId("fun"), "Cakes", "icon.cake")),
        )

        val added = categories().getValue("c9")
        assertEquals(listOf("Games", "fun", "EXPENSE"), listOf(added.name, added.parent_id, added.kind))
        val changed = categories().getValue("bread")
        assertEquals(listOf("Cakes", "fun", "icon.cake"), listOf(changed.name, changed.parent_id, changed.icon))
    }

    @Test
    fun `archiving a category takes all under it, a restore brings one back`() {
        applied(Write.ArchiveCategory(CategoryId("groceries")))
        assertEquals(setOf("groceries", "bread", "rye"), categories().filterValues { it.archived == 1L }.keys)

        applied(Write.RestoreCategory(CategoryId("groceries")))
        assertEquals(setOf("bread", "rye"), categories().filterValues { it.archived == 1L }.keys)
    }

    @Test
    fun `a recorded balance stands over what came before it, and is deleted`() {
        applied(Write.RecordBalance(AnchorId("b9"), AccountId("card"), units(300), OccurredAt.parse(MORNING)))
        assertEquals(300, balances()["card"])
        assertEquals(1, waiting()["card"])

        applied(Write.DeleteBalance(AnchorId("b9"), AccountId("card")))
        assertEquals(480, balances()["card"])

        applied(Write.DeleteBalance(AnchorId("b1"), AccountId("card")))
        assertEquals(-20, balances()["card"])
    }

    @Test
    fun `a landed write counts and is not pending, a refused one is not there`() {
        queue(Write.CreateOperation(OperationId("o2"), expense(30)), state = "LANDED")
        queue(Write.CreateOperation(OperationId("o3"), expense(70)), state = "REFUSED")
        database.rebuild("w1")

        assertEquals(450, balances()["card"])
        assertEquals(0, waiting()["card"])
        assertEquals(listOf("o2" to 0L, "o1" to 0L), feed().map { it.id to it.pending })
    }

    @Test
    fun `a create already pulled is not applied twice, a change behind it is`() {
        queue(Write.CreateOperation(OperationId("o1"), expense(99)), state = "ATTEMPTED")
        database.rebuild("w1")
        assertEquals(480, balances()["card"])

        applied(Write.ReviseOperation(OperationId("o1"), expense(25)))
        assertEquals(475, balances()["card"])
    }

    @Test
    fun `a change of what is no longer there does nothing`() {
        applied(
            Write.ReviseOperation(OperationId("gone"), expense(25)),
            Write.CancelTransfer(TransferId("gone")),
            Write.ReviseAccount(AccountId("gone"), "Gone", null),
            Write.ArchiveCategory(CategoryId("gone")),
            Write.DeleteBalance(AnchorId("gone"), AccountId("card")),
        )

        assertEquals(mapOf("card" to 480L, "cash" to 100L), balances())
        assertEquals(listOf("o1"), feed().map { it.id })
        assertEquals(0, waiting()["card"])
    }

    @Test
    fun `a write this version cannot read is left in the queue, the others applied`() {
        database.queuedWriteQueries.insertRow(Queued_write(++seq, "w1", "loan.create", "x", 9, "{}", 0, "WAITING", null))
        applied(Write.CreateOperation(OperationId("o2"), expense(30)))

        assertEquals(450, balances()["card"])
        assertEquals(2, database.queuedWriteQueries.unsettled().executeAsOne())
    }

    @Test
    fun `rebuilding twice changes nothing, and leaves another workspace's writes`() {
        database.workspace("w2", position = 1)
        database.account("other", "Other", balance = 0, workspace = "w2")
        queue(Write.CreateOperation(OperationId("o8"), expense(5, account = "other")), workspace = "w2")
        applied(Write.CreateOperation(OperationId("o2"), expense(30)))
        database.rebuildAll()
        val once = feed() to accounts()

        database.rebuild("w1")

        assertEquals(once, feed() to accounts())
        assertEquals(1, database.accountRowQueries.accounts(TODAY, "w2").executeAsOne().waiting)
    }
}
