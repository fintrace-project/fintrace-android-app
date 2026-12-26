package com.github.melancholic.fintrace.feature.accounts

import com.github.melancholic.fintrace.core.fakes.FakeWorld
import com.github.melancholic.fintrace.core.fakes.Scenario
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
import kotlin.test.assertIs

@OptIn(ExperimentalCoroutinesApi::class)
class AccountsViewModelTest {
    @BeforeTest
    fun setMain() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @AfterTest
    fun resetMain() = Dispatchers.resetMain()

    @Test
    fun `archived accounts are apart from the live ones`() = runTest {
        val viewModel = AccountsViewModel(FakeWorld(Scenario.ARCHIVED).ledger)

        val state = viewModel.state.first { it is AccountsState.Loaded } as AccountsState.Loaded

        assertEquals(listOf("Card", "Cash", "Savings"), state.live.map { it.name })
        assertEquals(listOf("Old card"), state.archived.map { it.name })
    }

    @Test
    fun `an empty workspace is loaded, one never pulled is not`() = runTest {
        val empty = AccountsViewModel(FakeWorld(Scenario.EMPTY).ledger)
        val neverPulled = AccountsViewModel(FakeWorld(Scenario.FIRST_PULL).ledger)
        listOf(empty, neverPulled).forEach { model ->
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { model.state.collect {} }
        }

        assertEquals(AccountsState.Loaded(emptyList(), emptyList()), empty.state.value)
        assertIs<AccountsState.Loading>(neverPulled.state.value)
    }

    @Test
    fun `another workspace opened brings its own accounts`() = runTest {
        val ledger = FakeWorld(Scenario.ORDINARY).ledger
        val viewModel = AccountsViewModel(ledger)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.state.collect {} }
        assertEquals(3, assertIs<AccountsState.Loaded>(viewModel.state.value).live.size)

        ledger.open(ledger.workspaces().first().last().id)

        assertEquals(0, assertIs<AccountsState.Loaded>(viewModel.state.value).live.size)
    }
}
