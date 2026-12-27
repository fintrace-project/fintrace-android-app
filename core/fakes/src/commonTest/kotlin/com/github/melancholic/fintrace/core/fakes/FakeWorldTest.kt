package com.github.melancholic.fintrace.core.fakes

import com.github.melancholic.fintrace.core.domain.Amount
import com.github.melancholic.fintrace.core.domain.AnchorId
import com.github.melancholic.fintrace.core.domain.Kind
import com.github.melancholic.fintrace.core.domain.Operation
import com.github.melancholic.fintrace.core.domain.OperationContent
import com.github.melancholic.fintrace.core.domain.OperationId
import com.github.melancholic.fintrace.core.domain.RecordedBalance
import com.github.melancholic.fintrace.core.domain.SessionState
import com.github.melancholic.fintrace.core.domain.SignInResult
import com.github.melancholic.fintrace.core.domain.Stopped
import com.github.melancholic.fintrace.core.domain.SystemCategory
import com.github.melancholic.fintrace.core.domain.Transfer
import com.github.melancholic.fintrace.core.domain.TransferContent
import com.github.melancholic.fintrace.core.domain.TransferId
import com.github.melancholic.fintrace.core.domain.Workspace
import com.github.melancholic.fintrace.core.domain.WorkspaceStatus
import com.github.melancholic.fintrace.core.domain.Write
import com.github.melancholic.fintrace.core.domain.WriteId
import com.github.melancholic.fintrace.core.domain.newId
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val ALL = 1_000

private val NONE_OPEN = listOf(
    Scenario.WORKSPACES,
    Scenario.UNLISTED,
    Scenario.UNLISTED_OFFLINE,
    Scenario.NO_WORKSPACES,
    Scenario.NOT_FETCHED,
    Scenario.NOT_FETCHED_OFFLINE,
    Scenario.SYNCING,
    Scenario.IMPORTING,
    Scenario.GONE,
    Scenario.UNLISTED_SIGN_IN,
    Scenario.SYNCING_ONE,
    Scenario.SLOW_OPEN,
)

class FakeWorldTest {
    private suspend fun FakeWorld.home(): Workspace = assertNotNull(ledger.openWorkspace().first())

    private suspend fun FakeWorld.accounts() = ledger.accounts(home().id).first()

    @Test
    fun `the ledger answers in every scenario`() = runTest {
        Scenario.entries.forEach { scenario ->
            val ledger = FakeWorld(scenario).ledger
            val open = ledger.openWorkspace().first()
            assertEquals(scenario in NONE_OPEN, open == null, scenario.name)
            if (open != null) assertTrue(open in ledger.workspaces().first(), scenario.name)

            ledger.workspaces().first().forEach { workspace ->
                val accounts = ledger.accounts(workspace.id).first()
                val tree = ledger.categories(workspace.id).first()
                val feed = ledger.feed(workspace.id, ALL).first().items
                if (workspace.pulledAt == null) {
                    assertTrue(accounts.isEmpty() && tree.all.isEmpty() && feed.isEmpty())
                } else {
                    Kind.entries.forEach { assertNotNull(tree.others(it).parentId.let { id -> tree[id!!] }) }
                }

                feed.forEach { item ->
                    when (item) {
                        is Operation -> {
                            assertEquals(item, ledger.operation(item.id))
                            assertEquals(item.kind, tree[item.category.id]?.kind)
                        }

                        is Transfer -> assertEquals(item, ledger.transfer(item.id))

                        is RecordedBalance -> error("A balance is not in the workspace's feed")
                    }
                }
                accounts.forEach { account ->
                    val items = ledger.feed(account.id, ALL).first().items
                    assertEquals(ledger.recordedBalances(account.id).first(), items.filterIsInstance<RecordedBalance>())
                    assertEquals(items.sortedByDescending { it.at.epochMicros }, items)
                }
            }
        }
    }

