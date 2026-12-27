package com.github.melancholic.fintrace.feature.forms

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModelStore
import com.github.melancholic.fintrace.core.domain.Account
import com.github.melancholic.fintrace.core.domain.Amount
import com.github.melancholic.fintrace.core.domain.Kind
import com.github.melancholic.fintrace.core.domain.Ledger
import com.github.melancholic.fintrace.core.domain.OccurredAt
import com.github.melancholic.fintrace.core.domain.Operation
import com.github.melancholic.fintrace.core.domain.OperationId
import com.github.melancholic.fintrace.core.domain.Outbox
import com.github.melancholic.fintrace.core.domain.PhoneClock
import com.github.melancholic.fintrace.core.domain.SystemCategory
import com.github.melancholic.fintrace.core.domain.Transfer
import com.github.melancholic.fintrace.core.domain.TransferId
import com.github.melancholic.fintrace.core.domain.WorkspaceId
import com.github.melancholic.fintrace.core.domain.Write
import com.github.melancholic.fintrace.core.fakes.FakeWorld
import com.github.melancholic.fintrace.core.fakes.Scenario
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.UtcOffset
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

// A phone whose time and zone can be moved.
private class Phone : PhoneClock {
    var offset = UtcOffset(hours = 2)
    var time = LocalDateTime(2027, 2, 3, 10, 0, 7)
    override val today = MutableStateFlow(LocalDate(2027, 2, 3))

    override fun now() = OccurredAt.of(time, offset)

    override fun at(picked: LocalDateTime) = OccurredAt.of(picked, offset)

