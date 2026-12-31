package com.github.melancholic.fintrace.feature.accounts

import androidx.lifecycle.SavedStateHandle
import com.github.melancholic.fintrace.core.domain.AccountId
import com.github.melancholic.fintrace.core.domain.Amount
import com.github.melancholic.fintrace.core.domain.AnchorId
import com.github.melancholic.fintrace.core.domain.Booking
import com.github.melancholic.fintrace.core.domain.CategoryId
import com.github.melancholic.fintrace.core.domain.Kind
import com.github.melancholic.fintrace.core.domain.Ledger
import com.github.melancholic.fintrace.core.domain.Money
import com.github.melancholic.fintrace.core.domain.OccurredAt
import com.github.melancholic.fintrace.core.domain.Operation
import com.github.melancholic.fintrace.core.domain.OperationContent
import com.github.melancholic.fintrace.core.domain.OperationId
import com.github.melancholic.fintrace.core.domain.Outbox
import com.github.melancholic.fintrace.core.domain.Period
import com.github.melancholic.fintrace.core.domain.Refusal
import com.github.melancholic.fintrace.core.domain.RefusedWrite
import com.github.melancholic.fintrace.core.domain.StatisticsFilter
import com.github.melancholic.fintrace.core.domain.WorkspaceId
import com.github.melancholic.fintrace.core.domain.Write
import com.github.melancholic.fintrace.core.domain.WriteId
import com.github.melancholic.fintrace.core.domain.newId
import com.github.melancholic.fintrace.core.fakes.FakeWorld
import com.github.melancholic.fintrace.core.fakes.Scenario
import com.github.melancholic.fintrace.core.ui.FEED_PAGE
import com.github.melancholic.fintrace.core.ui.FirstPull
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant

@OptIn(ExperimentalCoroutinesApi::class)
class AccountViewModelTest {
    @BeforeTest
    fun setMain() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @AfterTest
    fun resetMain() = Dispatchers.resetMain()

    private suspend fun FakeWorld.account(name: String) =
        ledger.accounts(ledger.openWorkspace().first()!!.id).first().first { it.name == name }.id

    private fun TestScope.collected(world: FakeWorld, id: AccountId): AccountViewModel {
        val model =
            AccountViewModel(id, world.ledger, world.outbox, world.statistics, world.sync, world.clock, SavedStateHandle(), this)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { model.state.collect {} }
        return model
    }

    private fun AccountViewModel.loaded() = assertIs<AccountState.Loaded>(state.value)

    private suspend fun FakeWorld.spend(
        account: AccountId,
        at: OccurredAt,
        times: Int
    ) {
        val workspace = ledger.openWorkspace().first()!!.id
        val category = ledger.categories(workspace).first().others(Kind.EXPENSE).id
        repeat(times) {
            outbox.submit(
                workspace,
                Write.CreateOperation(
                    OperationId(newId()),
                    OperationContent(account, category, Kind.EXPENSE, Amount(10_000), at, comment = null),
                ),
            )
        }
    }

    @Test
    fun `planned entries are apart from those of today and before`() = runTest {
        val world = FakeWorld(Scenario.ORDINARY)

        val state = collected(world, world.account("Card")).loaded()

        assertEquals(1, state.planned.size)
        assertTrue(state.past.isNotEmpty())
        assertTrue(state.past.all { it.at.day <= state.today })
        assertTrue(state.editable)
    }

    @Test
    fun `the feed is read on until past what is planned`() = runTest {
        val world = FakeWorld(Scenario.ORDINARY)
        val card = world.account("Card")
        world.spend(card, OccurredAt.parse("2027-03-01T09:00:00+02:00"), times = FEED_PAGE * 2)

        val state = collected(world, card).loaded()

        assertEquals(FEED_PAGE * 2 + 1, state.planned.size)
        assertTrue(state.past.isNotEmpty())
    }

    @Test
    fun `older entries are fetched on request`() = runTest {
        val world = FakeWorld(Scenario.ORDINARY)
        val card = world.account("Card")
        world.spend(card, world.clock.now(), times = FEED_PAGE)
        val model = collected(world, card)
        val first = model.loaded()
        assertTrue(first.hasOlder)

        model.older()

        assertTrue(model.loaded().past.size > first.past.size)
        assertFalse(model.loaded().hasOlder)
    }

    @Test
    fun `nothing is edited in an archived workspace`() = runTest {
        val world = FakeWorld(Scenario.ARCHIVED)

        assertFalse(collected(world, world.account("Card")).loaded().editable)
    }

    private suspend fun FakeWorld.balancesOf(account: AccountId) = ledger.recordedBalances(account).first()