    @Test
    fun `the other interfaces answer in every scenario`() = runTest {
        Scenario.entries.forEach { scenario ->
            val world = FakeWorld(scenario)
            val open = world.ledger.openWorkspace().first()

            val refused = world.outbox.refused().first()
            refused.forEach { assertEquals(it, world.outbox.refused(it.id)) }
            assertNull(world.outbox.refused(WriteId(99)))
            assertEquals(refused.size, world.sync.state.value.refused, scenario.name)
            assertEquals(world.sync.state.value, world.sync.run().also { world.sync.request() })
            assertEquals(world.sync.state.value.waiting + refused.size, world.localData.unsettled())
            open?.let { assertEquals(it.pulledAt == null, world.statistics.totals(it.id).first() == null, scenario.name) }
            assertEquals(LocalDate(2027, 2, 3), world.clock.today.value)
            assertEquals(world.clock.now(), world.clock.at(LocalDateTime(2027, 2, 3, 10, 0)))

            val settings = world.connection.settings.value.copy(baseUrl = "https://other.example")
            world.connection.change(settings)
            assertEquals(settings, world.connection.settings.value)
            assertEquals(SignInResult.DONE, world.session.signIn())
            assertEquals(false, assertIs<SessionState.SignedIn>(world.session.state.value).expired)
            world.session.forget()
            assertEquals(SessionState.SignedOut, world.session.state.value)
            world.localData.erase()
            assertEquals(emptyList(), world.ledger.workspaces().first())
            assertNull(world.ledger.openWorkspace().first())
        }
    }

    @Test
    fun `an ordinary world has one planned entry and one difference`() = runTest {
        val world = FakeWorld(Scenario.ORDINARY)
        val feed = world.ledger.feed(world.home().id, ALL).first().items
        val balances = world.accounts().flatMap { world.ledger.recordedBalances(it.id).first() }

        assertEquals(listOf("Card", "Cash", "Savings"), world.accounts().map { it.name })
        assertTrue(world.accounts().none { it.balance.estimated })
        assertEquals(1, feed.count { (it as? Operation)?.planned == true })
        assertTrue(feed.last().at.day < LocalDate(2026, 12, 10))
        assertEquals(1, balances.count { it.difference != null })
        assertEquals(3, balances.count { it.deletable })
    }

    @Test
    fun `a balance is what its entries add up to`() = runTest {
        // Card: 500 + 2 × 2,000 − 15 × 40 − 4 × 30 − 2 × 100 − 200. Cash: 200 recorded, then 10.
        val ordinary = FakeWorld(Scenario.ORDINARY).accounts().associate { it.name to it.balance.amount }
        assertEquals(mapOf("Card" to units(3_380), "Cash" to units(190), "Savings" to units(1_220)), ordinary)

        val pending = FakeWorld(Scenario.PENDING).accounts().associate { it.name to it.balance.amount }
        assertEquals(units(3_310), pending["Card"])
        assertEquals(units(240), pending["Cash"])
        assertEquals(units(1_250), pending["Savings"])
        assertEquals(units(100), pending["Travel card"])
    }

    @Test
    fun `waiting writes mark the balances they move`() = runTest {
        val world = FakeWorld(Scenario.PENDING)

        assertEquals(
            mapOf("Card" to 2, "Cash" to 1, "Savings" to 1, "Travel card" to 1),
            world.accounts().associate { it.name to it.balance.waiting },
        )
        assertTrue(world.accounts().all { it.balance.estimated })
        assertEquals(listOf("Travel card"), world.accounts().filter { it.pending }.map { it.name })
        assertEquals(Stopped.Offline, world.sync.state.value.stopped)
    }

    @Test
    fun `an account refused takes its expenses along`() = runTest {
        val world = FakeWorld(Scenario.REFUSED)
        val first = world.outbox.refused().first().first()
        assertIs<Write.CreateAccount>(first.write)
        assertEquals(first.waiting, world.outbox.refused().first().count { it.waitsFor == first.id })

        world.outbox.resend(first.id)

        assertEquals(listOf(4L, 5L, 6L, 7L, 8L, 9L), world.outbox.refused().first().map { it.id.seq })
    }

