package com.github.melancholic.fintrace.feature.accounts

import androidx.lifecycle.SavedStateHandle
import com.github.melancholic.fintrace.core.domain.Account
import com.github.melancholic.fintrace.core.domain.Amount
import com.github.melancholic.fintrace.core.domain.InitialBalance
import com.github.melancholic.fintrace.core.domain.NameProblem
import com.github.melancholic.fintrace.core.domain.OccurredAt
import com.github.melancholic.fintrace.core.domain.PhoneClock
import com.github.melancholic.fintrace.core.domain.Write
import com.github.melancholic.fintrace.core.fakes.FakeWorld
import com.github.melancholic.fintrace.core.fakes.Scenario
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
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
import kotlin.test.assertNull
import kotlin.test.assertTrue

// A phone whose time can be moved.
private class Phone : PhoneClock {
    private val offset = UtcOffset(hours = 2)
    var time = LocalDateTime(2027, 2, 3, 10, 0, 7)
    override val today = MutableStateFlow(LocalDate(2027, 2, 3))

    override fun now() = OccurredAt.of(time, offset)

    override fun at(picked: LocalDateTime) = OccurredAt.of(picked, offset)
}

@OptIn(ExperimentalCoroutinesApi::class)
class AccountFormViewModelTest {
    private val world = FakeWorld(Scenario.ORDINARY)
    private val phone = Phone()

