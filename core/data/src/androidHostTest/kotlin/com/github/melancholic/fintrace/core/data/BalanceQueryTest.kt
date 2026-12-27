package com.github.melancholic.fintrace.core.data

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import com.github.melancholic.fintrace.core.data.db.Account_row
import com.github.melancholic.fintrace.core.data.db.Anchor_row
import com.github.melancholic.fintrace.core.data.db.Entry_row
import com.github.melancholic.fintrace.core.data.db.LocalDatabase
import com.github.melancholic.fintrace.core.domain.OccurredAt
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

private const val TODAY = "2027-02-03"
private const val TOMORROW = "2027-02-04"

// What Core's fn_balance_at_end_of answers over the same rows. Amounts are ten-thousandths.
class BalanceQueryTest {
    private val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
    private val database = LocalDatabase(driver)

    @BeforeTest
    fun fill() {
        databaseSchema.create(driver)
        database.workspace("w1")
        account("card")
        account("cash")
    }

    @AfterTest
    fun close() = driver.close()

    private fun account(id: String, archived: Long = 0) = database.accountRowQueries.insertRow(
        Account_row(0, id, "w1", id, "EUR", null, archived, null, null, 0),
    )

    private fun anchor(
        id: String,
        value: Long,
        at: String,
        account: String = "card",
        layer: Long = 0
    ) {
        val time = OccurredAt.parse(at)
        database.anchorRowQueries.insertRow(
            Anchor_row(
                layer, id, "w1", account, value, null, time.epochMicros, time.offset.totalSeconds.toLong(),
                time.day.toString(), 0, 0,
            ),
        )
    }

    private fun entry(
        id: String,
        amount: Long,
        at: String,
        account: String = "card",
        side: String = "NONE",
        layer: Long = 0,
        removed: Long = 0,
    ) {
        val time = OccurredAt.parse(at)
        database.entryRowQueries.insertRow(
            Entry_row(
                layer, id, side, "w1", account, if (side == "NONE") "EXPENSE" else "TRANSFER",
                "groceries".takeIf { side == "NONE" }, amount, time.epochMicros,
                time.offset.totalSeconds.toLong(), time.day.toString(), null, null, 0, removed,
            ),
        )
    }

    private fun pulled(account: String, today: String) =
        database.accountRowQueries.pulledEstimates(today, "w1").executeAsList().single { it.id == account }.estimate

    // The figure on screen and the one checked against Core must be one formula.
    private fun assertBalance(
        expected: Long,
        account: String = "card",
        today: String = TODAY
    ) {
        val shown = database.accountRowQueries.accounts(today, "w1").executeAsList().single { it.id == account }
        assertEquals(expected, shown.estimate, "shown")
        assertEquals(expected, pulled(account, today), "checked")
    }

    @Test
    fun `of balances tied at one instant the later id counts, whatever their offsets`() {
        anchor("b2", 200, "2027-02-01T09:00:00+02:00")
        anchor("b3", 300, "2027-02-01T07:00:00Z")
        anchor("b1", 100, "2027-02-01T09:00:00+02:00")

        assertBalance(300)
    }

    @Test
    fun `an entry at the recorded balance's instant or before it is inside it`() {
        anchor("b1", 500, "2027-02-01T09:00:00+02:00")
        entry("same", -1, "2027-02-01T09:00:00+02:00")
        entry("same-elsewhere", -2, "2027-02-01T07:00:00Z")
        entry("before", -4, "2027-02-01T08:59:59.999999+02:00")
        entry("back-dated", -8, "2026-11-01T09:00:00+02:00")
        entry("after", -16, "2027-02-01T09:00:00.000001+02:00")

        assertBalance(484)
    }

    @Test
    fun `without a recorded balance every entry up to the day counts`() {
        entry("o1", -20, "1970-01-01T00:00:00Z")
        entry("o2", -5, "1969-12-31T23:00:00Z")
        entry("o3", 100, "2027-02-03T23:59:59.999999+02:00")
        entry("o4", -1000, "2027-02-04T00:00:00+02:00")

        assertBalance(75)
        assertBalance(-925, today = TOMORROW)
        assertBalance(0, account = "cash")
    }

