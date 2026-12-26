package com.github.melancholic.fintrace.feature.accounts

import com.github.melancholic.fintrace.core.domain.AccountId
import com.github.melancholic.fintrace.core.domain.Amount
import com.github.melancholic.fintrace.core.domain.Kind
import com.github.melancholic.fintrace.core.domain.OccurredAt
import com.github.melancholic.fintrace.core.domain.OperationContent
import com.github.melancholic.fintrace.core.domain.OperationId
import com.github.melancholic.fintrace.core.domain.Write
import com.github.melancholic.fintrace.core.domain.newId
import com.github.melancholic.fintrace.core.fakes.FakeWorld
import com.github.melancholic.fintrace.core.fakes.Scenario
import com.github.melancholic.fintrace.core.ui.FEED_PAGE
import com.github.melancholic.fintrace.core.ui.FirstPull
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class AccountViewModelTest {
    @BeforeTest
    fun setMain() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @AfterTest
    fun resetMain() = Dispatchers.resetMain()

    private suspend fun FakeWorld.account(name: String) =
        ledger.accounts(ledger.openWorkspace().first()!!.id).first().first { it.name == name }.id

    private fun TestScope.collected(world: FakeWorld, id: AccountId): AccountViewModel {
        val model = AccountViewModel(id, world.ledger, world.sync, world.clock)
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
