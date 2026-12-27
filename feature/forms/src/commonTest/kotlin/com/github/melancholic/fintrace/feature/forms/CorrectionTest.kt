package com.github.melancholic.fintrace.feature.forms

import androidx.lifecycle.SavedStateHandle
import com.github.melancholic.fintrace.core.domain.Account
import com.github.melancholic.fintrace.core.domain.AccountId
import com.github.melancholic.fintrace.core.domain.Amount
import com.github.melancholic.fintrace.core.domain.AnchorId
import com.github.melancholic.fintrace.core.domain.Category
import com.github.melancholic.fintrace.core.domain.Kind
import com.github.melancholic.fintrace.core.domain.OccurredAt
import com.github.melancholic.fintrace.core.domain.Operation
import com.github.melancholic.fintrace.core.domain.OperationContent
import com.github.melancholic.fintrace.core.domain.OperationId
import com.github.melancholic.fintrace.core.domain.Outbox
import com.github.melancholic.fintrace.core.domain.RefusalReason
import com.github.melancholic.fintrace.core.domain.Transfer
import com.github.melancholic.fintrace.core.domain.TransferContent
import com.github.melancholic.fintrace.core.domain.TransferId
import com.github.melancholic.fintrace.core.domain.Write
import com.github.melancholic.fintrace.core.domain.WriteId
import com.github.melancholic.fintrace.core.fakes.FakeWorld
import com.github.melancholic.fintrace.core.fakes.Scenario
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val ID = "01940009-0000-7000-8000-000000000001"

// A microsecond short of a whole second, at another offset than the phone's: as a booked difference is.
private val AT = OccurredAt.parse("2027-02-01T20:59:59.999999+03:00")