    @Test
    fun `a balance opens with what the entries said, and may be booked`() = runTest {
        val world = FakeWorld(Scenario.ORDINARY)
        val cash = world.account("Cash")
        val (newest, previous) = world.balancesOf(cash)
        val model = collected(world, cash)

        model.open(newest.id)

        val opened = assertNotNull(model.loaded().opened)
        assertEquals(previous, opened.previous)
        assertEquals(newest.value.tenThousandths - newest.difference!!.tenThousandths, opened.said?.tenThousandths)
        assertTrue(opened.newest)
        assertIs<Booking.Open>(opened.booking)
        assertEquals(setOf(newest.id), model.loaded().bookable)
    }

    @Test
    fun `the older one is not the newest and has nothing to book`() = runTest {
        val world = FakeWorld(Scenario.ORDINARY)
        val cash = world.account("Cash")
        val model = collected(world, cash)

        model.open(world.balancesOf(cash).last().id)
        val opened = assertNotNull(model.loaded().opened)
        model.delete(opened.balance.id)
        runCurrent()

        assertFalse(opened.newest)
        assertNull(opened.previous)
        assertEquals(Booking.Never, opened.booking)
        assertTrue(world.submitted.value.isEmpty())
    }

    @Test
    fun `an entry still waiting between two balances puts the booking off`() = runTest {
        val world = FakeWorld(Scenario.ORDINARY)
        val cash = world.account("Cash")
        val (newest) = world.balancesOf(cash)
        val model = collected(world, cash)
        model.open(newest.id)

        world.spend(cash, OccurredAt(newest.at.epochMicros - 1_000_000, newest.at.offset), times = 1)

        assertEquals(Booking.Stale, model.loaded().opened?.booking)
        assertTrue(model.loaded().bookable.isEmpty())
    }

    @Test
    fun `the newest balance is deleted once`() = runTest {
        val world = FakeWorld(Scenario.ORDINARY)
        val cash = world.account("Cash")
        val (newest) = world.balancesOf(cash)
        val model = collected(world, cash)
        model.open(newest.id)

        model.delete(newest.id)
        model.delete(newest.id)
        runCurrent()
        model.delete(newest.id)
        runCurrent()

        assertEquals(listOf<Write>(Write.DeleteBalance(newest.id, cash)), world.submitted.value)
        assertNull(model.loaded().opened)
    }

    @Test
    fun `an archived account is restored once, and nothing is opened or booked on it before`() = runTest {
        val world = FakeWorld(Scenario.ORDINARY)
        val cash = world.account("Cash")
        world.outbox.submit(world.ledger.openWorkspace().first()!!.id, Write.ArchiveAccount(cash))
        val archived = object : Ledger by world.ledger {
            override fun accounts(workspace: WorkspaceId) = combine(world.ledger.accounts(workspace), world.submitted) { all, sent ->
                all.map { if (it.id == cash) it.copy(archived = Write.RestoreAccount(cash) !in sent) else it }
            }
        }
        val model =
            AccountViewModel(cash, archived, world.outbox, world.statistics, world.sync, world.clock, SavedStateHandle(), this)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { model.state.collect {} }
        model.open(world.balancesOf(cash).first().id)
        assertFalse(model.loaded().writable)
        assertNull(model.loaded().opened)
        assertTrue(model.loaded().bookable.isEmpty())

        model.restore()
        runCurrent()
        model.restore()
        runCurrent()

        assertEquals(1, world.submitted.value.count { it == Write.RestoreAccount(cash) })
    }

    @Test
    fun `a day's heading has what was spent from this account alone`() = runTest {
        val world = FakeWorld(Scenario.ORDINARY)
        val cash = world.account("Cash")
        val workspace = world.ledger.openWorkspace().first()!!.id
        val january = Period.Month(YearMonth(2027, 1))
        val day = LocalDate(2027, 1, 13)
        val of = world.statistics.days(workspace, january, StatisticsFilter(setOf(cash))).first()!!.value
        val spent = of.days.first { it.day == day }.spent!!
        val at = OccurredAt.parse("2027-01-13T09:00:00+02:00")
        // In an entry-free month nothing would be asked for.
        val ledger = object : Ledger by world.ledger {
            override fun feed(account: AccountId, limit: Int) = world.ledger.feed(account, limit).map { page ->
                page.copy(items = page.items.map { if (it is Operation) it.copy(at = at, planned = false) else it })
            }
        }

        val model = AccountViewModel(cash, ledger, world.outbox, world.statistics, world.sync, world.clock, SavedStateHandle(), this)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { model.state.collect {} }

        assertTrue(spent > Amount(0))
        assertEquals(listOf(Money(spent, of.currency)), model.loaded().spent[day])
    }