    // The app's scope, which no page clears.
    private val app = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)

    @BeforeTest
    fun setMain() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @AfterTest
    fun resetMain() = Dispatchers.resetMain()

    private fun model(
        id: String? = null,
        saved: SavedStateHandle = SavedStateHandle(),
        of: FakeWorld = world,
    ) = AccountFormViewModel(id, of.ledger, of.outbox, phone, saved, app)

    private fun AccountFormViewModel.filled() = assertIs<AccountFormState.Form>(state.value)

    private suspend fun workspace() = world.ledger.openWorkspace().first()!!.id

    private suspend fun accounts() = world.ledger.accounts(workspace()).first()

    private suspend fun cash(): Account = accounts().first { it.name == "Cash" }

    private fun written() = world.submitted.value.single()

    private fun created() = assertIs<Write.CreateAccount>(written())

    @Test
    fun `a new account starts in the workspace's currency`() = runTest {
        val currency = world.ledger.openWorkspace().first()!!.defaultCurrency

        val state = model().filled()

        assertEquals(currency, state.currency)
        assertEquals(accounts().map { it.currency }, state.used)
        assertNull(state.day)
    }

    @Test
    fun `without a figure there is no initial balance`() = runTest {
        val model = model()

        model.name(" Travel card ")
        model.currency("USD")
        model.icon("icon.finance.card")
        model.save()

        val write = created()
        assertEquals("Travel card", write.name)
        assertEquals("USD", write.currency)
        assertEquals("icon.finance.card", write.icon)
        assertNull(write.initialBalance)
        assertTrue(model.done.value)
    }

    @Test
    fun `what is on it is dated when the account is added, and may be a debt`() = runTest {
        val model = model()
        model.name("Loan")
        model.value("-100,5")

        phone.time = LocalDateTime(2027, 2, 3, 11, 30, 0)
        model.save()

        assertEquals(InitialBalance(Amount(-1_005_000), phone.now()), created().initialBalance)
    }

    @Test
    fun `a zero typed is a balance of zero`() = runTest {
        val model = model()
        model.name("Jar")
        model.value("0")

        model.save()

        assertEquals(Amount(0), created().initialBalance?.value)
    }

    @Test
    fun `a half typed figure holds the button`() = runTest {
        val model = model()
        model.name("Jar")
        model.value("-")

        assertFalse(model.filled().ready)
        model.save()
        assertTrue(world.submitted.value.isEmpty())
    }

    @Test
    fun `a picked day is kept`() = runTest {
        val model = model()
        model.name("Jar")
        model.value("5")

        model.day(LocalDate(2027, 2, 1))
        model.time(LocalTime(8, 15))
        model.save()

        assertEquals(phone.at(LocalDateTime(2027, 2, 1, 8, 15)), created().initialBalance?.at)
    }

    @Test
    fun `a balance is never dated later than now`() = runTest {
        val model = model()
        model.name("Jar")
        model.value("5")

        model.time(LocalTime(23, 0))

        assertEquals(LocalTime(23, 0), model.filled().time)
        assertTrue(model.filled().later)
        assertFalse(model.filled().ready)
        model.save()
        assertTrue(world.submitted.value.isEmpty())
    }

    @Test
    fun `a date the clock has moved behind is refused at Add`() = runTest {
        val model = model()
        model.name("Jar")
        model.value("5")
        model.time(LocalTime(9, 0))

        phone.time = LocalDateTime(2027, 2, 3, 8, 0, 0)
        model.save()

        assertTrue(world.submitted.value.isEmpty())
        assertTrue(model.filled().later)
    }

    @Test
    fun `a day picked while the time shown has not come yet moves it to now`() = runTest {
        val model = model()
        model.day(LocalDate(2027, 2, 2))
        model.time(LocalTime(23, 0))

        model.day(LocalDate(2027, 2, 3))

        assertEquals(phone.time.time, model.filled().time)
        assertFalse(model.filled().later)
    }

    @Test
    fun `an empty name is refused with a message`() = runTest {
        val model = model()

        model.save()

        assertEquals(NameProblem.REQUIRED, model.filled().problem)
        assertTrue(world.submitted.value.isEmpty())
    }

    @Test
    fun `a rename and an icon are one revise, and the currency stays`() = runTest {
        val cash = cash()
        val model = model(cash.id.value)

        model.currency("JPY")
        assertEquals(cash.currency, model.filled().currency)
        model.name("Wallet")
        model.icon("icon.finance.wallet")
        model.save()

        assertEquals(Write.ReviseAccount(cash.id, "Wallet", "icon.finance.wallet"), written())
    }

    @Test
    fun `nothing changed, Save writes nothing and leaves`() = runTest {
        val model = model(cash().id.value)

        model.save()

        assertTrue(world.submitted.value.isEmpty())
        assertTrue(model.done.value)
    }

    @Test
    fun `an archive writes once and leaves`() = runTest {
        val cash = cash()
        val model = model(cash.id.value)

        model.archive()
        model.archive()

        assertEquals(Write.ArchiveAccount(cash.id), written())
        assertTrue(model.done.value)
    }

    @Test
    fun `a form whose account was archived elsewhere says so`() = runTest {
        val cash = cash()
        val model = model(cash.id.value)

        world.outbox.submit(workspace(), Write.ArchiveAccount(cash.id))

        assertEquals(AccountFormState.Closed.Archived("Cash"), model.state.value)
    }

    @Test
    fun `an account that is not there has no form`() = runTest {
        assertEquals(AccountFormState.Gone, model("nothing").state.value)
    }

    @Test
    fun `a workspace that takes nothing has no form`() = runTest {
        assertEquals(AccountFormState.Closed.Workspace, model(of = FakeWorld(Scenario.ARCHIVED)).state.value)
    }

    @Test
    fun `the first account of a new workspace warns that import closes`() = runTest {
        assertTrue(model(of = FakeWorld(Scenario.EMPTY)).filled().closesImport)
        assertFalse(model().filled().closesImport)
    }

    @Test
    fun `what was typed survives the app being killed`() = runTest {
        val saved = SavedStateHandle()
        model(saved = saved).apply {
            name("Trav")
            currency("USD")
            value("12")
        }

        val restored = model(saved = saved).filled()

        assertEquals("Trav", restored.name)
        assertEquals("USD", restored.currency)
        assertEquals("12", restored.value)
    }

    @Test
    fun `a restored draft already in the ledger closes the form`() = runTest {
        val saved = SavedStateHandle()
        model(saved = saved).apply {
            name("Travel card")
            save()
        }

        val model = model(saved = saved)

        assertTrue(model.done.value)
        assertEquals(1, world.submitted.value.size)
    }
}