    @Test
    fun `a refused category takes along what was made inside it, and what is in that`() = runTest {
        val world = FakeWorld(Scenario.REFUSED)

        world.outbox.discard(WriteId(6))

        assertEquals(listOf(1L, 2L, 3L, 4L, 5L, 9L), world.outbox.refused().first().map { it.id.seq })
    }

    @Test
    fun `a corrected write is submitted and settled`() = runTest {
        val world = FakeWorld(Scenario.REFUSED)
        val balance = world.outbox.refused().first().last()
        val corrected = (balance.write as Write.RecordBalance).copy(at = world.clock.now())

        world.outbox.correct(balance.id, corrected)

        assertEquals(listOf<Write>(corrected), world.submitted.value)
        assertNull(world.outbox.refused(balance.id))
        world.outbox.discard(WriteId(1))
        assertEquals(5, world.outbox.refused().first().size)
    }

    @Test
    fun `the counts follow what is done to the queue`() = runTest {
        val world = FakeWorld(Scenario.REFUSED)
        val home = world.home().id

        suspend fun assertCounts(waiting: Int, refused: Int) {
            assertEquals(waiting to refused, world.sync.state.value.let { it.waiting to it.refused })
            assertEquals(refused, world.outbox.refused().first().size)
            assertEquals(waiting + refused, world.localData.unsettled())
        }

        assertCounts(waiting = 0, refused = 9)
        world.outbox.submit(home, Write.ArchiveAccount(world.accounts().first().id))
        assertCounts(waiting = 1, refused = 9)
        world.outbox.resend(WriteId(1))
        assertCounts(waiting = 4, refused = 6)
        world.outbox.correct(WriteId(9), world.outbox.refused().first().last().write)
        assertCounts(waiting = 5, refused = 5)
        world.outbox.discard(WriteId(4))
        assertCounts(waiting = 5, refused = 4)
        world.outbox.discard(WriteId(4))
        assertCounts(waiting = 5, refused = 4)
        world.localData.erase()
        assertCounts(waiting = 0, refused = 0)
    }

    @Test
    fun `only a validation error names fields`() = runTest {
        FakeWorld(Scenario.REFUSED).outbox.refused().first().map { it.refusal }.forEach {
            assertEquals(if (it.code == "VALIDATION_FAILED") setOf("name") else emptySet(), it.fields, it.code)
        }
    }

    @Test
    fun `long texts are as long as they get`() = runTest {
        val world = FakeWorld(Scenario.LONG_TEXT)
        val tree = world.ledger.categories(world.home().id).first()
        val feed = world.ledger.feed(world.home().id, ALL).first().items.filterIsInstance<Operation>()

        assertTrue(world.accounts().all { it.name.length == 60 })
        assertEquals(40, tree.children(tree.root(Kind.EXPENSE).id).count { it.system == null })
        assertTrue(feed.all { it.comment?.length == 255 })
        assertEquals(Amount(9_999_999_999_999_900), feed.maxOf { it.amount })
    }

    @Test
    fun `the states of a workspace differ by scenario`() = runTest {
        val empty = FakeWorld(Scenario.EMPTY)
        assertEquals(WorkspaceStatus.NEW, empty.home().status)
        assertTrue(empty.home().firstWriteClosesImport)
        assertEquals(
            SystemCategory.entries.toSet(),
            empty.ledger.categories(empty.home().id).first().all.map { it.system }.toSet(),
        )

        val archived = FakeWorld(Scenario.ARCHIVED)
        assertFalse(archived.home().writable)
        assertEquals(1, archived.accounts().count { it.archived })
        assertEquals(1, archived.ledger.categories(archived.home().id).first().restorable(Kind.EXPENSE).size)

        assertEquals(SessionState.SignedOut, FakeWorld(Scenario.SIGNED_OUT).session.state.value)
        assertTrue(assertIs<SessionState.SignedIn>(FakeWorld(Scenario.SIGN_IN_EXPIRED).session.state.value).expired)
        assertIs<Stopped.ClockAhead>(FakeWorld(Scenario.CLOCK_AHEAD).sync.state.value.stopped)
        assertEquals(Stopped.Failed, FakeWorld(Scenario.FAILED).sync.state.value.stopped)
    }

