package com.github.melancholic.fintrace.core.data

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import com.github.melancholic.fintrace.core.data.db.AccountFeed
import com.github.melancholic.fintrace.core.data.db.Account_row
import com.github.melancholic.fintrace.core.data.db.Accounts
import com.github.melancholic.fintrace.core.data.db.Anchor_row
import com.github.melancholic.fintrace.core.data.db.Balance_effect
import com.github.melancholic.fintrace.core.data.db.Category_row
import com.github.melancholic.fintrace.core.data.db.Entry_row
import com.github.melancholic.fintrace.core.data.db.LocalDatabase
import com.github.melancholic.fintrace.core.data.db.Queued_write
import com.github.melancholic.fintrace.core.data.db.Workspace
import com.github.melancholic.fintrace.core.domain.OccurredAt
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

private const val TODAY = "2027-02-03"

// Amounts are whole units here, ten-thousandths in the rows.
private const val UNIT = 10_000L

class LocalDatabaseTest {
    private val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
    private val database = LocalDatabase(driver)

    @BeforeTest
    fun fill() {
        databaseSchema.create(driver)
        database.workspaceQueries.insertRow(
            Workspace("w1", 0, "Personal", "ACTIVE", "EUR", 1, null, 1, null, TODAY, null, gone = 0),
        )
        account("card", "Card", balance = 500)
        account("cash", "Cash", balance = 100)
        database.categoryRowQueries.insertRow(
            Category_row(0, "groceries", "w1", "root", "Groceries", "EXPENSE", null, null, 0, null, 0),
        )
    }

    @AfterTest
    fun close() = driver.close()

    private fun account(
        id: String,
        name: String,
        balance: Long?,
        layer: Long = 0,
        pending: Long = 0
    ) = database.accountRowQueries.insertRow(
        Account_row(layer, id, "w1", name, "EUR", null, 0, balance?.times(UNIT), null, pending),
    )

    private fun anchor(
        id: String,
        account: String,
        value: Long,
        at: String,
        layer: Long = 0,
        removed: Long = 0
    ) {
        val time = OccurredAt.parse(at)
        database.anchorRowQueries.insertRow(
            Anchor_row(
                layer,
                id,
                "w1",
                account,
                value * UNIT,
                null,
                time.epochMicros,
                time.offset.totalSeconds.toLong(),
                time.day.toString(),
                layer,
                removed,
            ),
        )
    }

    private fun entry(
        id: String,
        account: String,
        amount: Long,
        at: String,
        side: String = "NONE",
        layer: Long = 0,
        removed: Long = 0,
    ) {
        val time = OccurredAt.parse(at)
        database.entryRowQueries.insertRow(
            Entry_row(
                layer,
                id,
                side,
                "w1",
                account,
                if (side == "NONE") "EXPENSE" else "TRANSFER",
                "groceries".takeIf { side == "NONE" },
                amount * UNIT,
                time.epochMicros,
                time.offset.totalSeconds.toLong(),
                time.day.toString(),
                null,
                null,
                layer,
                removed,
            ),
        )
    }

    private fun transfer(
        id: String,
        amount: Long,
        at: String,
        layer: Long = 0
    ) {
        entry(id, "card", -amount, at, side = "SOURCE", layer = layer)
        entry(id, "cash", amount, at, side = "TARGET", layer = layer)
    }

    private fun queued(
        seq: Long,
        state: String,
        account: String
    ) {
        database.queuedWriteQueries.insertRow(
            Queued_write(seq, "w1", "operation.create", "o$seq", 1, "{}", 0, state, null),
        )
        database.balanceEffectQueries.insertRow(Balance_effect(seq, account))
    }

    private fun balances(today: String = TODAY): Map<String, Accounts> =
        database.accountRowQueries.accounts(today, "w1").executeAsList().associateBy { it.id }

    private fun estimate(account: String, today: String = TODAY) = balances(today).getValue(account).estimate / UNIT

    private fun workspaceFeed(limit: Long = 100) = database.entryRowQueries.workspaceFeed("w1", limit).executeAsList()

    private fun accountFeed(account: String, limit: Long = 100): List<AccountFeed> =
        database.entryRowQueries.accountFeed(account, limit).executeAsList()