@OptIn(ExperimentalCoroutinesApi::class)
class CorrectionTest {
    private val world = FakeWorld(Scenario.ORDINARY)
    private val app = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)

    @BeforeTest
    fun setMain() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @AfterTest
    fun resetMain() = Dispatchers.resetMain()

    private suspend fun workspace() = world.ledger.openWorkspace().first()!!.id

    private suspend fun account(name: String): Account = world.ledger.accounts(workspace()).first().first { it.name == name }

    private suspend fun category(name: String): Category = world.ledger.categories(workspace()).first().all.first { it.name == name }

    private suspend fun entries() = world.ledger.feed(workspace(), limit = 500).first().items

    private fun form(
        id: WriteId,
        saved: SavedStateHandle = SavedStateHandle(),
        outbox: Outbox = world.outbox,
    ) = EntryViewModel(
        EntryRequest(mode = EntryMode.CORRECT, id = id.seq.toString()),
        world.ledger,
        outbox,
        world.clock,
        saved,
        app,
    )

    private fun EntryViewModel.filled() = assertIs<EntryState.Form>(state.value)

    private suspend fun expense(category: String = "Groceries", account: String = "Card") = OperationContent(
        account(account).id,
        category(category).id,
        Kind.EXPENSE,
        Amount(100_000),
        AT,
        "  kept as it was  ",
    )

    // An account that is archived now, as a write made before the archive names it.
    private suspend fun archived(name: String): AccountId {
        val id = account(name).id
        world.archive(id)
        return id
    }

    private suspend fun FakeWorld.archive(id: AccountId) = outbox.submit(workspace(), Write.ArchiveAccount(id))

    @Test
    fun `the form is filled from the refused write, with the reason`() = runTest {
        val id = world.refuse(Write.CreateOperation(OperationId(ID), expense()), "INTERNAL")

        val form = form(id).filled()

        assertEquals("10", form.amount)
        assertEquals("Card", form.account?.name)
        assertEquals("Groceries", form.category?.name)
        assertEquals("  kept as it was  ", form.comment)
        assertEquals(LocalDate(2027, 2, 1), form.day)
        assertEquals(RefusalReason.Unknown("trace-1"), form.reason)
        assertEquals(listOf(EntryType.EXPENSE, EntryType.INCOME), form.types)
        assertTrue(form.ready)
    }

    @Test
    fun `an untouched create goes again as it was, to the microsecond`() = runTest {
        val write = Write.CreateOperation(OperationId(ID), expense())
        val id = world.refuse(write, "INTERNAL")
        val model = form(id)

        model.category(category("Restaurants").id)
        model.save()

        val sent = world.submitted.value.single()
        assertEquals(write.copy(content = write.content.copy(categoryId = category("Restaurants").id)), sent)
        assertNull(world.outbox.refused(id))
        assertTrue(model.done.value)
    }

    @Test
    fun `a change stays a change`() = runTest {
        val entry = entries().filterIsInstance<Operation>().first()
        val write = Write.ReviseOperation(entry.id, expense())
        val id = world.refuse(write, "INTERNAL")
        val model = form(id)

        model.amount("12")
        model.save()

        val sent = assertIs<Write.ReviseOperation>(world.submitted.value.single())
        assertEquals(entry.id, sent.id)
        assertEquals(Amount(120_000), sent.content.amount)
    }

    @Test
    fun `an expense may become income, not a transfer`() = runTest {
        val id = world.refuse(Write.CreateOperation(OperationId(ID), expense()), "INTERNAL")
        val model = form(id)

        model.type(EntryType.INCOME)
        model.save()

        val sent = assertIs<Write.CreateOperation>(world.submitted.value.single())
        assertEquals(Kind.INCOME, sent.content.kind)
    }

    @Test
    fun `an archived category is left unchosen, and the button waits for another`() = runTest {
        val content = expense()
        world.outbox.submit(workspace(), Write.ArchiveCategory(content.categoryId))
        val id = world.refuse(Write.CreateOperation(OperationId(ID), content), "CATEGORY_ARCHIVED")
        val model = form(id)
        val sent = world.submitted.value.size

        assertNull(model.filled().category)
        assertFalse(model.filled().ready)
        model.save()
        assertEquals(sent, world.submitted.value.size)

        model.category(category("Restaurants").id)
        assertTrue(model.filled().ready)
    }

    @Test
    fun `what can be used again by now is kept`() = runTest {
        val id = world.refuse(Write.CreateOperation(OperationId(ID), expense()), "CATEGORY_ARCHIVED")

        assertEquals("Groceries", form(id).filled().category?.name)
    }

    @Test
    fun `an archived account is left unchosen, its currency still said`() = runTest {
        val content = expense()
        val card = archived("Card")
        val id = world.refuse(Write.CreateOperation(OperationId(ID), content.copy(accountId = card)), "ACCOUNT_ARCHIVED")

        val form = form(id).filled()

        assertNull(form.account)
        assertEquals("EUR", form.currency)
        assertFalse(form.ready)
    }

    @Test
    fun `a refused transfer stays a transfer, with both its figures`() = runTest {
        val content = TransferContent(
            TransferContent.Leg(account("Card").id, Amount(2_000_000)),
            TransferContent.Leg(account("Savings").id, Amount(2_200_000)),
            AT,
            null,
        )
        val id = world.refuse(Write.CreateTransfer(TransferId(ID), content), "INTERNAL")
        val model = form(id)

        assertEquals(listOf(EntryType.TRANSFER), model.filled().types)
        assertTrue(model.filled().twoAmounts)
        model.save()

        assertEquals(Write.CreateTransfer(TransferId(ID), content), world.submitted.value.single())
    }

    @Test
    fun `a write sent or discarded meanwhile is not sent again`() = runTest {
        val id = world.refuse(Write.CreateOperation(OperationId(ID), expense()), "INTERNAL")
        val open = form(id)

        world.outbox.discard(id)
        open.save()

        assertEquals(EntryState.Settled, open.state.value)
        assertTrue(world.submitted.value.isEmpty())
        assertEquals(EntryState.Settled, form(id).state.value)
    }

    @Test
    fun `what was typed survives the process`() = runTest {
        val id = world.refuse(Write.CreateOperation(OperationId(ID), expense()), "INTERNAL")
        val saved = SavedStateHandle()
        form(id, saved).amount("77")

        assertEquals("77", form(id, saved).filled().amount)
        // Under keys no new entry reads.
        assertNull(saved.get<String>("draft.id"))
    }

    private suspend fun balance(
        id: WriteId,
        saved: SavedStateHandle = SavedStateHandle(),
        outbox: Outbox = world.outbox,
    ) = BalanceViewModel(account("Cash").id, world.ledger, outbox, world.clock, saved, app, id)

    private fun BalanceViewModel.filled() = assertIs<BalanceState.Form>(state.value)

    private suspend fun refusedBalance(at: OccurredAt): Pair<WriteId, Write.RecordBalance> {
        val write = Write.RecordBalance(AnchorId(ID), account("Cash").id, Amount(800_000), at)
        return world.refuse(write, "ANCHOR_ORDER") to write
    }

    @Test
    fun `a balance behind the newest needs a later time, and keeps its figure and id`() = runTest {
        val newest = world.ledger.recordedBalances(account("Cash").id).first().first().at
        val (id, write) = refusedBalance(OccurredAt(newest.epochMicros - 86_400_000_000, newest.offset))
        val model = balance(id)

        assertEquals("80", model.filled().amount)
        assertEquals(RefusalReason.NewerBalance, model.filled().reason)
        assertEquals(BalanceState.Problem.BEFORE_NEWEST, model.filled().problem)
        assertFalse(model.filled().ready)

        model.day(world.clock.today.value)
        model.save()

        val sent = assertIs<Write.RecordBalance>(world.submitted.value.single())
        assertEquals(write.id, sent.id)
        assertEquals(write.value, sent.value)
        assertTrue(sent.at.epochMicros > newest.epochMicros)
        assertNull(world.outbox.refused(id))
    }

    @Test
    fun `an untouched balance keeps its instant and offset`() = runTest {
        val (id, write) = refusedBalance(AT)
        val model = balance(id)

        model.amount("81")
        model.save()

        assertEquals(write.copy(value = Amount(810_000)), world.submitted.value.single())
    }

    @Test
    fun `a balance discarded while its form is open is not recorded`() = runTest {
        val (id, _) = refusedBalance(AT)
        val open = balance(id)

        world.outbox.discard(id)
        open.save()

        assertEquals(BalanceState.Settled, open.state.value)
        assertTrue(world.submitted.value.isEmpty())
    }

    private suspend fun exchange(
        source: String,
        target: String,
        leaves: Long,
        arrives: Long
    ) = TransferContent(
        TransferContent.Leg(account(source).id, Amount(leaves)),
        TransferContent.Leg(account(target).id, Amount(arrives)),
        AT,
        null,
    )

    private fun sentTransfer() = assertIs<Write.CreateTransfer>(world.submitted.value.last()).content

    // Card is in euros, Savings in dollars.
    private suspend fun exchangeOffAnArchivedCard(): EntryViewModel {
        val content = exchange("Card", "Savings", 2_000_000, 2_200_000)
        archived("Card")
        return form(world.refuse(Write.CreateTransfer(TransferId(ID), content), "ACCOUNT_ARCHIVED"))
    }

    @Test
    fun `a swap with one side unchosen keeps each figure with its account`() = runTest {
        val model = exchangeOffAnArchivedCard()

        model.swap()
        model.target(account("Cash").id)
        model.save()

        assertEquals(Amount(2_200_000), sentTransfer().source.amount)
        assertEquals(Amount(2_000_000), sentTransfer().target.amount)
    }

    @Test
    fun `picking the other side for an unchosen one keeps each figure with its account`() = runTest {
        val model = exchangeOffAnArchivedCard()

        model.account(account("Savings").id)
        model.target(account("Cash").id)
        model.save()

        assertEquals(Amount(2_200_000), sentTransfer().source.amount)
        assertEquals(Amount(2_000_000), sentTransfer().target.amount)
    }

    @Test
    fun `two figures of one currency stay two when an archived side is replaced`() = runTest {
        val content = exchange("Card", "Cash", 1_000_000, 980_000)
        val travel = AccountId("01940009-0000-7000-8000-0000000000aa")
        world.outbox.submit(workspace(), Write.CreateAccount(travel, "Travel", "EUR", null, null))
        archived("Cash")
        val model = form(world.refuse(Write.CreateTransfer(TransferId(ID), content), "ACCOUNT_ARCHIVED"))

        model.target(travel)
        assertTrue(model.filled().twoAmounts)
        model.save()

        assertEquals(Amount(980_000), sentTransfer().target.amount)
    }

    @Test
    fun `picking the time a balance already shows keeps its instant`() = runTest {
        val (id, write) = refusedBalance(AT)
        val model = balance(id)
        val shown = checkNotNull(model.filled().time)

        model.time(LocalTime(shown.hour, shown.minute))
        model.save()

        assertEquals(write.at, assertIs<Write.RecordBalance>(world.submitted.value.single()).at)
    }

    @Test
    fun `a change stays on the entry's own archived account`() = runTest {
        val entry = entries().filterIsInstance<Operation>().first { it.account.name == "Card" }
        val content = expense("Restaurants")
        archived("Card")
        world.outbox.submit(workspace(), Write.ArchiveCategory(content.categoryId))
        val model = form(world.refuse(Write.ReviseOperation(entry.id, content), "CATEGORY_ARCHIVED"))

        assertEquals("Card", model.filled().account?.name)
        assertTrue(model.filled().accounts.any { it.name == "Card" })
        model.category(category("Groceries").id)
        model.save()

        assertEquals(entry.account.id, assertIs<Write.ReviseOperation>(world.submitted.value.last()).content.accountId)
    }

    @Test
    fun `a change keeps the entry's own archived category`() = runTest {
        val entry = entries().filterIsInstance<Operation>().first { it.kind == Kind.EXPENSE && it.account.name == "Card" }
        val content = expense().copy(categoryId = entry.category.id)
        world.outbox.submit(workspace(), Write.ArchiveCategory(entry.category.id))
        val model = form(world.refuse(Write.ReviseOperation(entry.id, content), "INTERNAL"))

        assertEquals(entry.category.id, model.filled().category?.id)
        model.category(category("Restaurants").id)
        // And it can be gone back to.
        assertTrue(model.filled().tiles.any { it.id == entry.category.id })
        model.category(entry.category.id)

        assertTrue(model.filled().ready)
    }

    @Test
    fun `a change of a transfer keeps an archived account on its own side alone`() = runTest {
        val entry = entries().filterIsInstance<Transfer>().first()
        val content = TransferContent(
            TransferContent.Leg(entry.source.account.id, Amount(10_000)),
            TransferContent.Leg(entry.target.account.id, Amount(10_000)),
            AT,
            null,
        )
        world.archive(entry.source.account.id)
        val model = form(world.refuse(Write.ReviseTransfer(entry.id, content), "INTERNAL"))

        assertEquals(entry.source.account.id, model.filled().account?.id)
        assertTrue(model.filled().targets.none { it.id == entry.source.account.id })
        model.swap()

        assertNull(model.filled().target)
        assertFalse(model.filled().ready)
    }

    @Test
    fun `a draft of another write is not taken for this one`() = runTest {
        val saved = SavedStateHandle()
        val cash = account("Cash").id
        val first = world.refuse(Write.RecordBalance(AnchorId(ID), cash, Amount(800_000), AT), "INTERNAL")
        val second = world.refuse(Write.RecordBalance(AnchorId("other"), cash, Amount(10_000), AT), "INTERNAL")
        balance(first, saved)

        assertEquals("1", balance(second, saved).filled().amount)
    }

    @Test
    fun `an entry draft of another write is not taken for this one`() = runTest {
        val saved = SavedStateHandle()
        val first = world.refuse(Write.CreateOperation(OperationId(ID), expense()), "INTERNAL")
        val second = world.refuse(Write.CreateOperation(OperationId("other"), expense().copy(amount = Amount(10_000))), "INTERNAL")
        form(first, saved).amount("77")

        assertEquals("1", form(second, saved).filled().amount)
    }

    // Sent or discarded between the form's last look and its save.
    private fun settling() = object : Outbox by world.outbox {
        var settled = false

        override suspend fun refused(id: WriteId) = if (settled) null else world.outbox.refused(id)
    }

    @Test
    fun `an entry saved too late says so, and does not close as if sent`() = runTest {
        val outbox = settling()
        val id = world.refuse(Write.CreateOperation(OperationId(ID), expense()), "INTERNAL")
        val model = form(id, outbox = outbox)

        outbox.settled = true
        model.save()

        assertEquals(EntryState.Settled, model.state.value)
        assertFalse(model.done.value)
    }

    @Test
    fun `a balance saved too late says so`() = runTest {
        val outbox = settling()
        val (id, _) = refusedBalance(AT)
        val model = balance(id, outbox = outbox)

        outbox.settled = true
        model.save()

        assertEquals(BalanceState.Settled, model.state.value)
        assertFalse(model.done.value)
    }

    @Test
    fun `an account the phone does not hold lends no currency`() = runTest {
        val content = expense().copy(accountId = AccountId("gone"))
        val id = world.refuse(Write.CreateOperation(OperationId(ID), content), "NOT_FOUND")

        assertNull(form(id).filled().currency)
    }

    @Test
    fun `two currencies made one need one figure`() = runTest {
        val content = exchange("Card", "Savings", 2_000_000, 2_200_000)
        val model = form(world.refuse(Write.CreateTransfer(TransferId(ID), content), "INTERNAL"))

        model.target(account("Cash").id)

        assertFalse(model.filled().twoAmounts)
        assertTrue(model.filled().ready)
    }

    @Test
    fun `the newest balance's own minute, confirmed, means the moment after it`() = runTest {
        val newest = world.ledger.recordedBalances(account("Cash").id).first().first().at
        val (id, _) = refusedBalance(newest)
        val model = balance(id)
        val shown = checkNotNull(model.filled().time)

        model.time(LocalTime(shown.hour, shown.minute))

        assertNull(model.filled().problem)
    }

    @Test
    fun `there and back between accounts and currencies keeps both figures`() = runTest {
        val model = exchangeOffAnArchivedCard()

        model.account(account("Cash").id)
        model.swap()
        model.swap()
        model.save()

        assertEquals(Amount(2_000_000), sentTransfer().source.amount)
        assertEquals(Amount(2_200_000), sentTransfer().target.amount)
    }

    @Test
    fun `a swap exchanges the figures where an account is not held by the phone`() = runTest {
        val content = TransferContent(
            TransferContent.Leg(AccountId("gone"), Amount(2_000_000)),
            TransferContent.Leg(account("Savings").id, Amount(2_200_000)),
            AT,
            null,
        )
        val model = form(world.refuse(Write.CreateTransfer(TransferId(ID), content), "NOT_FOUND"))

        model.swap()

        assertEquals("220", model.filled().amount)
        assertEquals("200", model.filled().arrival)
    }
}