    fun moveTo(next: LocalDateTime) {
        time = next
        today.value = next.date
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class EntryViewModelTest {
    private val world = FakeWorld(Scenario.ORDINARY)
    private val phone = Phone()

    // The app's scope, which no page clears.
    private val app = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)

    @BeforeTest
    fun setMain() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @AfterTest
    fun resetMain() = Dispatchers.resetMain()

    private fun form(
        request: EntryRequest = EntryRequest(),
        saved: SavedStateHandle = SavedStateHandle(),
        ledger: Ledger = world.ledger,
    ) = EntryViewModel(request, ledger, world.outbox, phone, saved, app)

    private fun EntryViewModel.filled() = assertIs<EntryState.Form>(state.value)

    private suspend fun FakeWorld.workspace() = ledger.openWorkspace().first()!!.id

    private suspend fun account(name: String, of: FakeWorld = world): Account =
        of.ledger.accounts(of.workspace()).first().first { it.name == name }

    private suspend fun entries(of: FakeWorld = world) = of.ledger.feed(of.workspace(), limit = 500).first().items

    private suspend fun operation(comment: String? = null) = entries().filterIsInstance<Operation>().first { it.comment == comment }

    private fun editing(entry: Operation) = EntryRequest(mode = EntryMode.EDIT, id = entry.id.value)

    private fun written() = world.submitted.value.single()

    @Test
    fun `a new entry is an expense on the account used last, in Others, at now`() = runTest {
        val state = form().filled()

        assertEquals("Card", state.account?.name)
        assertEquals(EntryType.EXPENSE, state.type)
        assertEquals(SystemCategory.EXPENSE_OTHERS, state.category?.system)
        assertTrue(state.category in state.tiles)
        assertNull(state.day)
        assertFalse(state.ready)
    }

    @Test
    fun `the form opens on the account it was asked from`() = runTest {
        val cash = account("Cash")

        assertEquals(cash.id, form(EntryRequest(accountId = cash.id.value)).filled().account?.id)
    }

    @Test
    fun `a figure is read with either separator`() = runTest {
        listOf("12,50", "12.50", "12,5000").forEach { typed ->
            val model = form()

            model.amount(typed)
            model.save()

            val write = world.submitted.value.last() as Write.CreateOperation
            assertEquals(Amount(125_000), write.content.amount, typed)
        }
    }

    @Test
    fun `nothing is added without a figure above zero`() = runTest {
        val model = form()

        listOf("", "0", "0,00", ",").forEach {
            model.amount(it)
            model.save()
        }

        assertTrue(world.submitted.value.isEmpty())
    }

    @Test
    fun `now is read as add is pressed`() = runTest {
        val model = form()
        model.amount("5")
        phone.time = LocalDateTime(2027, 2, 3, 10, 4, 31)

        model.save()

        assertEquals("2027-02-03T10:04:31+02:00", (written() as Write.CreateOperation).content.at.toString())
    }

    @Test
    fun `a second tap adds nothing`() = runTest {
        val model = form()
        model.amount("5")

        model.save()
        model.save()

        assertEquals(1, world.submitted.value.size)
        assertTrue(model.done.value)
    }

    @Test
    fun `the new entry is in the feed, pending`() = runTest {
        val model = form()
        model.amount("5")

        model.save()

        assertTrue(entries().first().pending)
    }

    @Test
    fun `a picked day keeps the time it was picked at`() = runTest {
        val model = form()
        model.amount("5")

        model.day(LocalDate(2027, 2, 2))
        phone.time = LocalDateTime(2027, 2, 3, 11, 0)
        model.save()

        assertEquals("2027-02-02T10:00:07+02:00", (written() as Write.CreateOperation).content.at.toString())
    }

    @Test
    fun `a time picked at now dates the entry today`() = runTest {
        val model = form()

        model.time(LocalTime(8, 30))

        assertEquals(LocalDate(2027, 2, 3), model.filled().day)
        assertEquals(LocalTime(8, 30), model.filled().time)
    }

    @Test
    fun `a later day is planned until it comes`() = runTest {
        phone.moveTo(LocalDateTime(2027, 2, 3, 23, 59))
        val model = form()
        model.day(LocalDate(2027, 2, 4))
        assertTrue(model.filled().planned)

        phone.moveTo(LocalDateTime(2027, 2, 4, 0, 1))

        assertFalse(model.filled().planned)
        assertEquals(LocalDate(2027, 2, 4), model.filled().today)
    }

    @Test
    fun `an entry left at now is dated after midnight and in the zone of then`() = runTest {
        val model = form()
        model.amount("5")

        phone.offset = UtcOffset(hours = -5)
        phone.moveTo(LocalDateTime(2027, 2, 4, 0, 1))
        model.save()

        assertEquals("2027-02-04T00:01:00-05:00", (written() as Write.CreateOperation).content.at.toString())
    }

    @Test
    fun `a date left alone goes back with its own offset`() = runTest {
        val entry = operation("With friends")
        phone.offset = UtcOffset(hours = 9)
        val model = form(editing(entry))

        model.amount("31")
        model.save()

        val write = written() as Write.ReviseOperation
        assertEquals(entry.id, write.id)
        assertEquals(entry.at, write.content.at)
        assertEquals(Amount(310_000), write.content.amount)
        assertEquals("With friends", write.content.comment)
    }

    @Test
    fun `a day picked and picked back leaves the date as it was`() = runTest {
        val entry = operation("With friends")
        phone.offset = UtcOffset(hours = 9)
        val model = form(editing(entry))
        val day = entry.at.day

        model.day(LocalDate(2027, 2, 1))
        model.day(day)
        model.amount("31")
        model.save()

        assertEquals(entry.at, (written() as Write.ReviseOperation).content.at)
    }

    @Test
    fun `saving an entry nothing was changed in writes nothing`() = runTest {
        val model = form(editing(operation("With friends")))

        model.save()

        assertTrue(world.submitted.value.isEmpty())
        assertTrue(model.done.value)
    }

    @Test
    fun `the kind follows the category`() = runTest {
        val model = form()
        model.category(model.filled().tiles.first { it.name == "Groceries" }.id)

        model.type(EntryType.INCOME)

        assertEquals(Kind.INCOME, model.filled().category?.kind)
        assertTrue(model.filled().tiles.all { it.kind == Kind.INCOME })
        model.amount("5")
        model.save()
        val content = (written() as Write.CreateOperation).content
        assertEquals(Kind.INCOME, content.kind)
        assertEquals(SystemCategory.INCOME_OTHERS, model.filled().categories[content.categoryId]?.system)
    }

    @Test
    fun `the category chosen survives a look at the transfer`() = runTest {
        val model = form()
        val groceries = model.filled().tiles.first { it.name == "Groceries" }
        model.category(groceries.id)

        model.type(EntryType.TRANSFER)
        model.type(EntryType.EXPENSE)

        assertEquals(groceries.id, model.filled().category?.id)
    }

    @Test
    fun `the figure stays through a switch to a transfer, which takes it on both sides`() = runTest {
        val model = form()
        model.amount("50")

        model.type(EntryType.TRANSFER)
        model.target(account("Cash").id)
        model.save()

        val content = (written() as Write.CreateTransfer).content
        assertEquals(account("Card").id, content.source.accountId)
        assertEquals(Amount(500_000), content.source.amount)
        assertEquals(Amount(500_000), content.target.amount)
    }

    @Test
    fun `two currencies take two figures`() = runTest {
        val model = form(EntryRequest(transfer = true))
        model.target(account("Savings").id)
        model.amount("200")
        assertTrue(model.filled().twoAmounts)
        assertFalse(model.filled().ready)

        model.arrival("220,5")
        model.save()

        val content = (written() as Write.CreateTransfer).content
        assertEquals(Amount(2_000_000), content.source.amount)
        assertEquals(Amount(2_205_000), content.target.amount)
    }

    @Test
    fun `choosing the other side's account swaps the two`() = runTest {
        val model = form(EntryRequest(transfer = true))
        val from = model.filled().account!!.id
        val to = model.filled().target!!.id

        model.account(to)

        assertEquals(to, model.filled().account?.id)
        assertEquals(from, model.filled().target?.id)
        model.swap()
        assertEquals(from, model.filled().account?.id)
    }

    private suspend fun twoCurrencies(): EntryViewModel {
        val model = form(EntryRequest(transfer = true))
        model.target(account("Savings").id)
        model.amount("200")
        model.arrival("220")
        return model
    }

    private suspend fun evenCurrencyTransfer() =
        entries().filterIsInstance<Transfer>().first { it.source.account.currency == it.target.account.currency }

    private fun editing(entry: Transfer) = EntryRequest(transfer = true, mode = EntryMode.EDIT, id = entry.id.value)

    @Test
    fun `swapped sides take their figures with them`() = runTest {
        val model = twoCurrencies()

        model.swap()
        model.save()

        val content = (written() as Write.CreateTransfer).content
        assertEquals(account("Savings").id, content.source.accountId)
        assertEquals(Amount(2_200_000), content.source.amount)
        assertEquals(Amount(2_000_000), content.target.amount)
    }

    @Test
    fun `picking the other side's account takes the figures along`() = runTest {
        listOf<EntryViewModel.() -> Unit>(
            { account(filled().target!!.id) },
            { target(filled().account!!.id) },
        ).forEach { pick ->
            val model = twoCurrencies()

            model.pick()

            assertEquals("220", model.filled().amount)
            assertEquals("200", model.filled().arrival)
        }
    }

    @Test
    fun `an uneven transfer of one currency keeps both figures when swapped`() = runTest {
        val transfer = evenCurrencyTransfer()
        val more = Amount(transfer.source.amount.tenThousandths + 10_000)
        val uneven = transfer.copy(target = transfer.target.copy(amount = more))
        val ledger = object : Ledger by world.ledger {
            override suspend fun transfer(id: TransferId) = uneven
        }
        val model = form(editing(transfer), ledger = ledger)

        model.swap()
        assertTrue(model.filled().twoAmounts)
        model.save()

        val content = (written() as Write.ReviseTransfer).content
        assertEquals(uneven.target.account.id, content.source.accountId)
        assertEquals(more, content.source.amount)
        assertEquals(uneven.source.amount, content.target.amount)
    }

    @Test
    fun `a side moved to another currency asks for the arriving figure again`() = runTest {
        val savings = account("Savings").id
        listOf<EntryViewModel.() -> Unit>({ account(savings) }, { target(savings) }).forEach { move ->
            val model = form(editing(evenCurrencyTransfer()))

            model.move()

            assertEquals("", model.filled().arrival)
            assertFalse(model.filled().ready)
        }
    }

    @Test
    fun `a figure typed for one currency does not come back after another`() = runTest {
        val model = twoCurrencies()

        model.target(account("Cash").id)
        model.target(account("Savings").id)

        assertEquals("", model.filled().arrival)
    }

    @Test
    fun `a repeat onto an account of another currency asks for the arriving figure`() = runTest {
        val transfer = evenCurrencyTransfer()
        val left = setOf(transfer.source.account.id, account("Savings").id)
        val ledger = object : Ledger by world.ledger {
            override fun accounts(workspace: WorkspaceId) =
                world.ledger.accounts(workspace).map { all -> all.map { it.copy(archived = it.id !in left) } }
        }

        val model = form(EntryRequest(transfer = true, mode = EntryMode.REPEAT, id = transfer.id.value), ledger = ledger)

        assertEquals("Savings", model.filled().target?.name)
        assertEquals("", model.filled().arrival)
        assertFalse(model.filled().ready)
    }

    @Test
    fun `a time picked just after midnight is of the new day`() = runTest {
        val model = form()
        phone.time = LocalDateTime(2027, 2, 4, 0, 0, 20)

        model.time(LocalTime(0, 5))

        assertEquals(LocalDate(2027, 2, 4), model.filled().day)
    }

    private fun outbox(before: suspend () -> Unit) = object : Outbox by world.outbox {
        override suspend fun submit(workspace: WorkspaceId, write: Write) {
            before()
            world.outbox.submit(workspace, write)
        }
    }

    @Test
    fun `an entry saved as the page is closed is still written`() = runTest {
        val gate = CompletableDeferred<Unit>()
        val page = ViewModelStore()
        val model = EntryViewModel(EntryRequest(), world.ledger, outbox { gate.await() }, phone, SavedStateHandle(), app)
        page.put("form", model)
        model.amount("5")
        model.save()

        page.clear()
        gate.complete(Unit)

        assertEquals(1, world.submitted.value.size)
    }

    @Test
    fun `a save that failed can be tried again, as the same entry`() = runTest {
        var fails = true
        val tried = mutableListOf<Write>()
        val outbox = object : Outbox by world.outbox {
            override suspend fun submit(workspace: WorkspaceId, write: Write) {
                tried += write
                if (fails) error("disk full")
                world.outbox.submit(workspace, write)
            }
        }
        val model = EntryViewModel(EntryRequest(), world.ledger, outbox, phone, SavedStateHandle(), app)
        model.amount("5")

        model.save()
        assertFalse(model.done.value)
        assertTrue(model.filled().failed)
        assertEquals("5", model.filled().amount)
        fails = false
        model.save()
        assertFalse(model.filled().failed)

        assertEquals(2, tried.size)
        assertEquals(1, tried.map { (it as Write.CreateOperation).id }.toSet().size)
        assertEquals(1, world.submitted.value.size)
        assertTrue(model.done.value)
    }

    @Test
    fun `an entry is written to the workspace of its form`() = runTest {
        val own = world.workspace()
        val open = MutableStateFlow(world.ledger.openWorkspace().first())
        val ledger = object : Ledger by world.ledger {
            override fun openWorkspace() = open
        }
        val written = mutableListOf<WorkspaceId>()
        val outbox = object : Outbox by world.outbox {
            override suspend fun submit(workspace: WorkspaceId, write: Write) {
                written += workspace
            }
        }
        val model = EntryViewModel(EntryRequest(), ledger, outbox, phone, SavedStateHandle(), app)
        model.amount("5")

        open.value = open.value?.copy(id = WorkspaceId("another"))
        model.save()

        assertEquals(listOf(own), written)
    }

    @Test
    fun `today is read from the clock again when asked`() = runTest {
        val model = form()
        phone.time = LocalDateTime(2027, 2, 4, 7, 0)

        model.checkToday()

        assertEquals(LocalDate(2027, 2, 4), model.filled().today)
    }

    @Test
    fun `an edited transfer stays a transfer`() = runTest {
        val transfer = entries().filterIsInstance<Transfer>().first()

        val state = form(EntryRequest(transfer = true, mode = EntryMode.EDIT, id = transfer.id.value)).filled()

        assertEquals(listOf(EntryType.TRANSFER), state.types)
        assertEquals(transfer.source.account.id, state.account?.id)
    }

    @Test
    fun `delete cancels the entry once`() = runTest {
        val entry = operation("With friends")
        val model = form(editing(entry))

        model.delete()
        model.delete()

        assertEquals(Write.CancelOperation(entry.id), written())
    }

    @Test
    fun `repeat adds a copy at now`() = runTest {
        val entry = operation("With friends")
        val model = form(editing(entry))

        model.repeat()
        assertNull(model.filled().day)
        assertFalse(model.filled().editing)
        model.save()

        val write = written() as Write.CreateOperation
        assertNotEquals(entry.id, write.id)
        assertEquals(entry.amount, write.content.amount)
        assertEquals("With friends", write.content.comment)
        assertEquals(phone.now(), write.content.at)
    }

    @Test
    fun `what was typed comes back after the process was killed`() = runTest {
        val saved = SavedStateHandle()
        val first = form(saved = saved)
        first.amount("12,5")
        first.comment("Bread")
        first.day(LocalDate(2027, 2, 1))
        first.account(account("Cash").id)

        val second = form(saved = saved)

        assertEquals("12,5", second.filled().amount)
        assertEquals("Bread", second.filled().comment)
        assertEquals(LocalDate(2027, 2, 1), second.filled().day)
        assertEquals("Cash", second.filled().account?.name)
        first.save()
        second.save()
        val ids = world.submitted.value.map { (it as Write.CreateOperation).id }
        assertEquals(1, ids.toSet().size)
    }

    @Test
    fun `an edit comes back after the process was killed, its date as it was`() = runTest {
        val entry = operation("With friends")
        val saved = SavedStateHandle()
        form(editing(entry), saved).amount("31")

        val second = form(editing(entry), saved)
        phone.offset = UtcOffset(hours = 9)
        second.save()

        assertEquals(entry.at, (written() as Write.ReviseOperation).content.at)
    }

    // The ledger after another phone's edit of one entry.
    private fun changed(entry: Operation?) = object : Ledger by world.ledger {
        override suspend fun operation(id: OperationId) = entry
    }

    @Test
    fun `an edit restored over an entry changed meanwhile writes nothing by itself`() = runTest {
        val entry = operation("With friends")
        val saved = SavedStateHandle()
        form(editing(entry), saved)
        val newer = entry.copy(amount = Amount(990_000), at = OccurredAt.parse("2027-01-01T08:00:00+01:00"), comment = "Newer")

        val second = form(editing(entry), saved, changed(newer))
        second.save()

        assertTrue(second.done.value)
        assertTrue(world.submitted.value.isEmpty())
    }

    @Test
    fun `an edit restored over an entry changed meanwhile keeps what it started from`() = runTest {
        val entry = operation("With friends")
        val saved = SavedStateHandle()
        form(editing(entry), saved).amount("31")
        val newer = entry.copy(at = OccurredAt.parse("2027-01-01T08:00:00+01:00"), comment = "Newer")

        val second = form(editing(entry), saved, changed(newer))
        second.save()

        val content = (written() as Write.ReviseOperation).content
        assertEquals(entry.at to "With friends", content.at to content.comment)
    }

    @Test
    fun `an edit restored after its entry was deleted says so`() = runTest {
        val entry = operation("With friends")
        val saved = SavedStateHandle()
        form(editing(entry), saved).amount("31")

        val second = form(editing(entry), saved, changed(null))
        second.save()

        assertEquals(EntryState.Gone, second.state.value)
        assertTrue(world.submitted.value.isEmpty())
    }

    @Test
    fun `an entry found gone on saving stays gone whatever changes after`() = runTest {
        val entry = operation("With friends")
        var there: Operation? = entry
        val ledger = object : Ledger by world.ledger {
            override suspend fun operation(id: OperationId) = there
        }
        val model = form(editing(entry), ledger = ledger)
        model.amount("31")
        there = null

        model.save()
        assertEquals(EntryState.Gone, model.state.value)
        phone.moveTo(LocalDateTime(2027, 2, 4, 10, 0))
        model.checkToday()

        assertEquals(EntryState.Gone, model.state.value)
        assertTrue(world.submitted.value.isEmpty())
    }

    @Test
    fun `an edit saved, restored and put back is written`() = runTest {
        val entry = operation("With friends")
        val saved = SavedStateHandle()
        val first = form(editing(entry), saved)
        val before = first.filled().amount
        first.amount("31")
        first.save()

        val second = form(editing(entry), saved)
        second.amount(before)
        second.save()

        val last = world.submitted.value.last() as Write.ReviseOperation
        assertEquals(2, world.submitted.value.size)
        assertEquals(entry.amount, last.content.amount)
    }

    @Test
    fun `a new entry saved before the app was killed is not offered again`() = runTest {
        val entry = operation("With friends")
        val saved = SavedStateHandle()
        form(saved = saved).amount("31")
        val ledger = object : Ledger by world.ledger {
            override suspend fun operation(id: OperationId) = entry.copy(id = id)
        }

        assertTrue(form(saved = saved, ledger = ledger).done.value)
        assertTrue(world.submitted.value.isEmpty())
    }

    @Test
    fun `the route's arguments are not taken for a draft`() = runTest {
        val entry = operation("With friends")
        val saved = SavedStateHandle(mapOf("id" to entry.id.value, "mode" to EntryMode.EDIT, "transfer" to false))

        assertTrue(form(editing(entry), saved).filled().editing)
    }

    @Test
    fun `an entry that is not there says so`() = runTest {
        val model = form(EntryRequest(mode = EntryMode.EDIT, id = "none"))

        assertEquals(EntryState.Gone, model.state.value)
        model.save()
        model.delete()
        assertTrue(world.submitted.value.isEmpty())
    }

    @Test
    fun `an entry deleted meanwhile is not written back`() = runTest {
        val entry = operation("With friends")
        var there = true
        val ledger = object : Ledger by world.ledger {
            override suspend fun operation(id: OperationId) = if (there) world.ledger.operation(id) else null
        }
        val model = form(editing(entry), ledger = ledger)
        model.amount("31")
        there = false

        model.save()

        assertEquals(EntryState.Gone, model.state.value)
        assertTrue(world.submitted.value.isEmpty())
    }

    @Test
    fun `there is no form for an archived workspace`() = runTest {
        val archived = FakeWorld(Scenario.ARCHIVED)

        val model = EntryViewModel(EntryRequest(), archived.ledger, archived.outbox, phone, SavedStateHandle(), app)

        assertEquals(EntryState.Closed.Workspace, model.state.value)
    }

    @Test
    fun `there is no form for an entry of an archived account`() = runTest {
        val entry = operation("With friends")
        val ledger = object : Ledger by world.ledger {
            override fun accounts(workspace: WorkspaceId) =
                world.ledger.accounts(workspace).map { all -> all.map { it.copy(archived = it.id == entry.account.id) } }
        }

        val model = form(editing(entry), ledger = ledger)

        assertEquals(EntryState.Closed.ArchivedAccount("Card"), model.state.value)
    }

    @Test
    fun `there is nothing to enter without an account`() = runTest {
        val empty = FakeWorld(Scenario.EMPTY)

        val model = EntryViewModel(EntryRequest(), empty.ledger, empty.outbox, phone, SavedStateHandle(), app)

        assertEquals(EntryState.Closed.NoAccount, model.state.value)
    }
}
