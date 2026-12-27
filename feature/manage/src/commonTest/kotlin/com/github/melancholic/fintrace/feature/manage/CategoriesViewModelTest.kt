package com.github.melancholic.fintrace.feature.manage

import androidx.lifecycle.SavedStateHandle
import com.github.melancholic.fintrace.core.domain.Category
import com.github.melancholic.fintrace.core.domain.CategoryTree
import com.github.melancholic.fintrace.core.domain.Kind
import com.github.melancholic.fintrace.core.domain.Ledger
import com.github.melancholic.fintrace.core.domain.SystemCategory
import com.github.melancholic.fintrace.core.domain.WorkspaceId
import com.github.melancholic.fintrace.core.domain.Write
import com.github.melancholic.fintrace.core.fakes.FakeWorld
import com.github.melancholic.fintrace.core.fakes.Scenario
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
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
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class CategoriesViewModelTest {
    private val world = FakeWorld(Scenario.ORDINARY)

    // The app's scope, which no page clears.
    private val app = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)

    @BeforeTest
    fun setMain() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @AfterTest
    fun resetMain() = Dispatchers.resetMain()

    private suspend fun list(of: FakeWorld = world) =
        CategoriesViewModel(of.ledger, of.outbox, of.sync, SavedStateHandle(), app).also { it.loaded() }

    private suspend fun CategoriesViewModel.loaded() = state.first { it is CategoriesState.Loaded } as CategoriesState.Loaded

    private suspend fun workspace(of: FakeWorld = world) = of.ledger.openWorkspace().first()!!.id

    private suspend fun tree() = world.ledger.categories(workspace()).first()

    // The first live one with something inside, or without.
    private suspend fun parent(): Category = tree().let { tree ->
        tree.all.first { it.kind == Kind.EXPENSE && it.system == null && !it.archived && tree.children(it.id).isNotEmpty() }
    }

    @Test
    fun `an emptied copy is waited out`() = runTest {
        val ledger = object : Ledger by world.ledger {
            override fun categories(workspace: WorkspaceId) = flowOf(CategoryTree(emptyList()))
        }
        val model = CategoriesViewModel(ledger, world.outbox, world.sync, SavedStateHandle(), app)
        val seen = mutableListOf<CategoriesState>()

        app.launch { model.state.collect { seen += it } }

        assertEquals(listOf<CategoriesState>(CategoriesState.Loading), seen)
    }

    @Test
    fun `the whole tree is listed by name, what is inside under its parent`() = runTest {
        val state = list().loaded()
        val tree = tree()

        val top = state.rows.filter { it.depth == 0 }.map { it.category.name }
        assertEquals(top.sortedBy { it.lowercase() }, top)
        state.rows.forEachIndexed { index, row ->
            if (row.depth > 0) {
                val parent = state.rows.take(index).last { it.depth == row.depth - 1 }
                assertEquals(parent.category.id, row.category.parentId)
            }
        }
        assertEquals(tree.all.count { it.kind == Kind.EXPENSE && !it.archived } - 2, state.rows.size)
    }

    @Test
    fun `Others stands apart and roots are never listed`() = runTest {
        val state = list().loaded()

        assertEquals(SystemCategory.EXPENSE_OTHERS, state.others.system)
        assertTrue(state.rows.none { it.category.system != null })
    }

    @Test
    fun `income has its own list`() = runTest {
        val model = list()

        model.kind(Kind.INCOME)
        val state = model.state.first { it is CategoriesState.Loaded && it.kind == Kind.INCOME } as CategoriesState.Loaded

        assertEquals(SystemCategory.INCOME_OTHERS, state.others.system)
        assertTrue(state.rows.all { it.category.kind == Kind.INCOME })
    }

    @Test
    fun `the archived are counted, and those under a live parent can be restored`() = runTest {
        val parent = parent()
        val children = tree().children(parent.id)
        world.outbox.submit(workspace(), Write.ArchiveCategory(parent.id))

        val state = list().loaded()

        assertEquals(children.size + 1, state.archivedCount)
        assertEquals(listOf(parent.id), state.restorable.map { it.category.id })
        assertEquals(children.size, state.restorable.single().inside)
        assertTrue(state.rows.none { it.category.id == parent.id })
    }

    @Test
    fun `restoring writes once and brings back that one alone`() = runTest {
        val parent = parent()
        world.outbox.submit(workspace(), Write.ArchiveCategory(parent.id))
        val model = list()

        model.restore(parent.id)
        model.restore(parent.id)

        assertEquals(1, world.submitted.value.count { it is Write.RestoreCategory })
        val state = model.loaded()
        assertTrue(state.rows.any { it.category.id == parent.id })
        assertTrue(state.restorable.isNotEmpty())
    }

    @Test
    fun `a failed restore is said so and may be tried again`() = runTest {
        val parent = parent()
        world.outbox.submit(workspace(), Write.ArchiveCategory(parent.id))
        var fails = true
        val outbox = object : com.github.melancholic.fintrace.core.domain.Outbox by world.outbox {
            override suspend fun submit(workspace: com.github.melancholic.fintrace.core.domain.WorkspaceId, write: Write) {
                if (fails) error("no room") else world.outbox.submit(workspace, write)
            }
        }
        val model = CategoriesViewModel(world.ledger, outbox, world.sync, SavedStateHandle(), app)
        model.loaded()

        model.restore(parent.id)
        assertTrue((model.state.first { it is CategoriesState.Loaded && it.failed } as CategoriesState.Loaded).failed)

        fails = false
        model.restore(parent.id)
        val state = model.state.first { it is CategoriesState.Loaded && !it.failed } as CategoriesState.Loaded
        assertFalse(state.failed)
        assertEquals(1, world.submitted.value.count { it is Write.RestoreCategory })
    }

    @Test
    fun `a workspace that takes nothing is read only`() = runTest {
        val archived = FakeWorld(Scenario.ARCHIVED)

        assertFalse(list(archived).loaded().writable)
    }

    @Test
    fun `before the first pull there is no tree to show`() = runTest {
        val fresh = FakeWorld(Scenario.FIRST_PULL)
        val model = CategoriesViewModel(fresh.ledger, fresh.outbox, fresh.sync, SavedStateHandle(), app)

        assertIs<CategoriesState.NeverPulled>(model.state.first { it !is CategoriesState.Loading })
        assertNull(fresh.submitted.value.firstOrNull())
    }
}
