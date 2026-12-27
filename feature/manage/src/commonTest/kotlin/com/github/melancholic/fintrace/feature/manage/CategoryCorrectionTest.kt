package com.github.melancholic.fintrace.feature.manage

import androidx.lifecycle.SavedStateHandle
import com.github.melancholic.fintrace.core.domain.Category
import com.github.melancholic.fintrace.core.domain.CategoryContent
import com.github.melancholic.fintrace.core.domain.CategoryId
import com.github.melancholic.fintrace.core.domain.Kind
import com.github.melancholic.fintrace.core.domain.Outbox
import com.github.melancholic.fintrace.core.domain.Write
import com.github.melancholic.fintrace.core.domain.WriteId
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

private const val ID = "01940009-0000-7000-8000-000000000001"

@OptIn(ExperimentalCoroutinesApi::class)
class CategoryCorrectionTest {
    private val world = FakeWorld(Scenario.ORDINARY)
    private val app = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)

    @BeforeTest
    fun setMain() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @AfterTest
    fun resetMain() = Dispatchers.resetMain()

    private fun form(
        id: WriteId,
        saved: SavedStateHandle = SavedStateHandle(),
        outbox: Outbox = world.outbox,
    ) = CategoryFormViewModel(CategoryRequest(refused = id.seq), world.ledger, outbox, saved, app)

    private fun CategoryFormViewModel.filled() = assertIs<CategoryFormState.Form>(state.value)

    private suspend fun workspace() = world.ledger.openWorkspace().first()!!.id

    private suspend fun category(name: String): Category = world.ledger.categories(workspace()).first().all.first { it.name == name }

    private suspend fun pets(parent: CategoryId? = null) =
        Write.CreateCategory(CategoryId(ID), Kind.EXPENSE, CategoryContent(parent ?: category("Food").id, "Pets", null))

    @Test
    fun `a refused new category goes again with its id and kind`() = runTest {
        val write = pets()
        val id = world.refuse(write, "INTERNAL")
        val model = form(id)

        assertEquals("Pets", model.filled().name)
        model.name("Animals")
        model.save()

        assertEquals(write.copy(content = write.content.copy(name = "Animals")), world.submitted.value.single())
        assertNull(world.outbox.refused(id))
    }

    @Test
    fun `a parent that cannot be used is left unchosen, with the button off`() = runTest {
        val id = world.refuse(pets(CategoryId("gone")), "CATEGORY_PARENT_REFUSED")
        val model = form(id)

        assertTrue(model.filled().unchosen)
        assertTrue(model.filled().parentUnusable)
        model.save()
        assertTrue(world.submitted.value.isEmpty())

        model.inside(category("Food").id)

        assertFalse(model.filled().unchosen)
        assertFalse(model.filled().parentUnusable)
    }

    @Test
    fun `a refused change stays a change`() = runTest {
        val groceries = category("Groceries")
        val write = Write.ReviseCategory(groceries.id, CategoryContent(checkNotNull(groceries.parentId), "Market", null))
        val id = world.refuse(write, "INTERNAL")
        val model = form(id)

        model.save()

        assertEquals(write, world.submitted.value.single())
    }

    @Test
    fun `a category discarded while its form is open is not created`() = runTest {
        val id = world.refuse(pets(), "INTERNAL")
        val open = form(id)

        world.outbox.discard(id)
        open.save()

        assertEquals(CategoryFormState.Settled, open.state.value)
        assertTrue(world.submitted.value.isEmpty())
    }

    @Test
    fun `a draft of another category is not taken for this one`() = runTest {
        val saved = SavedStateHandle()
        val write = pets()
        val first = world.refuse(write, "INTERNAL")
        val second = world.refuse(write.copy(id = CategoryId("other"), content = write.content.copy(name = "Boat")), "INTERNAL")
        form(first, saved).name("Animals")

        assertEquals("Boat", form(second, saved).filled().name)
    }

    @Test
    fun `saved too late it says so, and does not close as if sent`() = runTest {
        var settled = false
        val outbox = object : Outbox by world.outbox {
            override suspend fun refused(id: WriteId) = if (settled) null else world.outbox.refused(id)
        }
        val model = form(world.refuse(pets(), "INTERNAL"), outbox = outbox)

        settled = true
        model.save()

        assertEquals(CategoryFormState.Settled, model.state.value)
        assertFalse(model.done.value)
    }
}
