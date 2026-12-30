package com.github.melancholic.fintrace.feature.statistics

import androidx.lifecycle.SavedStateHandle
import com.github.melancholic.fintrace.core.domain.Account
import com.github.melancholic.fintrace.core.domain.AccountId
import com.github.melancholic.fintrace.core.domain.Ledger
import com.github.melancholic.fintrace.core.domain.Period
import com.github.melancholic.fintrace.core.domain.PhoneClock
import com.github.melancholic.fintrace.core.domain.StatisticsFilter
import com.github.melancholic.fintrace.core.domain.WorkspaceId
import com.github.melancholic.fintrace.core.fakes.FakeWorld
import com.github.melancholic.fintrace.core.fakes.Scenario
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

// The fakes' clock stands at 3 February 2027.
private val FEBRUARY = Period.Month(YearMonth(2027, 2))
private val JANUARY = Period.Month(YearMonth(2027, 1))

@OptIn(ExperimentalCoroutinesApi::class)
class StatisticsPickViewModelTest {
    @BeforeTest
    fun setMain() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @AfterTest
    fun resetMain() = Dispatchers.resetMain()

    private val world = FakeWorld(Scenario.STATISTICS)

    private val day = MutableStateFlow(world.clock.today.value)

    private val clock = object : PhoneClock by world.clock {
        override val today = day
    }

    private suspend fun accountsOf(of: FakeWorld) = of.ledger.accounts(of.ledger.openWorkspace().first()!!.id).first()

    private fun TestScope.model(saved: SavedStateHandle = SavedStateHandle(), ledger: Ledger = world.ledger,): StatisticsPickViewModel {
        val model = StatisticsPickViewModel(ledger, clock, saved)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { model.state.collect {} }
        return model
    }

    private val StatisticsPickViewModel.pick get() = assertNotNull(state.value)

    // A ledger whose accounts the test sets.
    private fun listing(accounts: MutableStateFlow<List<Account>>) = object : Ledger by world.ledger {
        override fun accounts(workspace: WorkspaceId) = accounts.map { it }
    }

    @Test
    fun `it starts at the running month with no filter`() = runTest {
        val pick = model().pick

        assertEquals(FEBRUARY, pick.period)
        assertEquals(StatisticsFilter(), pick.filter)
        assertEquals(accountsOf(world).map { it.id }.toSet(), pick.accounts.map { it.id }.toSet())
    }

    @Test
    fun `the arrows step a month back and stop at the running one`() = runTest {
        val model = model()
        assertEquals(JANUARY, model.pick.previous)
        assertNull(model.pick.next)

        model.show(JANUARY)

        assertEquals(FEBRUARY, model.pick.next)
    }

    @Test
    fun `a year steps by years and all time has nowhere to step`() = runTest {
        val model = model()

        model.show(Period.Year(2026))
        assertEquals(Period.Year(2025), model.pick.previous)
        assertEquals(Period.Year(2027), model.pick.next)

        model.show(Period.AllTime)
        assertNull(model.pick.previous)
        assertNull(model.pick.next)
    }

    @Test
    fun `a period not begun is not taken`() = runTest {
        val model = model()

        model.show(Period.Month(YearMonth(2027, 3)))

        assertEquals(FEBRUARY, model.pick.period)
    }

    @Test
    fun `the running month stays the one chosen when the next begins`() = runTest {
        val model = model()

        day.value = LocalDate(2027, 3, 1)

        assertEquals(FEBRUARY, model.pick.period)
        assertEquals(Period.Month(YearMonth(2027, 3)), model.pick.next)
    }

    @Test
    fun `what was picked outlives the process`() = runTest {
        val saved = SavedStateHandle()
        val account = accountsOf(world).first().id
        model(saved).apply {
            show(JANUARY)
            choose(StatisticsFilter(setOf(account), "USD"))
        }

        day.value = LocalDate(2027, 4, 2)
        val pick = model(saved).pick

        assertEquals(JANUARY, pick.period)
        assertEquals(StatisticsFilter(setOf(account), "USD"), pick.filter)
    }

    @Test
    fun `an untouched month is the same one when the process returns in the next`() = runTest {
        val saved = SavedStateHandle()
        model(saved)

        day.value = LocalDate(2027, 3, 1)

        assertEquals(FEBRUARY, model(saved).pick.period)
    }

    @Test
    fun `a year and all time outlive the process too`() = runTest {
        val saved = SavedStateHandle()
        model(saved).show(Period.Year(2026))
        assertEquals(Period.Year(2026), model(saved).pick.period)

        model(saved).show(Period.AllTime)
        assertEquals(Period.AllTime, model(saved).pick.period)
    }

