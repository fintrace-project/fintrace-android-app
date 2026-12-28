package com.github.melancholic.fintrace.feature.manage

import androidx.lifecycle.SavedStateHandle
import com.github.melancholic.fintrace.core.domain.IMPORT_MAX_BYTES
import com.github.melancholic.fintrace.core.domain.Import
import com.github.melancholic.fintrace.core.domain.ImportFile
import com.github.melancholic.fintrace.core.domain.ImportState
import com.github.melancholic.fintrace.core.domain.ImportState.Interruption
import com.github.melancholic.fintrace.core.domain.ImportTarget
import com.github.melancholic.fintrace.core.domain.Ledger
import com.github.melancholic.fintrace.core.domain.Refusal
import com.github.melancholic.fintrace.core.domain.Stopped
import com.github.melancholic.fintrace.core.domain.Sync
import com.github.melancholic.fintrace.core.domain.SyncState
import com.github.melancholic.fintrace.core.domain.WorkspaceId
import com.github.melancholic.fintrace.core.domain.WorkspaceStatus
import com.github.melancholic.fintrace.core.fakes.FakeWorld
import com.github.melancholic.fintrace.core.fakes.Scenario
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.io.Buffer
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

internal class Picked(
    override val name: String = "history.mok",
    override val size: Long? = 2_000_000,
) : ImportFile {
    override fun open() = Buffer()
}

// Stays wherever the test puts it.
internal class HeldImport : Import {
    override val state = MutableStateFlow<ImportState>(ImportState.Idle)
    val started = mutableListOf<ImportTarget>()

    override fun start(target: ImportTarget, file: ImportFile) {
        started += target
        state.value = ImportState.Running((target as? ImportTarget.Existing)?.workspace)
    }

    override fun dismiss() {
        val now = state.value
        if (now is ImportState.Running || (now as? ImportState.Stopped)?.why == Interruption.UNKNOWN) return
        state.value = ImportState.Idle
    }
}

private val NEW = ImportOrigin.New("Trips", "EUR")

@OptIn(ExperimentalCoroutinesApi::class)
class ImportViewModelTest {
    private val world = FakeWorld(Scenario.EMPTY)
    private val imports = HeldImport()
    private val holder = NewDraftHolder()

    @BeforeTest
    fun setMain() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @AfterTest
    fun resetMain() = Dispatchers.resetMain()

    private fun page(origin: ImportOrigin, saved: SavedStateHandle = SavedStateHandle()) =
        ImportViewModel(world.ledger, world.sync, imports, world.outbox, holder, saved).also { it.show(origin) }

    private suspend fun home() = world.ledger.workspaces().first().single().id

    private fun ImportViewModel.choosing() = assertIs<ImportPage.Choosing>(page.value)

    private fun ImportViewModel.send() {
        choose(Picked())
        import()
    }

    private fun refused(code: String, workspace: WorkspaceId?) = ImportState.Refused(workspace, Refusal(code, emptySet(), "t1"))

    @Test
    fun `nothing is sent before a file is chosen and Import is pressed`() = runTest {
        val page = page(NEW)

        assertFalse(page.choosing().ready)
        page.import()
        page.choose(Picked())

        assertTrue(page.choosing().ready)
        assertEquals(emptyList(), imports.started)
    }

    @Test
    fun `a file over the limit is said at once and not sent`() = runTest {
        val page = page(NEW)

        page.choose(Picked(size = IMPORT_MAX_BYTES + 1))
        page.import()

        assertTrue(page.choosing().tooBig)
        assertFalse(page.choosing().ready)
        assertEquals(emptyList(), imports.started)
    }

    @Test
    fun `offline the file can be chosen and Import waits`() = runTest {
        val offline = object : Sync by world.sync {
            override val state = MutableStateFlow(SyncState(stopped = Stopped.Offline))
        }
        val page = ImportViewModel(world.ledger, offline, imports, world.outbox, holder, SavedStateHandle()).also { it.show(NEW) }

        page.choose(Picked())

        assertTrue(page.choosing().offline)
        assertFalse(page.choosing().ready)
    }

    @Test
    fun `a new workspace's run goes from running to done with the counts`() = runTest {
        val page = page(NEW)
        page.send()
        assertEquals(ImportPage.Running("Trips"), page.page.value)
        assertEquals(listOf<ImportTarget>(ImportTarget.New("Trips", "EUR")), imports.started)

        imports.state.value = ImportState.Running(WorkspaceId("w9"))
        imports.state.value = ImportState.Done(WorkspaceId("w9"), 3, 24, 1250)

        assertEquals(ImportPage.Done("Trips", 3, 24, 1250), page.page.value)
    }

    @Test
    fun `after a refusal the next try goes into the workspace already made`() = runTest {
        val page = page(NEW)
        page.send()

        imports.state.value = refused("INVALID_DUMP", WorkspaceId("w9"))

        assertEquals(ImportProblem(ImportTrouble.BAD_FILE, "t1"), page.choosing().problem)
        assertEquals(WorkspaceId("w9"), page.choosing().made)

        page.import()

        assertEquals(ImportTarget.Existing(WorkspaceId("w9")), imports.started.last())
    }

    @Test
    fun `a workspace that is gone is not tried again`() = runTest {
        val page = page(NEW)
        page.send()

        imports.state.value = refused("WORKSPACE_NOT_FOUND", WorkspaceId("w9"))
        page.import()

        assertEquals(ImportTarget.New("Trips", "EUR"), imports.started.last())
    }

