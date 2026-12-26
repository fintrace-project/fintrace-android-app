package com.github.melancholic.fintrace.feature.accounts

import com.github.melancholic.fintrace.core.fakes.FakeWorld
import com.github.melancholic.fintrace.core.fakes.Scenario
import com.github.melancholic.fintrace.core.ui.FirstPull
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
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

@OptIn(ExperimentalCoroutinesApi::class)
class AccountsViewModelTest {
    @BeforeTest
    fun setMain() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @AfterTest
    fun resetMain() = Dispatchers.resetMain()

    private fun viewModel(world: FakeWorld) = AccountsViewModel(world.ledger, world.sync)

    @Test
    fun `archived accounts are apart from the live ones`() = runTest {
        val viewModel = viewModel(FakeWorld(Scenario.ARCHIVED))

        val state = viewModel.state.first { it is AccountsState.Loaded } as AccountsState.Loaded

        assertEquals(listOf("Card", "Cash", "Savings"), state.live.map { it.name })
        assertEquals(listOf("Old card"), state.archived.map { it.name })
        assertFalse(state.writable)
    }

    @Test
    fun `an empty workspace is loaded, one never pulled is not`() = runTest {
        val empty = viewModel(FakeWorld(Scenario.EMPTY))
        val neverPulled = viewModel(FakeWorld(Scenario.FIRST_PULL))
        listOf(empty, neverPulled).forEach { model ->
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { model.state.collect {} }
        }

        assertEquals(AccountsState.Loaded(emptyList(), emptyList(), writable = true), empty.state.value)
        assertEquals(AccountsState.NeverPulled(FirstPull.PULLING), neverPulled.state.value)
    }

    @Test
    fun `another workspace opened brings its own accounts`() = runTest {
        val world = FakeWorld(Scenario.ORDINARY)
        val ledger = world.ledger
        val viewModel = viewModel(world)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.state.collect {} }
        assertEquals(3, assertIs<AccountsState.Loaded>(viewModel.state.value).live.size)

        ledger.open(ledger.workspaces().first().last().id)

        assertEquals(0, assertIs<AccountsState.Loaded>(viewModel.state.value).live.size)
    }
}
