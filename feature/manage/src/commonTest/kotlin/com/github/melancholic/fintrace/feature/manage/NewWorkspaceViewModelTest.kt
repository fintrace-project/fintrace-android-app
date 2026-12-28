package com.github.melancholic.fintrace.feature.manage

import androidx.lifecycle.SavedStateHandle
import com.github.melancholic.fintrace.core.domain.Amount
import com.github.melancholic.fintrace.core.domain.CreationState
import com.github.melancholic.fintrace.core.domain.Import
import com.github.melancholic.fintrace.core.domain.ImportState
import com.github.melancholic.fintrace.core.domain.Ledger
import com.github.melancholic.fintrace.core.domain.Refusal
import com.github.melancholic.fintrace.core.domain.Stopped
import com.github.melancholic.fintrace.core.domain.Sync
import com.github.melancholic.fintrace.core.domain.SyncState
import com.github.melancholic.fintrace.core.domain.WorkspaceCreation
import com.github.melancholic.fintrace.core.domain.WorkspaceDraft
import com.github.melancholic.fintrace.core.domain.WorkspaceId
import com.github.melancholic.fintrace.core.fakes.FakeWorld
import com.github.melancholic.fintrace.core.fakes.Scenario
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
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
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TestTimeSource
import kotlin.time.TimeMark
import kotlin.time.TimeSource

private fun category(key: String, vararg children: NewCategory) = NewCategory(key, key, null, children.toList())

private fun account(key: String) = NewAccount(key, key, null, "", "0", follows = true)

private fun defaults() = NewDefaults(
    "My finances",
    { "My finances $it" },
    listOf(category("Food", category("Cafes")), category("Home")),
    listOf(category("Salary")),
    listOf(account("Current"), account("Cash")),
)

// Every tap comes long after the last one.
private object Unhurried : TimeSource {
    override fun markNow() = object : TimeMark {
        override fun elapsedNow() = 1.hours
    }
}

// Stays wherever the test puts it.
private class HeldCreation : WorkspaceCreation {
    override val state = MutableStateFlow<CreationState>(CreationState.Idle)
    val drafts = mutableListOf<WorkspaceDraft>()

    override fun create(draft: WorkspaceDraft) {
        drafts += draft
        state.value = CreationState.Sending(0, 5)
    }

    override fun retry() = Unit