    @Test
    fun `a rebuilt page keeps what was running`() = runTest {
        val saved = SavedStateHandle()
        page(NEW, saved).send()
        imports.state.value = ImportState.Running(WorkspaceId("w9"))

        assertEquals(ImportPage.Running("Trips"), page(NEW, saved).page.value)
    }

    @Test
    fun `after the process died nothing is sent again, and the workspace's status is shown`() = runTest {
        val id = home()
        val saved = SavedStateHandle(mapOf("importStarted" to true, "importWorkspace" to id.value))

        val page = page(NEW, saved)

        assertEquals(ImportTrouble.INTERRUPTED, page.choosing().problem?.trouble)
        assertNull(page.choosing().fileName)
        assertEquals(emptyList(), imports.started)
    }

    @Test
    fun `after the process died a workspace not listed yet is checked`() = runTest {
        val saved = SavedStateHandle(mapOf("importStarted" to true, "importWorkspace" to "w9"))

        assertIs<ImportPage.Checking>(page(NEW, saved).page.value)
    }

    @Test
    fun `an unknown end is checked, and closing does not forget it`() = runTest {
        val id = home()
        val page = page(ImportOrigin.Existing(id))
        page.send()

        imports.state.value = ImportState.Stopped(id, Interruption.UNKNOWN)
        assertIs<ImportPage.Checking>(page.page.value)
        page.close()

        assertEquals(ImportState.Stopped(id, Interruption.UNKNOWN), imports.state.value)
        assertEquals(NoticeKind.IMPORT_CHECKING, importNotice(imports.state.value, holder.importing)?.kind)
    }

    @Test
    fun `closing a page that told of a failure ends it`() = runTest {
        val id = home()
        val page = page(ImportOrigin.Existing(id))
        page.send()
        imports.state.value = refused("CORE_UNAVAILABLE", id)

        page.close()

        assertEquals(ImportState.Idle, imports.state.value)
    }

    @Test
    fun `a workspace that is no longer new says import is closed`() = runTest {
        val id = home()
        val page = page(ImportOrigin.Existing(id))
        page.send()

        imports.state.value = refused("WORKSPACE_NOT_IMPORTABLE", id)

        assertIs<ImportPage.Closed>(page.page.value)
    }

    @Test
    fun `another import running keeps Import asleep`() = runTest {
        imports.state.value = ImportState.Running(WorkspaceId("w9"))

        val page = page(ImportOrigin.Existing(home()))
        page.choose(Picked())

        assertEquals(ImportTrouble.BUSY, page.choosing().problem?.trouble)
        assertFalse(page.choosing().ready)
    }

    @Test
    fun `opening the workspace waits for the list and leaves the page`() = runTest {
        val id = home()
        val page = page(ImportOrigin.Existing(id))
        page.send()
        imports.state.value = ImportState.Done(id, 3, 24, 1250)

        page.open()

        assertTrue(page.done.first { it })
        assertEquals(ImportState.Idle, imports.state.value)
    }

    @Test
    fun `with no sign yet the chosen file can be sent again, and leaving does not end the watch`() = runTest {
        val id = home()
        val page = page(ImportOrigin.Existing(id))
        page.send()
        imports.state.value = refused("IMPORT_NOT_FINISHED", id)

        page.choose(Picked("again.mok"))
        page.close()

        assertEquals(ImportTrouble.NOT_FINISHED, page.choosing().problem?.trouble)
        assertTrue(page.choosing().ready)
        assertEquals(refused("IMPORT_NOT_FINISHED", id), imports.state.value)
        assertEquals(NoticeKind.IMPORT_CHECKING, importNotice(imports.state.value, holder.importing)?.kind)
    }

    @Test
    fun `an import that never arrived has failed, and leaving dismisses it`() = runTest {
        val id = home()
        val page = page(ImportOrigin.Existing(id))
        page.send()
        imports.state.value = refused("IMPORT_NEVER_ARRIVED", id)

        assertEquals(ImportTrouble.NEVER_ARRIVED, page.choosing().problem?.trouble)
        assertEquals(NoticeKind.IMPORT_NOT_FINISHED, importNotice(imports.state.value, holder.importing)?.kind)
        page.close()

        assertEquals(ImportState.Idle, imports.state.value)
    }

    @Test
    fun `the phone's own block reads as a new workspace, not as an import to wait for`() = runTest {
        val id = home()
        val blocked = object : Ledger by world.ledger {
            override fun workspaceList() = world.ledger.workspaceList().map { list ->
                list?.map { it.copy(status = WorkspaceStatus.IMPORTING, writable = false, firstWriteClosesImport = true) }
            }
        }
        val saved = SavedStateHandle(mapOf("importStarted" to true, "importWorkspace" to id.value))

        val page = ImportViewModel(blocked, world.sync, imports, world.outbox, holder, saved)
        page.show(NEW)

        assertEquals(ImportTrouble.INTERRUPTED, page.choosing().problem?.trouble)
    }

    @Test
    fun `refused changes and a renewed sign-in have their own words`() = runTest {
        val id = home()
        val page = page(ImportOrigin.Existing(id))
        page.send()
        imports.state.value = refused("WRITES_REFUSED", id)
        assertEquals(ImportTrouble.REFUSED_WRITES, page.choosing().problem?.trouble)

        page.import()
        imports.state.value = refused("TOKEN_RENEWED", id)
        assertEquals(ImportTrouble.RENEWED, page.choosing().problem?.trouble)
    }
}
