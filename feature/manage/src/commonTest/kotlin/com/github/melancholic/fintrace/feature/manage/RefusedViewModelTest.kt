package com.github.melancholic.fintrace.feature.manage

import com.github.melancholic.fintrace.core.domain.Account
import com.github.melancholic.fintrace.core.domain.AccountId
import com.github.melancholic.fintrace.core.domain.Amount
import com.github.melancholic.fintrace.core.domain.AnchorId
import com.github.melancholic.fintrace.core.domain.Category
import com.github.melancholic.fintrace.core.domain.CategoryContent
import com.github.melancholic.fintrace.core.domain.CategoryId
import com.github.melancholic.fintrace.core.domain.Kind
import com.github.melancholic.fintrace.core.domain.Ledger
import com.github.melancholic.fintrace.core.domain.Money
import com.github.melancholic.fintrace.core.domain.OccurredAt
import com.github.melancholic.fintrace.core.domain.Operation
import com.github.melancholic.fintrace.core.domain.OperationContent
import com.github.melancholic.fintrace.core.domain.OperationId
import com.github.melancholic.fintrace.core.domain.Outbox
import com.github.melancholic.fintrace.core.domain.RefusalReason
import com.github.melancholic.fintrace.core.domain.Transfer
import com.github.melancholic.fintrace.core.domain.TransferContent
import com.github.melancholic.fintrace.core.domain.TransferId
import com.github.melancholic.fintrace.core.domain.Workspace
import com.github.melancholic.fintrace.core.domain.WorkspaceId
import com.github.melancholic.fintrace.core.domain.Write
import com.github.melancholic.fintrace.core.domain.WriteId
import com.github.melancholic.fintrace.core.fakes.FakeWorld
import com.github.melancholic.fintrace.core.fakes.Scenario
import com.github.melancholic.fintrace.core.ui.MoneySign
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.coroutines.cancellation.CancellationException
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val NOWHERE = "01940009-0000-7000-8000-000000000001"

