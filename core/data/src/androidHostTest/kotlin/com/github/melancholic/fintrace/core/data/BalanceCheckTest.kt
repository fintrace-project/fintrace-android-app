package com.github.melancholic.fintrace.core.data

import com.github.melancholic.fintrace.core.data.db.Queued_write
import com.github.melancholic.fintrace.core.domain.AccountId
import com.github.melancholic.fintrace.core.domain.Amount
import com.github.melancholic.fintrace.core.domain.Balance
import com.github.melancholic.fintrace.core.domain.CategoryId
import com.github.melancholic.fintrace.core.domain.Kind
import com.github.melancholic.fintrace.core.domain.OccurredAt
import com.github.melancholic.fintrace.core.domain.OperationContent
import com.github.melancholic.fintrace.core.domain.OperationId
import com.github.melancholic.fintrace.core.domain.Write
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpStatusCode
import kotlinx.datetime.LocalDate
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

private val EVERY_PASS = listOf("users/current", "workspaces")

class BalanceCheckTest {
    private val phone = Phone()
    private val core = phone.core

    @AfterTest
    fun close() = phone.close()

    // What one more pass asked about a workspace.
    private fun nextPass(): List<String> {
        core.requests.clear()
        assertNull(phone.pass())
        return core.paths - EVERY_PASS.toSet()
    }

    private fun pullsAgain() = assertEquals(true, "workspaces/w1/feed" in nextPass())

    private fun pullsNothing() = assertEquals(emptyList(), nextPass())

    private fun differ() {
        core.workspace().balances = mapOf("card" to "499", "cash" to "100.5")
    }

    @Test
    fun `figures the rows reach ask for nothing more`() {
        assertNull(phone.pass())

        pullsNothing()
    }

    @Test
    fun `a difference keeps Core's figure and pulls once more`() {
        differ()

        assertNull(phone.pass())

        assertEquals(Balance(Amount(4_990_000), estimated = false, waiting = 0), phone.seen().accounts[0].balance)
        pullsAgain()
        pullsNothing()
    }

    @Test
    fun `a write the pair did not show is brought by the second pull`() {
        // Core's figure holds an expense the feed was read too early for.
        core.workspace().balances = mapOf("card" to "470", "cash" to "100.5")
        phone.pass()
        core.workspace().feed += operationJson("o2", amount = "30")

        pullsAgain()

        assertEquals(3, phone.seen().feed.items.size)
        pullsNothing()
    }

    @Test
    fun `a changed workspace that still differs is pulled once more again`() {
        differ()
        phone.pass()
        phone.pass()
        core.workspace().version++
        phone.pass()

        pullsAgain()
        pullsNothing()
    }

    @Test
    fun `an account Core gave a figure for and the phone has no row of is a difference`() {
        core.workspace().balances += "savings" to "1"

        phone.pass()

        pullsAgain()
        pullsNothing()
    }

    @Test
    fun `a new day's figure that differs asks for a pull`() {
        phone.pass()
        phone.clock.today.value = LocalDate(2027, 2, 4)
        differ()
        assertNull(phone.pass())
        assertEquals(Amount(4_990_000), phone.seen().accounts[0].balance.amount)

        pullsAgain()
        pullsNothing()
    }

    @Test
    fun `a new day's figure with a planned entry come due agrees`() {
        core.workspace().feed += operationJson("o2", amount = "60", at = "2027-02-04T09:00:00+02:00")
        phone.pass()
        phone.clock.today.value = LocalDate(2027, 2, 4)
        core.workspace().balances = mapOf("card" to "440", "cash" to "100.5")
        phone.pass()

        pullsNothing()
    }

    @Test
    fun `rows of queued writes are not compared with Core`() {
        phone.pass()
        phone.database {
            val content = OperationContent(
                AccountId("card"),
                CategoryId("groceries"),
                Kind.EXPENSE,
                Amount(100_000),
                OccurredAt.parse(MOMENT),
                null,
            )
            val write = Write.CreateOperation(OperationId("o9"), content).stored()
            queuedWriteQueries.insertRow(Queued_write(1, "w1", write.type, write.entityId, 1, write.payload, 0, "WAITING", null))
            rebuild("w1")
        }
        core.onWrite = { _, _ -> respond("", HttpStatusCode.ServiceUnavailable) }
        core.workspace().version++
        phone.pass()

        core.requests.clear()
        phone.pass()
        assertEquals(listOf("users/current", "workspaces"), core.paths)
        assertEquals(Balance(Amount(4_900_000), estimated = true, waiting = 1), phone.seen().accounts[0].balance)
    }

    @Test
    fun `a check that cannot be computed fails nothing`() {
        // Two incomes whose sum leaves a Long.
        core.workspace().feed = listOf("o1", "o2").map { operationJson(it, amount = "900000000000000", kind = "INCOME") }

        assertNull(phone.pass())

        assertEquals(Amount(5_000_000), phone.database { accountRowQueries.byId("card").executeAsOne().balance }?.let(::Amount))
        pullsNothing()
    }
}