    @Test
    fun `a future entry and a future recorded balance wait for their day`() {
        anchor("b1", 500, "2027-02-01T09:00:00+02:00")
        anchor("b2", 900, "2027-02-04T00:00:00+14:00")
        entry("o1", -60, "2027-02-04T09:00:00+02:00")

        assertBalance(500)
        assertBalance(840, today = TOMORROW)
    }

    @Test
    fun `the day is each row's own, the order is the instant's`() {
        // 10:00 UTC of the 3rd, the 4th where it happened: not yet the balance.
        anchor("b2", 900, "2027-02-04T00:00:00+14:00")
        // 09:00 UTC of the 3rd, on the 3rd.
        anchor("b1", 500, "2027-02-03T09:00:00Z")
        // After b1 and on the 3rd, though the 4th in UTC.
        entry("west", -1, "2027-02-03T23:00:00-12:00")
        // After b1, but on the 4th where it happened.
        entry("east", -2, "2027-02-04T00:30:00+14:00")
        // Before b1 and on the 4th: inside b1.
        entry("inside", -4, "2027-02-04T00:00:00+18:00")

        assertBalance(499)
        // b2 is the newest instant now: only what came after 10:00 UTC counts.
        assertBalance(897, today = TOMORROW)
    }

    @Test
    fun `an entry before the balance's instant on a later day is inside it`() {
        anchor("b1", 500, "2027-02-03T23:00:00-12:00")
        entry("o1", -20, "2027-02-04T01:00:00+02:00")

        assertBalance(500, today = TOMORROW)
    }

    @Test
    fun `a transfer moves both accounts, each against its own recorded balance`() {
        anchor("b1", 500, "2027-02-01T09:00:00+02:00")
        anchor("b2", 100, "2027-02-02T09:00:00+02:00", account = "cash")
        entry("t1", -50, "2027-02-02T08:00:00+02:00", side = "SOURCE")
        entry("t1", 50, "2027-02-02T08:00:00+02:00", account = "cash", side = "TARGET")
        entry("t2", -7, "2027-02-03T08:00:00+02:00", account = "cash", side = "SOURCE")
        entry("t2", 7, "2027-02-03T08:00:00+02:00", side = "TARGET")

        assertBalance(457)
        assertBalance(93, account = "cash")
    }

    @Test
    fun `an archived account keeps its figure`() {
        account("old", archived = 1)
        anchor("b1", 500, "2027-02-01T09:00:00+02:00", account = "old")
        entry("o1", -60, "2027-02-02T09:00:00+02:00", account = "old")

        assertBalance(440, account = "old")
    }

    @Test
    fun `figures at the edges of a Long stay exact`() {
        anchor("b1", Long.MAX_VALUE, "2027-02-01T09:00:00+02:00")
        entry("o1", -1, "2027-02-02T09:00:00+02:00")
        anchor("b2", Long.MIN_VALUE, "2027-02-01T09:00:00+02:00", account = "cash")
        entry("o2", 1, "2027-02-02T09:00:00+02:00", account = "cash")

        assertBalance(Long.MAX_VALUE - 1)
        assertBalance(Long.MIN_VALUE + 1, account = "cash")
    }

    @Test
    fun `rows of pending writes move the shown figure and not the checked one`() {
        anchor("b1", 500, "2027-02-01T09:00:00+02:00")
        entry("o1", -20, "2027-02-02T09:00:00+02:00")
        entry("o1", -20, "2027-02-02T09:00:00+02:00", layer = 1, removed = 1)
        entry("o2", -5, "2027-02-02T09:00:00+02:00", layer = 1)
        anchor("b2", 300, "2027-02-01T10:00:00+02:00", layer = 1)

        assertEquals(295, database.accountRowQueries.accounts(TODAY, "w1").executeAsList().first { it.id == "card" }.estimate)
        assertEquals(480, pulled("card", TODAY))
    }
}
