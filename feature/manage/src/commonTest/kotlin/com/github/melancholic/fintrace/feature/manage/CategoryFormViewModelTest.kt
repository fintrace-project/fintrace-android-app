package com.github.melancholic.fintrace.feature.manage

import androidx.lifecycle.SavedStateHandle
import com.github.melancholic.fintrace.core.domain.Category
import com.github.melancholic.fintrace.core.domain.CategoryContent
import com.github.melancholic.fintrace.core.domain.Kind
import com.github.melancholic.fintrace.core.domain.NameProblem
import com.github.melancholic.fintrace.core.domain.Outbox
import com.github.melancholic.fintrace.core.domain.WorkspaceId
import com.github.melancholic.fintrace.core.domain.Write
import com.github.melancholic.fintrace.core.fakes.FakeWorld
import com.github.melancholic.fintrace.core.fakes.Scenario
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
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
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class CategoryFormViewModelTest {
    private val world = FakeWorld(Scenario.ORDINARY)

    // The app's scope, which no page clears.
    private val app = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)

    @BeforeTest
    fun setMain() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @AfterTest
    fun resetMain() = Dispatchers.resetMain()

    private fun model(
        request: CategoryRequest,
        saved: SavedStateHandle = SavedStateHandle(),
        of: FakeWorld = world,
        outbox: Outbox = of.outbox,
    ) = CategoryFormViewModel(request, of.ledger, outbox, saved, app)

    private fun CategoryFormViewModel.filled() = assertIs<CategoryFormState.Form>(state.value)

    private suspend fun workspace(of: FakeWorld = world) = of.ledger.openWorkspace().first()!!.id

    private suspend fun tree(of: FakeWorld = world) = of.ledger.categories(workspace(of)).first()

    private suspend fun parent(): Category = tree().let { tree ->
        tree.all.first { it.kind == Kind.EXPENSE && it.system == null && !it.archived && tree.children(it.id).isNotEmpty() }
    }

    private suspend fun root() = tree().root(Kind.EXPENSE).id

    private suspend fun adding(saved: SavedStateHandle = SavedStateHandle()) = model(CategoryRequest(parentId = root().value), saved)

    private suspend fun editing(category: Category, saved: SavedStateHandle = SavedStateHandle()) =
        model(CategoryRequest(id = category.id.value), saved)

    private fun written() = world.submitted.value.single()

    @Test
    fun `a new category takes its parent's kind, with a trimmed name`() = runTest {
        val income = tree().root(Kind.INCOME).id
        val model = model(CategoryRequest(parentId = income.value))

        model.name("  Gifts  ")
        model.icon("icon.giving.gift")
        model.save()

        val write = assertIs<Write.CreateCategory>(written())
        assertEquals(Kind.INCOME, write.kind)
        assertEquals(CategoryContent(income, "Gifts", "icon.giving.gift"), write.content)
        assertTrue(model.done.value)
    }

    @Test
    fun `a bad name is said under the field, an empty one only once Save is pressed`() = runTest {
        val model = adding()
        assertNull(model.filled().problem)

        model.save()
        assertEquals(NameProblem.REQUIRED, model.filled().problem)

        model.name("a\tb")
        assertEquals(NameProblem.CHARACTERS, model.filled().problem)
        model.save()
        model.name("a".repeat(61))
        assertEquals(NameProblem.TOO_LONG, model.filled().problem)
        model.save()

        assertTrue(world.submitted.value.isEmpty())
        assertFalse(model.done.value)
    }

    @Test
    fun `a second tap writes nothing`() = runTest {
        val model = adding()
        model.name("Gifts")

        model.save()
        model.save()

        assertEquals(1, world.submitted.value.size)
    }

    @Test
    fun `a failed write is said so, and the next tap tries again`() = runTest {
        var fails = true
        val outbox = object : Outbox by world.outbox {
            override suspend fun submit(workspace: WorkspaceId, write: Write) {
                if (fails) error("no room") else world.outbox.submit(workspace, write)
            }
        }
        val model = model(CategoryRequest(parentId = root().value), outbox = outbox)
        model.name("Gifts")

        model.save()
        assertTrue(model.filled().failed)
        assertFalse(model.done.value)

        fails = false
        model.save()
        assertEquals(1, world.submitted.value.size)
        assertTrue(model.done.value)
    }

    @Test
    fun `a move, a rename and an icon go in one revise`() = runTest {
        val parent = parent()
        val child = tree().children(parent.id).first()
        val model = editing(child)

        model.name("Renamed")
        model.icon("icon.food.cafe")
        model.inside(root())
        model.save()

        val write = assertIs<Write.ReviseCategory>(written())
        assertEquals(CategoryContent(root(), "Renamed", "icon.food.cafe"), write.content)
    }

    @Test
    fun `nothing changed, Save writes nothing and leaves`() = runTest {
        val model = editing(parent())

        model.save()

        assertTrue(world.submitted.value.isEmpty())
        assertTrue(model.done.value)
    }

    @Test
    fun `it may not go inside itself, what is inside it or Others`() = runTest {
        val parent = parent()
        val inside = tree().children(parent.id).map { it.id }.toSet()

        val state = editing(parent).filled()

        val targets = state.targets.map { it.category.id }.toSet()
        assertFalse(parent.id in targets)
        assertTrue(targets.intersect(inside).isEmpty())
        assertFalse(tree().others(Kind.EXPENSE).id in targets)
        assertEquals(root(), state.top)
        assertTrue(targets.isNotEmpty())
    }

    @Test
    fun `an edit lists what is inside, and an archive names it`() = runTest {
        val parent = parent()
        val children = tree().children(parent.id)

        val state = editing(parent).filled()

        assertEquals(children.map { it.name }.sorted(), state.subcategories.map { it.name })
        assertEquals(children.map { it.id }.toSet(), state.descendants.map { it.id }.toSet())
    }

    @Test
    fun `an archive writes once and leaves, whatever was typed`() = runTest {
        val parent = parent()
        val model = editing(parent)

        model.name("Typed, not saved")
        model.archive()
        model.archive()

        assertEquals(Write.ArchiveCategory(parent.id), written())
        assertTrue(model.done.value)
    }

    @Test
    fun `a form whose category was archived elsewhere says so`() = runTest {
        val parent = parent()
        val model = editing(parent)

        world.outbox.submit(workspace(), Write.ArchiveCategory(parent.id))

        assertEquals(CategoryFormState.Closed.Archived(parent.name), model.state.value)
        model.save()
        assertEquals(1, world.submitted.value.size)
    }

    @Test
    fun `a picked parent archived elsewhere keeps the draft until another is picked`() = runTest {
        val parent = parent()
        val model = model(CategoryRequest(parentId = parent.id.value))
        model.name("Gifts")

        world.outbox.submit(workspace(), Write.ArchiveCategory(parent.id))

        assertEquals("Gifts", model.filled().name)
        assertTrue(model.filled().parentUnusable)
        model.save()
        assertEquals(1, world.submitted.value.size)

        model.inside(root())
        assertFalse(model.filled().parentUnusable)
        model.save()

        assertEquals(root(), assertIs<Write.CreateCategory>(world.submitted.value.last()).content.parentId)
    }

    @Test
    fun `a picked parent moved under the edited category holds the button`() = runTest {
        val edited = parent()
        val model = editing(edited)
        val picked = model.filled().targets.first().category
        model.inside(picked.id)

        world.outbox.submit(workspace(), Write.ReviseCategory(picked.id, CategoryContent(edited.id, picked.name, picked.icon)))

        assertTrue(model.filled().parentUnusable)
        model.save()
        assertEquals(1, world.submitted.value.size)
        assertFalse(model.done.value)
    }

    @Test
    fun `a system category has no form`() = runTest {
        val others = tree().others(Kind.EXPENSE)

        assertEquals(CategoryFormState.Gone, editing(others).state.value)
    }

    @Test
    fun `a workspace that takes nothing has no form`() = runTest {
        val archived = FakeWorld(Scenario.ARCHIVED)
        val root = tree(archived).root(Kind.EXPENSE).id

        assertEquals(CategoryFormState.Closed.Workspace, model(CategoryRequest(parentId = root.value), of = archived).state.value)
    }

    @Test
    fun `the first category of a new workspace warns that import closes`() = runTest {
        val empty = FakeWorld(Scenario.EMPTY)
        val root = tree(empty).root(Kind.EXPENSE).id

        assertTrue(model(CategoryRequest(parentId = root.value), of = empty).filled().closesImport)
        assertFalse(adding().filled().closesImport)
    }

    @Test
    fun `what was typed survives the app being killed`() = runTest {
        val saved = SavedStateHandle()
        adding(saved).apply {
            name("Gif")
            icon("icon.giving.gift")
        }

        val restored = adding(saved).filled()

        assertEquals("Gif", restored.name)
        assertEquals("icon.giving.gift", restored.icon)
    }

    @Test
    fun `a restored draft already in the ledger closes the form`() = runTest {
        val saved = SavedStateHandle()
        adding(saved).apply {
            name("Gifts")
            save()
        }

        val model = adding(saved)

        assertTrue(model.done.value)
        assertEquals(1, world.submitted.value.size)
    }

    @Test
    fun `a restored edit still compares with what it was opened on`() = runTest {
        val parent = parent()
        val saved = SavedStateHandle()
        editing(parent, saved).name("Renamed")

        val model = editing(parent, saved)
        model.save()

        assertEquals("Renamed", assertIs<Write.ReviseCategory>(written()).content.name)
    }
}
