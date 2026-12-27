package com.github.melancholic.fintrace.feature.forms

import androidx.lifecycle.SavedStateHandle
import com.github.melancholic.fintrace.core.domain.Amount
import com.github.melancholic.fintrace.core.domain.CategoryId
import com.github.melancholic.fintrace.core.domain.CategoryTree
import com.github.melancholic.fintrace.core.domain.Kind
import com.github.melancholic.fintrace.core.domain.Ledger
import com.github.melancholic.fintrace.core.domain.OccurredAt
import com.github.melancholic.fintrace.core.domain.OperationContent
import com.github.melancholic.fintrace.core.domain.OperationId
import com.github.melancholic.fintrace.core.domain.Outbox
import com.github.melancholic.fintrace.core.domain.RecordedBalance
import com.github.melancholic.fintrace.core.domain.Refusal
import com.github.melancholic.fintrace.core.domain.RefusedWrite
import com.github.melancholic.fintrace.core.domain.SystemCategory
import com.github.melancholic.fintrace.core.domain.WorkspaceId
import com.github.melancholic.fintrace.core.domain.Write
import com.github.melancholic.fintrace.core.domain.WriteId
import com.github.melancholic.fintrace.core.fakes.FakeWorld
import com.github.melancholic.fintrace.core.fakes.Scenario
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.math.abs
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant

@OptIn(ExperimentalCoroutinesApi::class)
class BookViewModelTest {
    private val world = FakeWorld(Scenario.ORDINARY)
    private val app = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)

    @BeforeTest
    fun setMain() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @AfterTest
    fun resetMain() = Dispatchers.resetMain()

    private suspend fun newest(): RecordedBalance {
        val workspace = world.ledger.openWorkspace().first()!!.id
        val cash = world.ledger.accounts(workspace).first().first { it.name == "Cash" }.id
        return world.ledger.recordedBalances(cash).first().first()
    }

    // Collected, as the open sheet does.
    private suspend fun model(
        saved: SavedStateHandle = SavedStateHandle(),
        ledger: Ledger = world.ledger,
        outbox: Outbox = world.outbox,
    ): BookViewModel {
        val balance = newest()
        val model = BookViewModel(BookRequest(balance.account.id, balance.id), ledger, outbox, world.clock, saved, app)
        app.launch { model.state.collect {} }
        return model
    }

    private fun BookViewModel.form() = assertIs<BookState.Form>(state.value)

    @Test
    fun `the difference becomes one operation in Others, just before its balance`() = runTest {
        val balance = newest()
        val gap = balance.difference!!.tenThousandths
        val model = model()
        val kind = if (gap < 0) Kind.EXPENSE else Kind.INCOME
        assertEquals(kind, model.form().category.kind)
        assertTrue(model.form().category.system in setOf(SystemCategory.EXPENSE_OTHERS, SystemCategory.INCOME_OTHERS))

        model.comment("  lost  ")
        model.book()
        model.book()

        val content = assertIs<Write.CreateOperation>(world.submitted.value.single()).content
        assertEquals(OccurredAt(balance.at.epochMicros - 1, balance.at.offset), content.at)
        assertEquals(abs(gap), content.amount.tenThousandths)
        assertEquals(kind, content.kind)
        assertEquals("lost", content.comment)
        assertTrue(model.done.value)
    }

    @Test
    fun `once booked it is not offered again, and a restored draft closes`() = runTest {
        val saved = SavedStateHandle()
        model(saved).book()

        assertIs<BookState.Stale>(model().state.value)
        assertTrue(model(saved).done.value)
        assertEquals(1, world.submitted.value.size)
    }

    @Test
    fun `nothing is read once the sheet is gone`() = runTest {
        var reading = 0
        val ledger = object : Ledger by world.ledger {
            override fun categories(workspace: WorkspaceId) =
                world.ledger.categories(workspace).onStart { reading++ }.onCompletion { reading-- }
        }
        val balance = newest()
        val model = BookViewModel(BookRequest(balance.account.id, balance.id), ledger, world.outbox, world.clock, SavedStateHandle(), app)
        val sheet = app.launch { model.state.collect {} }
        assertEquals(1, reading)

        sheet.cancel()

        assertEquals(0, reading)
    }

    @Test
    fun `an emptied copy closes the sheet`() = runTest {
        val ledger = object : Ledger by world.ledger {
            override fun categories(workspace: WorkspaceId) = flowOf(CategoryTree(emptyList()))
        }

        assertIs<BookState.Closed>(model(ledger = ledger).state.value)
    }

    @Test
    fun `an entry among the refused changes is not offered a second time`() = runTest {
        val balance = newest()
        val workspace = world.ledger.openWorkspace().first()!!
        val at = OccurredAt(balance.at.epochMicros - 1, balance.at.offset)
        val content = OperationContent(balance.account.id, CategoryId("c"), Kind.EXPENSE, Amount(1), at, comment = null)
        val refused = RefusedWrite(
            WriteId(1),
            workspace,
            Write.CreateOperation(OperationId("refused"), content),
            madeAt = world.clock.now().let { Instant.fromEpochSeconds(it.epochMicros / 1_000_000) },
            Refusal("NOT_FOUND", emptySet(), traceId = null),
            waitsFor = null,
            waiting = 0,
        )
        val outbox = object : Outbox by world.outbox {
            override fun refused() = flowOf(listOf(refused))
        }

        assertIs<BookState.Refused>(model(outbox = outbox).state.value)
    }

    @Test
    fun `the booking does not show as stale on its way out`() = runTest {
        val model = model()
        val seen = mutableListOf<BookState>()
        app.launch { model.state.collect { seen += it } }

        model.book()

        assertTrue(seen.all { it is BookState.Form })
    }

    @Test
    fun `what was chosen survives`() = runTest {
        val saved = SavedStateHandle()
        val first = model(saved)
        val other = first.form().tiles.first { it != first.form().category }
        first.category(other.id)
        first.comment("bread")

        val restored = model(saved).form()

        assertEquals(other, restored.category)
        assertEquals("bread", restored.comment)
        assertNull(world.submitted.value.firstOrNull())
    }
}