    @Test
    fun `the many accounts world has eight, two entries waiting and no network`() = runTest {
        val world = FakeWorld(Scenario.MANY_ACCOUNTS)

        assertEquals(8, world.accounts().size)
        assertEquals(2, world.accounts().count { it.balance.waiting > 0 })
        assertEquals(Stopped.Offline, world.sync.state.value.stopped)
    }

    @Test
    fun `the total is Core's last answer, without what is pending, converted in whole cents`() = runTest {
        suspend fun totals(scenario: Scenario) = FakeWorld(scenario).let { assertNotNull(it.statistics.totals(it.home().id).first()).value }
        val ordinary = totals(Scenario.ORDINARY)
        val pending = totals(Scenario.PENDING)

        assertEquals(ordinary.byCurrency, pending.byCurrency)
        assertEquals(Amount(46_790_900), ordinary.converted?.amount)
    }

    @Test
    fun `a currency without a rate is left out of the converted total and named`() = runTest {
        val world = FakeWorld(Scenario.MISSING_RATE)

        val totals = assertNotNull(world.statistics.totals(world.home().id).first()).value

        assertEquals(listOf("GEL"), totals.withoutRate)
        assertTrue(totals.byCurrency.any { it.currency == "GEL" })
        assertEquals(Amount(46_790_900), totals.converted?.amount)
    }

    @Test
    fun `a longer feed is a larger limit`() = runTest {
        val world = FakeWorld(Scenario.ORDINARY)
        val all = world.ledger.feed(world.home().id, ALL).first()
        val page = world.ledger.feed(world.home().id, 5).first()

        assertEquals(all.items.take(5), page.items)
        assertTrue(page.hasOlder)
        assertFalse(all.hasOlder)
    }

    @Test
    fun `a new operation or transfer is on top of the feed, any other write only recorded`() = runTest {
        val world = FakeWorld(Scenario.ORDINARY)
        val home = world.home()
        val (card, cash) = world.accounts()
        val groceries = world.ledger.categories(home.id).first().all.first { it.name == "Groceries" }
        val at = world.clock.now()
        val content = OperationContent(card.id, groceries.id, Kind.EXPENSE, units(20), at, comment = null)
        val writes = listOf(
            Write.CreateOperation(OperationId(newId()), content),
            Write.CreateTransfer(
                TransferId(newId()),
                TransferContent(
                    TransferContent.Leg(card.id, units(50)),
                    TransferContent.Leg(cash.id, units(50)),
                    at,
                    comment = null,
                ),
            ),
            Write.RecordBalance(AnchorId(newId()), cash.id, units(10), at),
        )
        val before = world.ledger.feed(home.id, ALL).first().items

        writes.forEach { world.outbox.submit(home.id, it) }

        val feed = world.ledger.feed(home.id, ALL).first().items
        assertEquals(writes, world.submitted.value)
        assertEquals(before, feed.drop(2))
        assertEquals(units(50), assertIs<Transfer>(feed[0]).source.amount)
        assertEquals("Groceries", assertIs<Operation>(feed[1]).category.name)
        assertTrue(feed.take(2).all { it.pending })
    }

    @Test
    fun `a list not fetched is not an empty one`() = runTest {
        assertNull(FakeWorld(Scenario.UNLISTED).ledger.workspaceList().first())
        assertEquals(emptyList(), FakeWorld(Scenario.NO_WORKSPACES).ledger.workspaceList().first())
    }
}