    @Test
    fun `a write that fails shows the failure`() = runTest {
        val world = FakeWorld(Scenario.ORDINARY)
        val cash = world.account("Cash")
        val (newest) = world.balancesOf(cash)
        val failing = object : Outbox by world.outbox {
            override suspend fun submit(workspace: WorkspaceId, write: Write) = error("no room")
        }
        val model =
            AccountViewModel(cash, world.ledger, failing, world.statistics, world.sync, world.clock, SavedStateHandle(), this)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { model.state.collect {} }

        model.delete(newest.id)
        runCurrent()

        assertTrue(model.loaded().failed)
    }

    @Test
    fun `an entry among the refused changes is not offered a second time`() = runTest {
        val world = FakeWorld(Scenario.ORDINARY)
        val cash = world.account("Cash")
        val (newest) = world.balancesOf(cash)
        val at = OccurredAt(newest.at.epochMicros - 1, newest.at.offset)
        val content = OperationContent(cash, CategoryId("c"), Kind.EXPENSE, Amount(1), at, comment = null)
        val refused = RefusedWrite(
            WriteId(1),
            world.ledger.openWorkspace().first()!!,
            Write.CreateOperation(OperationId("refused"), content),
            madeAt = Instant.fromEpochSeconds(0),
            Refusal("NOT_FOUND", emptySet(), traceId = null),
            waitsFor = null,
            waiting = 0,
        )
        val outbox = object : Outbox by world.outbox {
            override fun refused() = flowOf(listOf(refused))
        }
        val model =
            AccountViewModel(cash, world.ledger, outbox, world.statistics, world.sync, world.clock, SavedStateHandle(), this)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { model.state.collect {} }

        model.open(newest.id)

        assertEquals(Booking.Refused, model.loaded().opened?.booking)
        assertTrue(model.loaded().bookable.isEmpty())
    }

    @Test
    fun `a delete that was taken closes the sheet`() = runTest {
        val world = FakeWorld(Scenario.ORDINARY)
        val cash = world.account("Cash")
        val (newest) = world.balancesOf(cash)
        // The balance stays listed, as one Core then refuses to delete comes back.
        val outbox = object : Outbox by world.outbox {
            override suspend fun submit(workspace: WorkspaceId, write: Write) = Unit
        }
        val model =
            AccountViewModel(cash, world.ledger, outbox, world.statistics, world.sync, world.clock, SavedStateHandle(), this)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { model.state.collect {} }
        model.open(newest.id)

        model.delete(newest.id)
        runCurrent()

        assertNull(model.loaded().opened)
    }

    @Test
    fun `a sheet closed by an archive does not reopen with the restore`() = runTest {
        val world = FakeWorld(Scenario.ORDINARY)
        val cash = world.account("Cash")
        val workspace = world.ledger.openWorkspace().first()!!.id
        val model = collected(world, cash)
        model.open(world.balancesOf(cash).first().id)

        world.outbox.submit(workspace, Write.ArchiveAccount(cash))
        runCurrent()
        assertNull(model.loaded().opened)
        world.outbox.submit(workspace, Write.RestoreAccount(cash))
        runCurrent()

        assertNull(model.loaded().opened)
    }

    @Test
    fun `a first balance still waiting is the opening one only with no entry before it`() = runTest {
        val world = FakeWorld(Scenario.ORDINARY)
        val workspace = world.ledger.openWorkspace().first()!!.id
        val jar = AccountId("jar")
        world.outbox.submit(workspace, Write.CreateAccount(jar, "Jar", "EUR", null, initialBalance = null))

        suspend fun opening(account: AccountId): Boolean {
            val id = AnchorId(newId())
            world.outbox.submit(workspace, Write.RecordBalance(id, account, Amount(0), world.clock.now()))
            val model = collected(world, account)
            model.open(id)
            return assertNotNull(model.loaded().opened).opening
        }

        assertTrue(opening(jar))
        assertFalse(opening(world.account("Card")))
    }

    @Test
    fun `before the first pull the page says what it waits for`() = runTest {
        val state = collected(FakeWorld(Scenario.FIRST_PULL), AccountId("none")).state.value

        assertEquals(AccountState.NeverPulled(FirstPull.PULLING), state)
    }

    @Test
    fun `an account that is not there is gone`() = runTest {
        assertIs<AccountState.Gone>(collected(FakeWorld(Scenario.ORDINARY), AccountId("none")).state.value)
    }
}
