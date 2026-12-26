package com.github.melancholic.fintrace.core.fakes

import com.github.melancholic.fintrace.core.domain.ImportFile
import com.github.melancholic.fintrace.core.domain.ImportState
import com.github.melancholic.fintrace.core.domain.ImportState.Interruption
import com.github.melancholic.fintrace.core.domain.ImportTarget
import com.github.melancholic.fintrace.core.domain.WorkspaceStatus
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.io.RawSource
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull

private val NEW = ImportTarget.New("History", "EUR")
private val FILE = object : ImportFile {
    override val name = "history.mok"
    override val size = 1_000L

    override fun open(): RawSource = error("A fake import reads nothing")
}

class FakeImportTest {
    private fun FakeWorld.import(target: ImportTarget = NEW): ImportState {
        imports.start(target, FILE)
        return imports.state.value
    }

    private suspend fun FakeWorld.statusOf(name: String) = ledger.workspaces().first().filter { it.name == name }.map { it.status }

    @Test
    fun `an import into a new workspace is done`() = runTest {
        val world = FakeWorld(Scenario.ORDINARY)
        assertEquals(ImportState.Idle, world.imports.state.value)

        val done = assertIs<ImportState.Done>(world.import())

        assertNotNull(done.operations)
        assertEquals(listOf(NEW as ImportTarget to FILE as ImportFile), world.startedImports.value)
        assertEquals(listOf(WorkspaceStatus.ACTIVE), world.statusOf("History"))
        world.imports.dismiss()
        assertEquals(ImportState.Idle, world.imports.state.value)
    }

    @Test
    fun `an import into an existing workspace creates none`() = runTest {
        val world = FakeWorld(Scenario.ORDINARY)
        val holiday = world.ledger.workspaces().first().single { it.status == WorkspaceStatus.NEW }

        assertEquals(holiday.id, assertIs<ImportState.Done>(world.import(ImportTarget.Existing(holiday.id))).workspace)

        assertEquals(2, world.ledger.workspaces().first().size)
        assertEquals(listOf(WorkspaceStatus.ACTIVE), world.statusOf("Holiday"))
    }

    @Test
    fun `a refused import leaves one new workspace, which a retry uses`() = runTest {
        val world = FakeWorld(Scenario.IMPORT_REFUSED)

        val first = assertIs<ImportState.Refused>(world.import())
        val second = assertIs<ImportState.Refused>(world.import())

        assertNotNull(first.workspace)
        assertEquals(first.workspace, second.workspace)
        assertEquals(listOf(WorkspaceStatus.NEW), world.statusOf("History"))
    }

    @Test
    fun `an unknown end has a workspace`() = runTest {
        val stopped = assertIs<ImportState.Stopped>(FakeWorld(Scenario.IMPORT_UNKNOWN).import())

        assertEquals(Interruption.UNKNOWN, stopped.why)
        assertNotNull(stopped.workspace)
    }

    @Test
    fun `an import stopped before sending creates no workspace`() = runTest {
        mapOf(
            Scenario.IMPORT_OFFLINE to Interruption.OFFLINE,
            Scenario.IMPORT_TOO_LARGE to Interruption.TOO_LARGE,
            Scenario.SIGN_IN_EXPIRED to Interruption.SIGN_IN_NEEDED,
        ).forEach { (scenario, why) ->
            val world = FakeWorld(scenario)

            val stopped = assertIs<ImportState.Stopped>(world.import())

            assertEquals(why, stopped.why)
            assertNull(stopped.workspace)
            assertEquals(emptyList(), world.statusOf("History"))
        }
    }
}
