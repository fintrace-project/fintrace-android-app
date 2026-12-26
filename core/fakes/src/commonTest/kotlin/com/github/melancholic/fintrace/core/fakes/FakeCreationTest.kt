package com.github.melancholic.fintrace.core.fakes

import com.github.melancholic.fintrace.core.domain.CreationState
import com.github.melancholic.fintrace.core.domain.DraftAccount
import com.github.melancholic.fintrace.core.domain.DraftCategory
import com.github.melancholic.fintrace.core.domain.WorkspaceDraft
import com.github.melancholic.fintrace.core.domain.WorkspaceId
import com.github.melancholic.fintrace.core.domain.WorkspaceStatus
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull

private val GROCERIES = DraftCategory("2", "Groceries", icon = null, children = emptyList())
private val DRAFT = WorkspaceDraft(
    name = "Trip",
    defaultCurrency = "USD",
    expense = listOf(DraftCategory("1", "Food", icon = null, children = listOf(GROCERIES))),
    income = emptyList(),
    accounts = listOf(DraftAccount("3", "Card", icon = null, "USD", units(100))),
)
private val EMPTY_DRAFT = DRAFT.copy(expense = emptyList(), accounts = emptyList())

class FakeCreationTest {
    private suspend fun FakeWorld.workspace(id: WorkspaceId) = assertNotNull(ledger.workspaces().first().find { it.id == id })

    private fun FakeWorld.create(draft: WorkspaceDraft = DRAFT): CreationState {
        creation.create(draft)
        return creation.state.value
    }

    @Test
    fun `a workspace is created and listed`() = runTest {
        val world = FakeWorld(Scenario.ORDINARY)
        assertEquals(CreationState.Idle, world.creation.state.value)

        val first = assertIs<CreationState.Done>(world.create()).workspace
        val second = assertIs<CreationState.Done>(world.create(EMPTY_DRAFT)).workspace

        assertEquals(listOf(DRAFT, EMPTY_DRAFT), world.drafts.value)
        assertEquals("Trip" to "USD", world.workspace(first).let { it.name to it.defaultCurrency })
        assertEquals(WorkspaceStatus.ACTIVE, world.workspace(first).status)
        assertEquals(WorkspaceStatus.NEW, world.workspace(second).status)
        world.creation.dismiss()
        assertEquals(CreationState.Idle, world.creation.state.value)
    }

    @Test
    fun `a refused workspace stays refused`() = runTest {
        val world = FakeWorld(Scenario.CREATION_REFUSED)
        val before = world.ledger.workspaces().first()

        val failed = assertIs<CreationState.Failed>(world.create())
        world.creation.retry()

        assertNull(failed.workspace)
        assertNotNull(failed.refusal)
        assertEquals(listOf("Food", "Groceries", "Card"), failed.unsent)
        assertEquals(failed, world.creation.state.value)
        assertEquals(before, world.ledger.workspaces().first())
    }

    @Test
    fun `a partial failure names what is unsent and a retry finishes the same workspace`() = runTest {
        val world = FakeWorld(Scenario.CREATION_PARTIAL)

        val failed = assertIs<CreationState.Failed>(world.create())
        val workspace = assertNotNull(failed.workspace)
        assertNotNull(failed.refusal)
        assertEquals(listOf("Card"), failed.unsent)
        world.creation.retry()

        assertEquals(CreationState.Done(workspace), world.creation.state.value)
        assertEquals(1, world.ledger.workspaces().first().count { it.name == "Trip" })
    }

    @Test
    fun `without an answer there is no refusal and a retry creates`() = runTest {
        val world = FakeWorld(Scenario.CREATION_NO_ANSWER)

        val failed = assertIs<CreationState.Failed>(world.create())
        world.creation.retry()

        assertNull(failed.workspace)
        assertNull(failed.refusal)
        assertEquals("Trip", world.workspace(assertIs<CreationState.Done>(world.creation.state.value).workspace).name)
    }
}
