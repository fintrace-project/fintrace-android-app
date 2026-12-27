package com.github.melancholic.fintrace.feature.accounts

import androidx.lifecycle.SavedStateHandle
import com.github.melancholic.fintrace.core.domain.Account
import com.github.melancholic.fintrace.core.domain.AccountId
import com.github.melancholic.fintrace.core.domain.Amount
import com.github.melancholic.fintrace.core.domain.InitialBalance
import com.github.melancholic.fintrace.core.domain.OccurredAt
import com.github.melancholic.fintrace.core.domain.Outbox
import com.github.melancholic.fintrace.core.domain.RefusalReason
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

private val AT = OccurredAt.parse("2027-02-01T20:59:59.999999+03:00")

@OptIn(ExperimentalCoroutinesApi::class)
class AccountCorrectionTest {
    private val world = FakeWorld(Scenario.ORDINARY)
    private val app = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)

    @BeforeTest
    fun setMain() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @AfterTest
    fun resetMain() = Dispatchers.resetMain()

    private fun form(
        id: WriteId,
        saved: SavedStateHandle = SavedStateHandle(),
        outbox: Outbox = world.outbox,
    ) = AccountFormViewModel(null, world.ledger, outbox, world.clock, saved, app, id)

    private fun AccountFormViewModel.filled() = assertIs<AccountFormState.Form>(state.value)

    private suspend fun cash(): Account {
        val workspace = world.ledger.openWorkspace().first()!!.id
        return world.ledger.accounts(workspace).first().first { it.name == "Cash" }
    }

    private val create = Write.CreateAccount(AccountId(ID), "Travel card", "USD", null, InitialBalance(Amount(-50_000), AT))

    @Test
    fun `a refused new account is filled from it, and goes again with its id and time`() = runTest {
        val id = world.refuse(create, "VALIDATION_FAILED", field = "name")
        val model = form(id)

        val filled = model.filled()
        assertFalse(filled.editing)
        assertEquals("Travel card", filled.name)
        assertEquals("-5", filled.value)
        assertEquals(RefusalReason.WrongField(RefusalReason.Field.NAME), filled.reason)

        model.name("Travel")
        model.save()

        assertEquals(create.copy(name = "Travel"), world.submitted.value.single())
        assertNull(world.outbox.refused(id))
    }

    @Test
    fun `a refused change keeps the currency and stays a change`() = runTest {
        val cash = cash()
        val id = world.refuse(Write.ReviseAccount(cash.id, "Wallet", null), "INTERNAL")
        val model = form(id)

        assertTrue(model.filled().editing)
        assertEquals("Wallet", model.filled().name)
        model.currency("GBP")
        assertEquals(cash.currency, model.filled().currency)
        model.save()

        assertEquals(Write.ReviseAccount(cash.id, "Wallet", null), world.submitted.value.single())
    }

    @Test
    fun `an account discarded while its form is open is not created`() = runTest {
        val id = world.refuse(create, "INTERNAL")
        val open = form(id)

        world.outbox.discard(id)
        open.save()

        assertEquals(AccountFormState.Settled, open.state.value)
        assertTrue(world.submitted.value.isEmpty())
    }

    @Test
    fun `what was typed survives the process, apart from an ordinary draft`() = runTest {
        val id = world.refuse(create, "INTERNAL")
        val saved = SavedStateHandle()
        form(id, saved).name("Trip")

        assertEquals("Trip", form(id, saved).filled().name)
        val ordinary = AccountFormViewModel(null, world.ledger, world.outbox, world.clock, saved, app)
        assertEquals("", ordinary.filled().name)
    }

    @Test
    fun `picking the time already shown keeps the balance's instant`() = runTest {
        val id = world.refuse(create, "INTERNAL")
        val model = form(id)
        val shown = checkNotNull(model.filled().time)

        model.time(LocalTime(shown.hour, shown.minute))
        model.save()

        assertEquals(create, world.submitted.value.single())
    }

    @Test
    fun `the currency is the refused account's unless the refusal is about it`() = runTest {
        val model = form(world.refuse(create, "VALIDATION_FAILED", field = "name"))

        model.currency("GBP")

        assertEquals("USD", model.filled().currency)
        assertEquals(CurrencyNote.HELD, model.filled().currencyNote)
    }

    @Test
    fun `a restored draft does not carry another currency past the lock`() = runTest {
        val saved = SavedStateHandle()
        form(world.refuse(create, "VALIDATION_FAILED", field = "currency"), saved).currency("GBP")
        val model = form(world.refuse(create, "VALIDATION_FAILED", field = "name"), saved)

        assertEquals("USD", model.filled().currency)
        model.save()

        assertEquals("USD", assertIs<Write.CreateAccount>(world.submitted.value.single()).currency)
    }

    @Test
    fun `a refused currency can be changed, with what that does to the waiting entries said`() = runTest {
        val model = form(world.refuse(create, "VALIDATION_FAILED", field = "currency"))

        model.currency("GBP")

        assertEquals("GBP", model.filled().currency)
        assertEquals(CurrencyNote.KEEPS_NUMBERS, model.filled().currencyNote)
    }

    @Test
    fun `a draft of another account is not taken for this one`() = runTest {
        val saved = SavedStateHandle()
        val first = world.refuse(create, "INTERNAL")
        val second = world.refuse(create.copy(id = AccountId("other"), name = "Boat"), "INTERNAL")
        form(first, saved).name("Trip")

        assertEquals("Boat", form(second, saved).filled().name)
    }

    @Test
    fun `saved too late it says so, and does not close as if sent`() = runTest {
        var settled = false
        val outbox = object : Outbox by world.outbox {
            override suspend fun refused(id: WriteId) = if (settled) null else world.outbox.refused(id)
        }
        val model = form(world.refuse(create, "INTERNAL"), outbox = outbox)

        settled = true
        model.save()

        assertEquals(AccountFormState.Settled, model.state.value)
        assertFalse(model.done.value)
    }
}