    @Test
    fun `another workspace clears it, and coming back does not bring it back`() = runTest {
        val model = model()
        val first = model.pick.workspace
        val other = world.ledger.workspaces().first().first { it.id != first }.id
        model.show(JANUARY)
        model.choose(StatisticsFilter(setOf(accountsOf(world).first().id), "USD"))

        world.ledger.open(other)

        assertEquals(other, model.pick.workspace)
        assertEquals(FEBRUARY, model.pick.period)
        assertEquals(StatisticsFilter(), model.pick.filter)

        world.ledger.open(first)

        assertEquals(StatisticsFilter(), model.pick.filter)
    }

    @Test
    fun `what was saved for another workspace is dropped`() = runTest {
        val saved = SavedStateHandle()
        model(saved).show(JANUARY)
        val other = world.ledger.workspaces().first().last().id

        world.ledger.open(other)

        assertEquals(FEBRUARY, model(saved).pick.period)
    }

    @Test
    fun `an account waiting in the queue is not offered`() = runTest {
        val pending = FakeWorld(Scenario.PENDING)
        val waiting = accountsOf(pending).single { it.pending }

        val pick = model(ledger = pending.ledger).pick

        assertTrue(pick.accounts.none { it.id == waiting.id })
        assertEquals(accountsOf(pending).size - 1, pick.accounts.size)
    }

    @Test
    fun `the archived are offered after the others`() = runTest {
        val accounts = accountsOf(world)
        val listed = MutableStateFlow(listOf(accounts[0].copy(archived = true)) + accounts.drop(1))

        val pick = model(ledger = listing(listed)).pick

        assertEquals(accounts.drop(1).map { it.id } + accounts[0].id, pick.accounts.map { it.id })
    }

    @Test
    fun `a picked account with a change waiting stays picked`() = runTest {
        val accounts = accountsOf(world)
        val listed = MutableStateFlow(accounts)
        val model = model(ledger = listing(listed))
        model.choose(StatisticsFilter(setOf(accounts[0].id)))

        listed.value = listOf(accounts[0].copy(pending = true)) + accounts.drop(1)

        assertEquals(setOf(accounts[0].id), model.pick.filter.accounts)
        assertEquals(listOf(accounts[0].id), model.pick.picked.map { it.id })
    }

    @Test
    fun `a picked account that disappears leaves the filter`() = runTest {
        val accounts = accountsOf(world)
        val listed = MutableStateFlow(accounts)
        val model = model(ledger = listing(listed))
        model.choose(StatisticsFilter(setOf(accounts[0].id, accounts[1].id)))

        listed.value = accounts.drop(1)

        assertEquals(setOf(accounts[1].id), model.pick.filter.accounts)
    }

    @Test
    fun `when every picked account disappears the filter does not become all`() = runTest {
        val accounts = accountsOf(world)
        val listed = MutableStateFlow(accounts)
        val model = model(ledger = listing(listed))
        model.choose(StatisticsFilter(setOf(accounts[0].id)))

        listed.value = accounts.drop(1)

        assertEquals(setOf(accounts[0].id), model.pick.filter.accounts)
        assertTrue(model.pick.picked.isEmpty())
    }

    @Test
    fun `a currency is offered only with several among the picked accounts`() = runTest {
        val accounts = accountsOf(world)
        val euros = accounts.filter { it.currency == "EUR" }.map { it.id }.toSet()
        val dollars = accounts.first { it.currency == "USD" }.id

        assertEquals(listOf("EUR", "USD"), currencyChoices(accounts, emptySet(), "EUR"))
        assertEquals(emptyList(), currencyChoices(accounts, euros, "EUR"))
        assertEquals(emptyList(), currencyChoices(accounts, setOf(dollars), "EUR"))
        assertEquals(listOf("EUR", "USD"), currencyChoices(accounts, euros + dollars, "EUR"))
        assertEquals(emptyList(), currencyChoices(accounts, setOf(AccountId("gone")), "EUR"))
    }

    @Test
    fun `the workspace's currency is offered even when no account has it`() = runTest {
        assertEquals(listOf("GEL", "EUR", "USD"), currencyChoices(accountsOf(world), emptySet(), "GEL"))
    }

    @Test
    fun `the currency is the chosen one while the workspace holds it`() = runTest {
        val model = model()
        assertEquals("EUR", model.pick.currency)

        model.choose(StatisticsFilter(currency = "USD"))
        assertEquals("USD", model.pick.currency)

        model.choose(StatisticsFilter(currency = "GEL"))
        assertEquals("EUR", model.pick.currency)
    }
}
