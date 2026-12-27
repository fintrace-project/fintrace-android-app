package com.github.melancholic.fintrace.feature.forms

import androidx.lifecycle.SavedStateHandle
import com.github.melancholic.fintrace.core.domain.AccountId
import com.github.melancholic.fintrace.core.domain.Amount
import com.github.melancholic.fintrace.core.domain.Ledger
import com.github.melancholic.fintrace.core.domain.OccurredAt
import com.github.melancholic.fintrace.core.domain.Outbox
import com.github.melancholic.fintrace.core.domain.WorkspaceId
import com.github.melancholic.fintrace.core.domain.Write
import com.github.melancholic.fintrace.core.fakes.FakeWorld
import com.github.melancholic.fintrace.core.fakes.Scenario
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

// The fake clock stands at 2027-02-03 10:00; Cash was last counted five days before, at 21:00.
@OptIn(ExperimentalCoroutinesApi::class)
class BalanceViewModelTest {
    private val world = FakeWorld(Scenario.ORDINARY)
    private val app = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)

    @BeforeTest
    fun setMain() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @AfterTest
    fun resetMain() = Dispatchers.resetMain()

    private suspend fun account(name: String, of: FakeWorld = world) =
        of.ledger.accounts(of.ledger.openWorkspace().first()!!.id).first().first { it.name == name }.id

    private fun model(
        id: AccountId,
        saved: SavedStateHandle = SavedStateHandle(),
        outbox: Outbox = world.outbox,
        of: FakeWorld = world,
    ) = BalanceViewModel(id, of.ledger, outbox, of.clock, saved, app)

    private fun BalanceViewModel.form() = assertIs<BalanceState.Form>(state.value)

    private fun recorded() = world.submitted.value.filterIsInstance<Write.RecordBalance>()

    @Test
    fun `zero and a debt are recorded at now, and only once`() = runTest {
        listOf("0" to 0L, "-12,5" to -125_000L).forEachIndexed { index, (typed, value) ->
            val model = model(account("Cash"))
            assertFalse(model.form().ready)

            model.amount(typed)
            model.save()
            model.save()

            assertEquals(Amount(value), recorded().last().value)
            // The second in the same second is a step after the first.
            val now = world.clock.now()
            assertEquals(now.copy(epochMicros = now.epochMicros + index), recorded().last().at)
            assertTrue(model.done.value)
        }
        assertEquals(2, recorded().size)
    }

    @Test
    fun `a day or a time outside what Core takes is moved into it or refused`() = runTest {
        val model = model(account("Cash"))
        model.amount("10")
        val newest = model.form().newest!!

        model.day(newest.date)
        assertEquals(LocalTime(newest.hour, newest.minute, 1), model.form().time)
        assertNull(model.form().problem)

        model.time(newest.time)
        assertEquals(LocalTime(newest.hour, newest.minute, 1), model.form().time)
        assertNull(model.form().problem)

        model.time(LocalTime(20, 59))
        assertEquals(BalanceState.Problem.BEFORE_NEWEST, model.form().problem)
        assertFalse(model.form().ready)

        model.day(LocalDate(2027, 2, 3))
        model.time(LocalTime(10, 1))
        assertEquals(BalanceState.Problem.LATER, model.form().problem)
        model.save()

        assertTrue(recorded().isEmpty())
    }

    @Test
    fun `what was typed survives, and one already saved closes the form`() = runTest {
        val cash = account("Cash")
        val saved = SavedStateHandle()
        val first = model(cash, saved)
        first.amount("77")

        val restored = model(cash, saved)
        assertEquals("77", restored.form().amount)
        restored.save()

        assertTrue(model(cash, saved).done.value)
        assertEquals(1, recorded().size)
    }

    @Test
    fun `a write that fails shows the failure and may be tried again`() = runTest {
        var fails = true
        val outbox = object : Outbox by world.outbox {
            override suspend fun submit(workspace: WorkspaceId, write: Write) {
                if (fails) error("no room")
                world.outbox.submit(workspace, write)
            }
        }
        val model = model(account("Cash"), outbox = outbox)
        model.amount("5")

        model.save()
        assertTrue(model.form().failed)
        fails = false
        model.save()

        assertTrue(model.done.value)
    }

    // Cash's newest balance, told at [at].
    private fun countedAt(at: OccurredAt) = object : Ledger by world.ledger {
        override fun recordedBalances(account: AccountId) =
            world.ledger.recordedBalances(account).map { all -> listOf(all.first().copy(at = at)) + all.drop(1) }
    }

    @Test
    fun `now never ties with the newest balance`() = runTest {
        val now = world.clock.now()
        val model = BalanceViewModel(account("Cash"), countedAt(now), world.outbox, world.clock, SavedStateHandle(), app)
        model.amount("10")
        assertNull(model.form().problem)

        model.save()

        assertEquals(OccurredAt(now.epochMicros + 1, now.offset), recorded().single().at)
    }

    @Test
    fun `the newest balance is read in the phone's own offset`() = runTest {
        // 21:30 at +02:00, entered three zones east.
        val ledger = countedAt(OccurredAt.parse("2027-02-02T00:30:00+05:00"))
        val model = BalanceViewModel(account("Cash"), ledger, world.outbox, world.clock, SavedStateHandle(), app)
        model.amount("10")
        assertEquals(LocalDateTime(2027, 2, 1, 21, 30), model.form().newest)

        model.day(LocalDate(2027, 2, 1))

        assertEquals(LocalTime(21, 30, 1), model.form().time)
        assertNull(model.form().problem)
    }

    @Test
    fun `the balance being recorded does not show as one in the way`() = runTest {
        val model = model(account("Cash"))
        model.amount("10")
        // A picked time: "Now" would move past the one just recorded, and hide the flash.
        model.time(LocalTime(9, 0))
        val seen = mutableListOf<BalanceState.Problem?>()
        val collected = app.launch { model.state.collect { seen += (it as? BalanceState.Form)?.problem } }

        model.save()
        collected.cancel()

        assertEquals(listOf<BalanceState.Problem?>(null), seen.distinct())
    }

    @Test
    fun `no form for an account that is gone or a workspace that is read only`() = runTest {
        val archived = FakeWorld(Scenario.ARCHIVED)

        assertIs<BalanceState.Gone>(model(AccountId("none")).state.value)
        assertIs<BalanceState.ReadOnly>(model(account("Card", archived), of = archived).state.value)
    }
}