@OptIn(ExperimentalCoroutinesApi::class)
class RefusedViewModelTest {
    private val app = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)

    @BeforeTest
    fun setMain() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @AfterTest
    fun resetMain() = Dispatchers.resetMain()

    private fun model(world: FakeWorld, outbox: Outbox = world.outbox) = RefusedViewModel(world.ledger, outbox, world.clock, app)

    private suspend fun RefusedViewModel.listed() = assertIs<RefusedState.Listed>(state.first { it !is RefusedState.Loading })

    private suspend fun FakeWorld.home(): Workspace = checkNotNull(ledger.openWorkspace().first())

    private suspend fun FakeWorld.account(name: String): Account = ledger.accounts(home().id).first().first { it.name == name }

    private suspend fun FakeWorld.category(name: String): Category = ledger.categories(home().id).first().all.first { it.name == name }

    private suspend fun FakeWorld.entries() = ledger.feed(home().id, limit = 500).first().items

    private fun money(whole: Long, currency: String = "EUR") = Money(Amount(whole * 10_000), currency)

    @Test
    fun `what waits for a refused create is under it, through a chain too`() = runTest {
        val listed = model(FakeWorld(Scenario.REFUSED)).listed()

        assertEquals(listOf("Personal"), listed.groups.map { it.name })
        assertEquals(listOf(1L, 4L, 5L, 6L, 9L), listed.cards.map { it.id.seq })
        val account = listed.cards.first()
        assertEquals(listOf(2L, 3L), account.waiting.map { it.id.seq })
        assertEquals(listOf("Travel card", "Travel card"), account.waiting.map { it.waitsFor })
        // The account is not in the ledger: its currency is the refused write's.
        assertEquals(listOf(money(20), money(30)), account.waiting.map { it.figures.single().money })
        val pets = listed.cards.first { it.id.seq == 6L }
        assertEquals(listOf("Pets", "Litter"), pets.waiting.map { it.waitsFor })
        assertEquals(listOf("Litter", "Litter"), pets.waiting.map { it.title.name })
    }

    @Test
    fun `a card says what the write was, why it was refused and what can be done`() = runTest {
        val cards = model(FakeWorld(Scenario.REFUSED)).listed().cards.associateBy { it.id.seq }

        val expense = cards.getValue(4)
        assertEquals(RefusedAction.NEW, expense.title.action)
        assertEquals("Subscriptions", expense.title.name)
        assertEquals("Card", expense.account)
        assertEquals(listOf(RefusedFigure(money(10), MoneySign.MINUS)), expense.figures)
        assertEquals(RefusalReason.CategoryArchived("Subscriptions", RefusalReason.CategoryFix.PICK), expense.reason)
        assertEquals(RefusedEdit.Entry(expense.id, transfer = false), expense.edit)
        assertTrue(expense.resend)

        val gone = cards.getValue(5)
        assertEquals(RefusedAction.CHANGE, gone.title.action)
        assertEquals("Coffee", gone.title.name)
        assertEquals(RefusalReason.Deleted(RefusalReason.Thing.ENTRY), gone.reason)
        assertNull(gone.edit)
        assertEquals(false, gone.resend)

        assertEquals(RefusedEdit.Account(WriteId(1)), cards.getValue(1).edit)
        assertEquals(RefusedEdit.Category(WriteId(6)), cards.getValue(6).edit)
        assertEquals(RefusalReason.NewerBalance, cards.getValue(9).reason)
        assertIs<RefusedEdit.Balance>(cards.getValue(9).edit)
    }

    @Test
    fun `every kind of write has a subject, found through the ledger where it holds an id alone`() = runTest {
        val world = FakeWorld(Scenario.ORDINARY)
        val card = world.account("Card")
        val cash = world.account("Cash")
        val groceries = world.category("Groceries")
        val operation = world.entries().filterIsInstance<Operation>().first { it.category.name == "Groceries" }
        val transfer = world.entries().filterIsInstance<Transfer>().first()
        val balance = world.ledger.recordedBalances(cash.id).first().first()
        val at = world.clock.now()
        val content = OperationContent(card.id, groceries.id, Kind.EXPENSE, Amount(10_000), at, null)
        val legs = TransferContent(TransferContent.Leg(card.id, Amount(10_000)), TransferContent.Leg(cash.id, Amount(10_000)), at, null)
        val category = CategoryContent(checkNotNull(groceries.parentId), "Sweets", null)
        val writes = listOf(
            Write.CreateOperation(OperationId(NOWHERE), content),
            Write.ReviseOperation(operation.id, content),
            Write.CancelOperation(operation.id),
            Write.CreateTransfer(TransferId(NOWHERE), legs),
            Write.ReviseTransfer(transfer.id, legs),
            Write.CancelTransfer(transfer.id),
            Write.CreateAccount(AccountId(NOWHERE), "Travel card", "EUR", null, null),
            Write.ReviseAccount(cash.id, "Wallet", null),
            Write.ArchiveAccount(cash.id),
            Write.RestoreAccount(cash.id),
            Write.CreateCategory(CategoryId(NOWHERE), Kind.EXPENSE, category),
            Write.ReviseCategory(groceries.id, category),
            Write.ArchiveCategory(groceries.id),
            Write.RestoreCategory(groceries.id),
            Write.RecordBalance(AnchorId(NOWHERE), cash.id, Amount(10_000), at),
            Write.DeleteBalance(balance.id, cash.id),
        )
        writes.forEach { world.refuse(it, "INTERNAL") }

        val cards = model(world).listed().cards

        val new = RefusedAction.NEW
        val change = RefusedAction.CHANGE
        val delete = RefusedAction.DELETE
        val between = "Card → Cash"
        assertEquals(
            listOf(
                new to "Groceries",
                change to "Groceries",
                delete to "Groceries",
                new to between,
                change to between,
                delete to "${transfer.source.account.name} → ${transfer.target.account.name}",
                new to "Travel card",
                change to "Cash",
                RefusedAction.ARCHIVE to "Cash",
                RefusedAction.RESTORE to "Cash",
                new to "Sweets",
                change to "Groceries",
                RefusedAction.ARCHIVE to "Groceries",
                RefusedAction.RESTORE to "Groceries",
                new to "Cash",
                delete to "Cash",
            ),
            cards.map { it.title.action to it.title.name },
        )
        // A removal shows the figure of what it would remove.
        assertEquals(operation.amount, cards[2].figures.single().money.amount)
        assertEquals(balance.value, cards[15].figures.single().money.amount)
        // Only what a form can put right offers one.
        assertEquals(listOf(0, 1, 3, 4, 6, 7, 10, 11, 14), cards.indices.filter { cards[it].edit != null })
    }

    @Test
    fun `an unknown thing is still listed`() = runTest {
        val world = FakeWorld(Scenario.ORDINARY)
        world.refuse(Write.CancelOperation(OperationId(NOWHERE)), "INTERNAL")
        world.refuse(Write.ArchiveAccount(AccountId(NOWHERE)), "INTERNAL")
        world.refuse(Write.DeleteBalance(AnchorId(NOWHERE), AccountId(NOWHERE)), "INTERNAL")

        val cards = model(world).listed().cards

        assertEquals(listOf(null, null, null), cards.map { it.title.name })
        assertTrue(cards.all { it.figures.isEmpty() && it.edit == null })
    }

    @Test
    fun `a workspace that takes no writes offers no edit and says why`() = runTest {
        val world = FakeWorld(Scenario.ORDINARY)
        val home = world.home()
        val card = world.account("Card")
        val content = OperationContent(card.id, world.category("Groceries").id, Kind.EXPENSE, Amount(1), world.clock.now(), null)
        world.refuse(
            Write.CreateOperation(OperationId(NOWHERE), content),
            "WORKSPACE_READ_ONLY",
            workspace = home.copy(writable = false),
        )
        world.refuse(
            Write.CreateOperation(OperationId(NOWHERE), content),
            "NOT_FOUND",
            workspace = home.copy(id = WorkspaceId("gone"), name = "Gone", gone = true, writable = false),
        )

        val cards = model(world).listed().cards.associateBy { it.workspaceName }

        val readOnly = cards.getValue("Personal")
        assertNull(readOnly.edit)
        assertEquals(Blocked.READ_ONLY, readOnly.blocked)
        assertTrue(readOnly.resend)
        val gone = cards.getValue("Gone")
        assertNull(gone.edit)
        assertEquals(Blocked.GONE, gone.blocked)
        assertEquals(false, gone.resend)
    }

    @Test
    fun `workspaces come by name`() = runTest {
        val world = FakeWorld(Scenario.ORDINARY)
        val home = world.home()
        world.refuse(Write.ArchiveAccount(AccountId(NOWHERE)), "INTERNAL")
        world.refuse(
            Write.ArchiveAccount(AccountId(NOWHERE)),
            "INTERNAL",
            workspace = home.copy(id = WorkspaceId("holiday"), name = "holiday"),
        )

        assertEquals(listOf("holiday", "Personal"), model(world).listed().groups.map { it.name })
    }

    @Test
    fun `a sent card leaves at once, and a second tap sends nothing`() = runTest {
        val world = FakeWorld(Scenario.REFUSED)
        val gate = CompletableDeferred<Unit>()
        val sent = mutableListOf<WriteId>()
        val slow = object : Outbox by world.outbox {
            override suspend fun resend(id: WriteId) {
                sent += id
                gate.await()
                world.outbox.resend(id)
            }
        }
        val model = model(world, slow)
        model.listed()

        model.resend(WriteId(4))
        model.resend(WriteId(4))
        gate.complete(Unit)

        assertEquals(listOf(WriteId(4)), sent)
        assertEquals(listOf(1L, 5L, 6L, 9L), model.listed().cards.map { it.id.seq })
    }

    @Test
    fun `a discard takes what waited, and the last one leaves the page empty`() = runTest {
        val world = FakeWorld(Scenario.REFUSED)
        val model = model(world)
        model.listed()

        listOf(1L, 4L, 5L, 6L).forEach { model.discard(WriteId(it)) }
        assertEquals(listOf(9L), model.listed().cards.map { it.id.seq })
        model.discard(WriteId(9))

        assertEquals(RefusedState.Empty, model.state.first { it == RefusedState.Empty })
        assertEquals(0, world.sync.state.value.refused)
    }

    @Test
    fun `a failed discard keeps the card and says so`() = runTest {
        val world = FakeWorld(Scenario.REFUSED)
        val broken = object : Outbox by world.outbox {
            override suspend fun discard(id: WriteId) = error("disk full")
        }
        val model = model(world, broken)
        model.listed()

        model.discard(WriteId(4))

        val state = model.state.first { it is RefusedState.Listed && it.failed }
        assertEquals(5, assertIs<RefusedState.Listed>(state).cards.size)
    }

    @Test
    fun `an edit in the open workspace goes to its form, one elsewhere opens that workspace first`() = runTest {
        val world = FakeWorld(Scenario.WORKSPACES)
        val (personal, holiday) = world.ledger.workspaces().first()
        world.ledger.open(personal.id)
        val model = model(world)
        val opened = mutableListOf<RefusedEdit>()
        val switched = mutableListOf<Pair<WorkspaceId, RefusedEdit?>>()
        val here = RefusedEdit.Account(WriteId(1))
        val there = RefusedEdit.Account(WriteId(2))

        model.edit(here, personal.id, { opened += it }, { workspace, edit -> switched += workspace to edit })
        model.edit(there, holiday.id, { opened += it }, { workspace, edit -> switched += workspace to edit })

        assertEquals(listOf<RefusedEdit>(here), opened)
        assertEquals(listOf<Pair<WorkspaceId, RefusedEdit?>>(holiday.id to there), switched)
        assertEquals(holiday.id, world.ledger.openWorkspace().first()?.id)
    }

    @Test
    fun `an account the phone does not hold leaves a figure without a currency`() = runTest {
        val world = FakeWorld(Scenario.ORDINARY)
        world.refuse(Write.RecordBalance(AnchorId(NOWHERE), AccountId(NOWHERE), Amount(300_000), world.clock.now()), "NOT_FOUND")

        assertEquals(listOf(RefusedFigure(money(30, ""), MoneySign.OWN)), model(world).listed().cards.single().figures)
    }

    @Test
    fun `a switch that is cancelled leaves nothing to show later`() = runTest {
        val world = FakeWorld(Scenario.WORKSPACES)
        val (personal, holiday) = world.ledger.workspaces().first()
        world.ledger.open(personal.id)
        val ledger = object : Ledger by world.ledger {
            override suspend fun open(workspace: WorkspaceId): Unit = throw CancellationException("cleared")
        }
        val switched = mutableListOf<RefusedEdit?>()

        RefusedViewModel(ledger, world.outbox, world.clock, app)
            .edit(RefusedEdit.Account(WriteId(1)), holiday.id, {}, { _, edit -> switched += edit })

        assertEquals(listOf<RefusedEdit?>(RefusedEdit.Account(WriteId(1)), null), switched)
    }
}