    override fun dismiss() {
        if (state.value !is CreationState.Sending) state.value = CreationState.Idle
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class NewWorkspaceViewModelTest {
    private val holder = NewDraftHolder()

    @BeforeTest
    fun setMain() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @AfterTest
    fun resetMain() = Dispatchers.resetMain()

    private fun viewModel(
        world: FakeWorld,
        creation: WorkspaceCreation = world.creation,
        saved: SavedStateHandle = SavedStateHandle(),
        sync: Sync = world.sync,
        ledger: Ledger = world.ledger,
        time: TimeSource = Unhurried,
        imports: Import = world.imports,
    ) = NewWorkspaceViewModel(ledger, sync, creation, holder, saved, imports, time).apply { start(defaults()) }

    private fun NewWorkspaceViewModel.next() = next(editing().step)

    private fun NewWorkspaceViewModel.skip() = skip(editing().step)

    private fun NewWorkspaceViewModel.toAccounts() = repeat(3) { next() }

    private fun synced(world: FakeWorld, stopped: Stopped?) = object : Sync by world.sync {
        override val state = MutableStateFlow(SyncState(stopped = stopped))
    }

    private fun NewWorkspaceViewModel.editing() = assertIs<NewWorkspaceState.Editing>(state.value)

    @Test
    fun `the name is one none has, and the currency the latest workspace's`() = runTest {
        val first = viewModel(FakeWorld(Scenario.NO_WORKSPACES))
        assertEquals("My finances" to "EUR", first.editing().content.let { it.name to it.currency })
        assertFalse(first.editing().canCreateNow)

        val world = FakeWorld(Scenario.NO_WORKSPACES)
        world.creation.create(WorkspaceDraft(" my FINANCES ", "CHF", emptyList(), emptyList(), emptyList()))
        world.creation.dismiss()
        val second = viewModel(world)

        assertEquals("My finances 2" to "CHF", second.editing().content.let { it.name to it.currency })
        assertTrue(second.editing().canCreateNow)
    }

    @Test
    fun `accounts follow the currency until one is edited`() = runTest {
        val model = viewModel(FakeWorld(Scenario.ORDINARY))
        val (current, cash) = model.editing().content.accounts.map { it.key }
        model.edit(NewStep.ACCOUNTS, cash)
        model.saveEditor()
        model.edit(NewStep.ACCOUNTS, current)
        model.editorBalance("100")
        model.saveEditor()

        model.currency("USD")

        assertEquals(listOf("EUR", "USD"), model.editing().content.accounts.map { it.currency })
    }

    @Test
    fun `what was changed is what is sent, through the steps`() = runTest {
        val world = FakeWorld(Scenario.ORDINARY)
        val creation = HeldCreation()
        val model = viewModel(world, creation)
        model.name("  Trips ")
        model.next()
        val food = model.editing().content.expense.first()
        model.edit(NewStep.EXPENSE, food.key)
        model.add(NewStep.EXPENSE)
        model.editorName("Bakery")
        model.saveEditor()
        model.remove(NewStep.EXPENSE, "Cafes")
        model.saveEditor()
        model.remove(NewStep.EXPENSE, "Home")
        model.next()
        model.skip()
        model.edit(NewStep.ACCOUNTS, model.editing().content.accounts.first().key)
        model.editorBalance("-12.5")
        model.saveEditor()
        model.next()

        val sent = creation.drafts.single()
        assertEquals("Trips", sent.name)
        assertEquals(listOf("Food" to listOf("Bakery")), sent.expense.map { it.name to it.children.map { child -> child.name } })
        assertEquals(emptyList(), sent.income)
        assertEquals(listOf(Amount(-125_000), Amount(0)), sent.accounts.map { it.initialBalance })
        assertEquals(emptyList(), world.submitted.value)
    }

    @Test
    fun `going back to a skipped step takes its part back`() = runTest {
        val creation = HeldCreation()
        val model = viewModel(FakeWorld(Scenario.ORDINARY), creation)
        model.next()
        model.skip()
        model.back()
        model.back()

        model.create()

        assertEquals(2, creation.drafts.single().expense.size)
    }

    @Test
    fun `an edit left or removed is not in the draft`() = runTest {
        val model = viewModel(FakeWorld(Scenario.ORDINARY))
        val before = model.editing().content
        model.edit(NewStep.EXPENSE, "Food")
        model.editorName("Other")
        model.add(NewStep.EXPENSE)
        model.editorName("Bakery")
        model.saveEditor()
        model.closeEditor()

        assertEquals(before, model.editing().content)
        assertFalse(model.editing().edited)
    }

    @Test
    fun `a name a sibling has, or one not allowed, is not taken`() = runTest {
        val model = viewModel(FakeWorld(Scenario.ORDINARY))
        model.add(NewStep.EXPENSE)
        model.editorName(" food ")
        model.saveEditor()
        assertEquals(EditorProblem.DUPLICATE, model.editing().editorProblem)

        model.editorName("a\tb")
        assertEquals(EditorProblem.CHARACTERS, model.editing().editorProblem)
        model.closeEditor()

        model.edit(NewStep.EXPENSE, "Food")
        model.add(NewStep.EXPENSE)
        model.editorName("Cafes")
        model.saveEditor()

        assertEquals(EditorProblem.DUPLICATE, model.editing().editorProblem)
    }

    @Test
    fun `a blank name stays on the first step`() = runTest {
        val creation = HeldCreation()
        val model = viewModel(FakeWorld(Scenario.ORDINARY), creation)
        model.name("  ")

        model.next()
        model.create()

        assertEquals(NewStep.NAME, model.editing().step)
        assertEquals(emptyList(), creation.drafts)
    }

    @Test
    fun `done opens the new workspace and leaves`() = runTest {
        val world = FakeWorld(Scenario.ORDINARY)
        val model = viewModel(world)

        model.create()

        assertTrue(model.done.value)
        assertEquals("My finances", world.ledger.openWorkspace().first()?.name)
        assertEquals(CreationState.Idle, world.creation.state.value)
    }

    @Test
    fun `a refused workspace is back at the name with everything kept, and can be sent again`() = runTest {
        val world = FakeWorld(Scenario.CREATION_REFUSED)
        val model = viewModel(world)
        model.next()
        model.remove(NewStep.EXPENSE, "Home")
        model.next()
        model.next()
        model.next()

        assertEquals(NewStep.NAME, model.editing().step)
        assertEquals("VALIDATION_FAILED", model.editing().refusal?.code)
        assertEquals(listOf("Food"), model.editing().content.expense.map { it.name })

        // The same refusal again: said again, and on the same step.
        model.next()
        model.next()
        model.next()
        model.next()
        assertEquals(NewStep.NAME, model.editing().step)

        model.name("Trips")
        assertNull(model.editing().refusal)
    }

    @Test
    fun `a lost answer is said to be one, and renaming keeps the warning`() = runTest {
        val model = viewModel(FakeWorld(Scenario.CREATION_NO_ANSWER))

        model.create()

        assertTrue(model.editing().unknownOutcome)
        model.name("Trips")
        assertTrue(model.editing().unknownOutcome)
    }

    @Test
    fun `what is missing is named, and a retry ends it`() = runTest {
        val world = FakeWorld(Scenario.CREATION_PARTIAL)
        val model = viewModel(world)

        model.create()

        assertEquals(listOf("Current", "Cash"), assertIs<NewWorkspaceState.Failed>(model.state.value).unsent)
        model.retry()
        assertTrue(model.done.value)
    }

    @Test
    fun `a half made workspace can be opened`() = runTest {
        val world = FakeWorld(Scenario.CREATION_PARTIAL)
        val model = viewModel(world)
        model.create()

        model.openFailed()

        assertTrue(model.done.value)
        assertEquals("My finances", world.ledger.openWorkspace().first()?.name)
    }

    @Test
    fun `a workspace not on the phone yet is waited for, and opened when it is`() = runTest {
        val world = FakeWorld(Scenario.ORDINARY)
        val creation = HeldCreation()
        val listed = MutableStateFlow(world.ledger.workspaces().first())
        val opened = mutableListOf<WorkspaceId>()
        val ledger = object : Ledger by world.ledger {
            override fun workspaces() = listed

            override suspend fun open(id: WorkspaceId) {
                opened += id
            }
        }
        val model = viewModel(world, creation, ledger = ledger)
        model.create()
        creation.state.value = CreationState.Done(WorkspaceId("later"))

        assertIs<NewWorkspaceState.Opening>(model.state.value)
        assertFalse(model.done.value)
        listed.value += listed.value.first().copy(id = WorkspaceId("later"))

        assertEquals(listOf(WorkspaceId("later")), opened)
        assertTrue(model.done.value)
    }

    @Test
    fun `a copy gone while opening leaves the page all the same`() = runTest {
        val world = FakeWorld(Scenario.ORDINARY)
        val ledger = object : Ledger by world.ledger {
            override suspend fun open(id: WorkspaceId) = error("The local copy is gone")
        }
        val model = viewModel(world, ledger = ledger)

        model.create()

        assertTrue(model.done.value)
    }

    @Test
    fun `a page left while sending finds it going, and a refusal brings the draft back`() = runTest {
        val world = FakeWorld(Scenario.ORDINARY)
        val creation = HeldCreation()
        val first = viewModel(world, creation)
        first.name("Trips")
        first.create()
        first.leave()

        val second = viewModel(world, creation)
        assertEquals("Trips", assertIs<NewWorkspaceState.Sending>(second.state.value).name)
        creation.state.value = CreationState.Failed(null, listOf("Food"), null)

        assertEquals("Trips", second.editing().content.name)
        assertEquals(1, creation.drafts.size)
    }

    @Test
    fun `a workspace made while nobody watched is not opened by a new wizard`() = runTest {
        val world = FakeWorld(Scenario.ORDINARY)
        val creation = HeldCreation()
        creation.state.value = CreationState.Done(WorkspaceId("made"))

        val next = viewModel(world, creation)

        assertEquals(NewStep.NAME, next.editing().step)
        assertFalse(next.done.value)
    }

    @Test
    fun `the draft comes back after the process was killed`() = runTest {
        val saved = SavedStateHandle()
        val world = FakeWorld(Scenario.ORDINARY)
        viewModel(world, saved = saved).apply {
            name("Trips")
            next()
            remove(NewStep.EXPENSE, "Home")
            add(NewStep.EXPENSE)
            editorName("Ga")
        }

        val restored = viewModel(FakeWorld(Scenario.ORDINARY), saved = saved).editing()

        assertEquals("Trips" to NewStep.EXPENSE, restored.content.name to restored.step)
        assertEquals("Ga", restored.editor?.name)
        assertEquals(listOf("Food"), restored.content.expense.map { it.name })
        assertFalse(restored.unknownOutcome)
    }

    @Test
    fun `killed while sending, nothing is sent again and the accounts get new ids`() = runTest {
        val saved = SavedStateHandle()
        val world = FakeWorld(Scenario.ORDINARY)
        val first = HeldCreation()
        viewModel(world, first, saved).apply {
            toAccounts()
            next()
        }
        val second = HeldCreation()

        val model = viewModel(world, second, saved)

        assertEquals(emptyList(), second.drafts)
        model.create()
        assertNotEquals(first.drafts.single().accounts.map { it.key }, second.drafts.single().accounts.map { it.key })
    }

    @Test
    fun `killed while sending from the last step, the warning is where the page comes back`() = runTest {
        val saved = SavedStateHandle()
        val world = FakeWorld(Scenario.ORDINARY)
        viewModel(world, HeldCreation(), saved).apply {
            toAccounts()
            next()
            add(NewStep.ACCOUNTS)
        }

        val model = viewModel(world, HeldCreation(), saved).editing()

        assertEquals(NewStep.NAME, model.step)
        assertNull(model.editor)
        assertTrue(model.unknownOutcome)
    }

    @Test
    fun `the warning outlives a second kill, and an answer ends it`() = runTest {
        val saved = SavedStateHandle()
        val world = FakeWorld(Scenario.ORDINARY)
        viewModel(world, HeldCreation(), saved).apply {
            toAccounts()
            next()
        }
        viewModel(world, HeldCreation(), saved)
        val creation = HeldCreation()

        val model = viewModel(world, creation, saved)

        assertTrue(model.editing().unknownOutcome)
        model.create()
        creation.state.value = CreationState.Failed(null, emptyList(), Refusal("VALIDATION_FAILED", emptySet(), null))
        assertFalse(model.editing().unknownOutcome)
    }

    @Test
    fun `skip on the last step that sends nothing takes nothing from the page`() = runTest {
        val world = FakeWorld(Scenario.ORDINARY)
        val sync = synced(world, null)
        val creation = HeldCreation()
        val model = viewModel(world, creation, sync = sync)
        model.toAccounts()
        sync.state.value = SyncState(stopped = Stopped.Offline)
        model.skip()
        sync.state.value = SyncState()

        model.next()

        assertEquals(2, creation.drafts.single().accounts.size)
    }

    @Test
    fun `killed after skip on the last step, the skip holds until the step is seen again`() = runTest {
        val saved = SavedStateHandle()
        val world = FakeWorld(Scenario.ORDINARY)
        viewModel(world, HeldCreation(), saved).apply {
            toAccounts()
            skip()
        }
        val second = HeldCreation()
        val model = viewModel(world, second, saved)

        model.create()
        second.state.value = CreationState.Failed(null, emptyList(), null)
        model.toAccounts()
        model.next()

        assertEquals(listOf(0, 2), second.drafts.map { it.accounts.size })
    }

    @Test
    fun `accounts skipped stay so through a refusal`() = runTest {
        val creation = HeldCreation()
        val model = viewModel(FakeWorld(Scenario.ORDINARY), creation)
        model.toAccounts()
        model.skip()
        creation.state.value = CreationState.Failed(null, emptyList(), Refusal("VALIDATION_FAILED", emptySet(), null))
        model.name("Trips")

        model.create()

        assertEquals(emptyList(), creation.drafts.last().accounts)
    }

    @Test
    fun `killed on the page of a half made workspace, the draft comes back as one sent`() = runTest {
        val saved = SavedStateHandle()
        val world = FakeWorld(Scenario.ORDINARY)
        val first = HeldCreation()
        viewModel(world, first, saved).apply {
            toAccounts()
            next()
        }
        first.state.value = CreationState.Failed(WorkspaceId("made"), listOf("Cash"), null)
        val second = HeldCreation()

        val model = viewModel(world, second, saved)

        assertEquals(NewStep.NAME, model.editing().step)
        assertTrue(model.editing().unknownOutcome)
        model.create()
        assertNotEquals(first.drafts.single().accounts.map { it.key }, second.drafts.single().accounts.map { it.key })
    }

    @Test
    fun `killed during a retry, the warning is there`() = runTest {
        val saved = SavedStateHandle()
        val world = FakeWorld(Scenario.ORDINARY)
        val first = HeldCreation()
        val model = viewModel(world, first, saved)
        model.create()
        first.state.value = CreationState.Failed(WorkspaceId("made"), listOf("Cash"), null)
        model.retry()
        first.state.value = CreationState.Sending(4, 5)

        assertTrue(viewModel(world, HeldCreation(), saved).editing().unknownOutcome)
    }

    @Test
    fun `a half made workspace is still told of after the page was left and opened again`() = runTest {
        val world = FakeWorld(Scenario.ORDINARY)
        val creation = HeldCreation()
        viewModel(world, creation).apply {
            create()
            leave()
        }
        creation.state.value = CreationState.Failed(WorkspaceId("made"), listOf("Cash"), null)

        assertIs<NewWorkspaceState.Failed>(viewModel(world, creation).state.value)
    }

    @Test
    fun `a stop that passes leaves the warning of a lost answer`() = runTest {
        val world = FakeWorld(Scenario.ORDINARY)
        val sync = synced(world, Stopped.Unavailable(502))
        val creation = HeldCreation()
        val model = viewModel(world, creation, sync = sync)
        model.create()
        creation.state.value = CreationState.Failed(null, emptyList(), null)

        sync.state.value = SyncState()

        assertNull(model.editing().blocked)
        assertTrue(model.editing().unknownOutcome)
    }

    @Test
    fun `a page rebuilt while a failure is held keeps its step and editor`() = runTest {
        val saved = SavedStateHandle()
        val creation = HeldCreation()
        val world = FakeWorld(Scenario.ORDINARY)
        viewModel(world, creation, saved).apply {
            create()
            creation.state.value = CreationState.Failed(null, emptyList(), Refusal("X", emptySet(), null))
            next()
            add(NewStep.EXPENSE)
            editorName("Ga")
        }

        val again = viewModel(world, creation, saved).editing()

        assertEquals(NewStep.EXPENSE, again.step)
        assertEquals("Ga", again.editor?.name)
    }

    @Test
    fun `a saved draft that cannot be read is started afresh`() = runTest {
        val saved = SavedStateHandle(mapOf("wizard" to "{\"content\":{}}"))

        val model = viewModel(FakeWorld(Scenario.ORDINARY), saved = saved)

        assertEquals("My finances", model.editing().content.name)
    }

    @Test
    fun `what stood in the way is said instead of a lost answer`() = runTest {
        listOf(Stopped.SignInNeeded, Stopped.NoAccess(403), Stopped.Unavailable(429)).forEach { stopped ->
            val world = FakeWorld(Scenario.ORDINARY)
            val creation = HeldCreation()
            val model = viewModel(world, creation, sync = synced(world, stopped))
            model.create()
            creation.state.value = CreationState.Failed(null, emptyList(), null)

            assertEquals(stopped, model.editing().blocked)

            model.create()
            creation.state.value = CreationState.Failed(WorkspaceId("made"), listOf("Food"), null)

            assertEquals(stopped, assertIs<NewWorkspaceState.Failed>(model.state.value).blocked)
            model.leave()
        }
    }

    @Test
    fun `a second tap right after the step changed does nothing`() = runTest {
        val clock = TestTimeSource()
        val creation = HeldCreation()
        val model = viewModel(FakeWorld(Scenario.ORDINARY), creation, time = clock)
        model.next()
        clock += 1.seconds
        model.next()

        model.next()
        model.skip()
        assertEquals(NewStep.INCOME, model.editing().step)
        clock += 1.seconds
        model.next()
        model.next()
        model.skip()

        assertEquals(NewStep.ACCOUNTS, model.editing().step)
        assertEquals(emptyList(), creation.drafts)
    }

    @Test
    fun `a tap drawn for another step does nothing`() = runTest {
        val model = viewModel(FakeWorld(Scenario.ORDINARY))
        model.next()
        model.next()

        model.next(NewStep.NAME)
        model.skip(NewStep.NAME)

        assertEquals(NewStep.INCOME, model.editing().step)
    }

    @Test
    fun `offline nothing is sent`() = runTest {
        val world = FakeWorld(Scenario.ORDINARY)
        val creation = HeldCreation()
        val model = viewModel(world, creation, sync = synced(world, Stopped.Offline))
        assertTrue(model.editing().offline)

        model.create()
        model.next()
        model.next()
        model.next()
        model.skip()

        assertEquals(emptyList(), creation.drafts)
    }

    @Test
    fun `Import history makes it two steps, and Back returns with the choice kept`() = runTest {
        val world = FakeWorld(Scenario.EMPTY)
        val model = viewModel(world)

        model.history(true)
        model.next(NewStep.NAME)

        assertEquals("My finances", assertIs<NewWorkspaceState.Import>(model.state.value).name)
        assertTrue(model.back())
        assertTrue(model.editing().history)
        assertEquals(emptyList(), world.startedImports.value)
    }

    @Test
    fun `after an import that never arrived is left, a new workspace starts afresh`() = runTest {
        val world = FakeWorld(Scenario.EMPTY)
        val imports = HeldImport()
        val model = viewModel(world, imports = imports)
        model.history(true)
        model.next(NewStep.NAME)
        val page = ImportViewModel(world.ledger, world.sync, imports, world.outbox, holder, SavedStateHandle())
        page.show(ImportOrigin.New("My finances", "EUR"))
        page.choose(Picked())
        page.import()
        imports.state.value = ImportState.Refused(null, Refusal("IMPORT_NEVER_ARRIVED", emptySet(), null))

        page.close()

        assertEquals(ImportState.Idle, imports.state.value)
        assertFalse(viewModel(world, imports = imports).editing().history)
    }
}