    @Test
    fun `a row of layer 1 stands over the row of layer 0`() {
        entry("o1", "card", -20, "2027-02-03T09:00:00+02:00")
        entry("o1", "cash", -30, "2027-02-02T09:00:00+02:00", layer = 1)
        account("card", "Card at home", balance = 500, layer = 1, pending = 1)

        val row = workspaceFeed().single()

        assertEquals("cash", row.account_id)
        assertEquals(-30 * UNIT, row.amount)
        assertEquals(1, row.pending)
        assertEquals("Card at home", balances().getValue("card").name)
    }

    @Test
    fun `a removed row hides the pulled one`() {
        entry("o1", "card", -20, "2027-02-03T09:00:00+02:00")
        entry("o1", "card", -20, "2027-02-03T09:00:00+02:00", layer = 1, removed = 1)
        anchor("b1", "card", 500, "2027-02-01T09:00:00+02:00")
        anchor("b1", "card", 500, "2027-02-01T09:00:00+02:00", layer = 1, removed = 1)

        assertEquals(emptyList(), workspaceFeed())
        assertEquals(emptyList(), accountFeed("card"))
        assertEquals(0, estimate("card"))
    }

    @Test
    fun `a balance is the newest recorded one and what came after it`() {
        entry("o1", "card", -70, "2027-01-10T09:00:00+02:00")
        anchor("b1", "card", 300, "2027-01-20T09:00:00+02:00")
        anchor("b2", "card", 500, "2027-02-01T09:00:00+02:00")
        entry("o2", "card", -30, "2027-02-01T09:00:00+02:00")
        entry("o3", "card", -20, "2027-02-01T09:00:01+02:00")
        transfer("t1", 100, "2027-02-02T09:00:00+02:00")

        assertEquals(380, estimate("card"))
        assertEquals(100, estimate("cash"))
    }

    @Test
    fun `of two balances at one instant the later id counts`() {
        anchor("b2", "card", 200, "2027-02-01T09:00:00+02:00")
        anchor("b1", "card", 100, "2027-02-01T09:00:00+02:00")

        assertEquals(200, estimate("card"))
    }

    @Test
    fun `a planned entry counts from its own day on`() {
        anchor("b1", "card", 500, "2027-02-01T09:00:00+02:00")
        entry("o1", "card", -60, "2027-02-04T00:30:00+14:00")

        assertEquals(500, estimate("card"))
        assertEquals(440, estimate("card", today = "2027-02-04"))
    }

    @Test
    fun `a landed write moves the balance but is not waiting`() {
        queued(1, "WAITING", "card")
        queued(2, "ATTEMPTED", "card")
        queued(3, "LANDED", "card")
        queued(4, "LANDED", "cash")

        val balances = balances()

        assertEquals(true to 2L, balances.getValue("card").let { it.moved to it.waiting })
        assertEquals(true to 0L, balances.getValue("cash").let { it.moved to it.waiting })
    }

    @Test
    fun `an account Core has not seen has no figure of Core's`() {
        account("new", "New", balance = null, layer = 1, pending = 1)

        assertNull(balances().getValue("new").core_balance)
    }

    @Test
    fun `the workspace feed is newest first with a transfer once`() {
        entry("o1", "card", -20, "2027-02-02T09:00:00+02:00")
        entry("o2", "card", -20, "2027-02-02T10:00:00+05:00")
        entry("o3", "card", -20, "2027-02-02T09:00:00+02:00")
        transfer("t1", 100, "2027-02-03T09:00:00+02:00")

        val feed = workspaceFeed()

        assertEquals(listOf("t1", "o3", "o1", "o2"), feed.map { it.id })
        val moved = feed.first()
        assertEquals("SOURCE", moved.side)
        assertEquals(-100 * UNIT, moved.amount)
        assertEquals("Cash", moved.other_name)
        assertEquals(100 * UNIT, moved.other_amount)
        assertEquals(listOf("t1", "o3"), workspaceFeed(limit = 2).map { it.id })
    }

    @Test
    fun `in an account's feed a balance comes before the operations of its instant`() {
        val at = "2027-02-02T09:00:00+02:00"
        entry("z9", "card", -20, at)
        anchor("b1", "card", 500, at)
        entry("a1", "card", -10, at)
        entry("o1", "card", -10, "2027-02-02T09:00:01+02:00")
        transfer("t1", 100, "2027-02-01T09:00:00+02:00")

        assertEquals(listOf("o1", "b1", "z9", "a1", "t1"), accountFeed("card").map { it.id })
        assertEquals("BALANCE", accountFeed("card")[1].kind)
        val received = accountFeed("cash").single()
        assertEquals("TARGET", received.side)
        assertEquals(100 * UNIT, received.amount)
        assertEquals("Card", received.other_name)
    }
}
