package com.github.melancholic.fintrace.feature.manage

import com.github.melancholic.fintrace.core.domain.Ledger
import com.github.melancholic.fintrace.core.domain.Sync
import com.github.melancholic.fintrace.core.domain.WorkspaceId
import com.github.melancholic.fintrace.core.fakes.FakeWorld
import com.github.melancholic.fintrace.core.fakes.Scenario
import kotlinx.coroutines.CompletableDeferred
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
class WorkspacesViewModelTest {
    private var requested = 0

    @BeforeTest
    fun setMain() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @AfterTest
    fun resetMain() = Dispatchers.resetMain()

    private fun viewModel(world: FakeWorld, ledger: Ledger = world.ledger): WorkspacesViewModel {
        val sync = object : Sync by world.sync {
            override fun request() {
                requested++
            }
        }
        return WorkspacesViewModel(ledger, sync)
    }

    private suspend fun state(scenario: Scenario) = viewModel(FakeWorld(scenario)).state.first { it != WorkspacesState.Loading }

    private suspend fun listed(scenario: Scenario) = assertIs<WorkspacesState.Listed>(state(scenario))

    private fun List<WorkspaceRow>.told() = map { it.workspace.name to it.note }

    @Test
    fun `the archived ones are apart, and what is here has no note`() = runTest {
        val state = listed(Scenario.WORKSPACES)

        assertEquals(listOf("Personal" to null, "Holiday" to null), state.live.told())
        assertEquals(listOf("Household" to null), state.archived.told())
        assertEquals(emptyList(), (state.live + state.archived).filter { it.open })
    }

    @Test
    fun `the open one is told`() = runTest {
        val state = listed(Scenario.ORDINARY)

        assertEquals(listOf(true, false), state.live.map { it.open })
    }

    @Test
    fun `what is not on the phone says so, and which one is being fetched`() = runTest {
        val first = listed(Scenario.NOT_FETCHED)
        assertEquals(List(2) { RowNote.NOT_ON_PHONE }, first.live.map { it.note })

        val syncing = listed(Scenario.SYNCING)
        assertEquals(listOf("Personal" to null, "Holiday" to RowNote.SYNCING), syncing.live.told())
        assertEquals(listOf("Household" to RowNote.NOT_ON_PHONE), syncing.archived.told())
    }

    @Test
    fun `an importing one has its status to say and no note`() = runTest {
        assertEquals(listOf("Personal" to null, "Holiday" to null), listed(Scenario.IMPORTING).live.told())
    }

    @Test
    fun `a list not fetched yet is not an empty one`() = runTest {
        assertEquals(WorkspacesState.Unlisted(ListStage.FETCHING), state(Scenario.UNLISTED))
        assertEquals(WorkspacesState.Unlisted(ListStage.OFFLINE), state(Scenario.UNLISTED_OFFLINE))
        assertEquals(WorkspacesState.None, state(Scenario.NO_WORKSPACES))
    }

    @Test
    fun `opening one not on the phone asks for a sync, one that is here does not`() = runTest {
        val world = FakeWorld(Scenario.SYNCING)
        val model = viewModel(world)
        val rows = assertIs<WorkspacesState.Listed>(model.state.first { it != WorkspacesState.Loading })

        model.open(rows.live[0].workspace)
        assertEquals(rows.live[0].workspace.id, world.ledger.openWorkspace().first()?.id)
        assertEquals(0, requested)

        model.open(rows.live[1].workspace)
        assertEquals(rows.live[1].workspace.id, world.ledger.openWorkspace().first()?.id)
        assertEquals(1, requested)
    }

    @Test
    fun `the tapped row is opening at once, and other taps wait for it`() = runTest {
        val world = FakeWorld(Scenario.WORKSPACES)
        val written = CompletableDeferred<Unit>()
        val slow = object : Ledger by world.ledger {
            override suspend fun open(id: WorkspaceId) {
                written.await()
                world.ledger.open(id)
            }
        }
        val model = viewModel(world, slow)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { model.state.collect {} }
        val rows = assertIs<WorkspacesState.Listed>(model.state.value).live
        var opened = 0

        model.open(rows[0].workspace) { opened++ }
        model.open(rows[1].workspace) { opened++ }

        assertEquals(listOf(true, false), assertIs<WorkspacesState.Listed>(model.state.value).live.map { it.opening })
        written.complete(Unit)
        assertEquals(rows[0].workspace.id, world.ledger.openWorkspace().first()?.id)
        assertEquals(1, opened)
        assertEquals(listOf(false, false), assertIs<WorkspacesState.Listed>(model.state.value).live.map { it.opening })
    }

    @Test
    fun `a row that failed to open can be tapped again`() = runTest {
        val world = FakeWorld(Scenario.WORKSPACES)
        var fails = true
        val failing = object : Ledger by world.ledger {
            override suspend fun open(id: WorkspaceId) {
                check(!fails) { "disk full" }
                world.ledger.open(id)
            }
        }
        val model = viewModel(world, failing)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { model.state.collect {} }
        val row = assertIs<WorkspacesState.Listed>(model.state.value).live[0]

        model.open(row.workspace)
        assertEquals(false, assertIs<WorkspacesState.Listed>(model.state.value).live[0].opening)

        fails = false
        model.open(row.workspace)
        assertEquals(row.workspace.id, world.ledger.openWorkspace().first()?.id)
    }
}
