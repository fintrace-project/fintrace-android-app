package com.github.melancholic.fintrace.feature.manage

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.melancholic.fintrace.core.domain.Category
import com.github.melancholic.fintrace.core.domain.CategoryContent
import com.github.melancholic.fintrace.core.domain.CategoryId
import com.github.melancholic.fintrace.core.domain.CategoryTree
import com.github.melancholic.fintrace.core.domain.Kind
import com.github.melancholic.fintrace.core.domain.Ledger
import com.github.melancholic.fintrace.core.domain.NameProblem
import com.github.melancholic.fintrace.core.domain.Outbox
import com.github.melancholic.fintrace.core.domain.RefusalReason
import com.github.melancholic.fintrace.core.domain.Workspace
import com.github.melancholic.fintrace.core.domain.WorkspaceId
import com.github.melancholic.fintrace.core.domain.Write
import com.github.melancholic.fintrace.core.domain.WriteId
import com.github.melancholic.fintrace.core.domain.contextOf
import com.github.melancholic.fintrace.core.domain.formWorkspace
import com.github.melancholic.fintrace.core.domain.nameProblem
import com.github.melancholic.fintrace.core.domain.newId
import com.github.melancholic.fintrace.core.domain.refusalReason
import com.github.melancholic.fintrace.core.domain.stillRefused
import com.github.melancholic.fintrace.core.domain.subjectId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlin.coroutines.cancellation.CancellationException

// [id] is of the category to edit; a new one starts inside [parentId]. [refused] is a write to correct.
data class CategoryRequest(
    val id: String? = null,
    val parentId: String? = null,
    val refused: Long? = null,
)

sealed interface CategoryFormState {
    data object Loading : CategoryFormState

    // Refused or gone since its row was drawn.
    data object Gone : CategoryFormState

    // Sent or discarded since it was listed as refused.
    data object Settled : CategoryFormState

    sealed interface Closed : CategoryFormState {
        data object Workspace : Closed

        data class Archived(
            val name: String
        ) : Closed
    }

    data class Form(
        val id: String,
        val editing: Boolean,
        val name: String, // as typed
        val icon: String?,
        val parent: Category, // the root: the top level
        val targets: List<CategoryRow>, // where it may go, below the top level
        val top: CategoryId,
        val subcategories: List<Category>,
        val descendants: List<Category>, // what an archive takes with it
        val savedName: String, // what the category is called until this form is saved
        val closesImport: Boolean,
        val problem: NameProblem?,
        val failed: Boolean = false,
        val parentUnusable: Boolean = false, // archived or moved since it was picked: another has to be
        val reason: RefusalReason? = null, // of the refused write being corrected
        val unchosen: Boolean = false, // the refused write's parent cannot be used: none is picked
    ) : CategoryFormState
}

class CategoryFormViewModel(
    private val request: CategoryRequest,
    private val ledger: Ledger,
    private val outbox: Outbox,
    private val saved: SavedStateHandle,
    private val writes: CoroutineScope, // outlives the page: leaving it must not drop a write
) : ViewModel() {
    private val mutableState = MutableStateFlow<CategoryFormState>(CategoryFormState.Loading)
    val state: StateFlow<CategoryFormState> = mutableState

    // Set once: the page is left.
    private val mutableDone = MutableStateFlow(false)
    val done: StateFlow<Boolean> = mutableDone

    private val draft = MutableStateFlow<CategoryDraft?>(null)
    private var original: CategoryDraft? = null
    private var writing = false
    private val failed = MutableStateFlow(false)

    // Save was pressed: an empty name is now said to be one.
    private val tried = MutableStateFlow(false)

    // Of the form, not the one open when the write happens.
    private var workspaceId: WorkspaceId? = null

    private var editing = request.id != null
    private val writeId = request.refused?.let(::WriteId)
    private var reason: RefusalReason? = null
    private var kind: Kind? = null // of a refused write, whose parent may be gone
    private val prefix = if (writeId == null) CategoryDraft.DRAFT else CategoryDraft.CORRECT

    init {
        viewModelScope.launch { fill() }
    }

    private suspend fun fill() {
        val refused = writeId?.let { outbox.refused(it) }
        val create = refused?.write as? Write.CreateCategory
        val revise = refused?.write as? Write.ReviseCategory
        if (writeId != null && create == null && revise == null) {
            mutableState.value = CategoryFormState.Settled
            return
        }
        if (writeId != null) editing = revise != null
        val workspace = ledger.formWorkspace(refused).first()
        workspaceId = workspace.id
        val tree = ledger.categories(workspace.id).first()
        // Another write's draft is not this form's.
        val restored = CategoryDraft.restore(saved, prefix)?.takeIf { writeId == null || it.id == refused?.write?.subjectId }
        // Saved just before the app was killed.
        if (restored != null && !editing && tree[CategoryId(restored.id)] != null) {
            mutableDone.value = true
            return
        }
        if (refused != null) {
            reason = refusalReason(refused.write, refused.refusal, ledger.contextOf(refused))
            kind = create?.kind ?: revise?.let { tree[it.id]?.kind }
        }
        val filled = restored ?: when {
            create != null -> correction(create.id, create.content)
            revise != null -> correction(revise.id, revise.content).takeIf { tree[revise.id] != null }
            else -> newDraft(tree)
        }
        if (filled == null) {
            mutableState.value = CategoryFormState.Gone
            return
        }
        original = if (editing) CategoryDraft.restore(saved, CategoryDraft.ORIGINAL)?.takeIf { it.id == filled.id } ?: filled else null
        original?.save(saved, CategoryDraft.ORIGINAL)
        filled.save(saved, prefix)
        draft.value = filled
        val form = combine(
            ledger.formWorkspace(refused),
            ledger.categories(workspace.id),
            draft.filterNotNull(),
            tried,
            failed,
            ::stateOf,
        )
        combine(form, outbox.stillRefused(writeId)) { state, listed -> if (listed) state else CategoryFormState.Settled }
            .collect { if (!writing) mutableState.value = it }
    }

    private fun correction(id: CategoryId, content: CategoryContent) =
        CategoryDraft(id.value, content.parentId.value, content.name, content.icon)

    private fun newDraft(tree: CategoryTree): CategoryDraft? {
        if (!editing) {
            val parent = request.parentId?.let { tree[CategoryId(it)] } ?: return null
            return CategoryDraft(newId(), parent.id.value)
        }
        val category = tree[CategoryId(checkNotNull(request.id))]?.takeIf { it.system == null } ?: return null
        return CategoryDraft(category.id.value, category.parentId?.value ?: return null, category.name, category.icon)
    }

    private fun stateOf(
        workspace: Workspace,
        tree: CategoryTree,
        draft: CategoryDraft,
        tried: Boolean,
        failed: Boolean,
    ): CategoryFormState {
        if (!workspace.writable) return CategoryFormState.Closed.Workspace
        val id = CategoryId(draft.id)
        val category = tree[id]
        if (editing && category == null) return CategoryFormState.Gone
        if (category?.archived == true) return CategoryFormState.Closed.Archived(category.name)
        val picked = tree[CategoryId(draft.parent)]
        val kind = this.kind ?: picked?.kind ?: return CategoryFormState.Gone
        if (picked == null && writeId == null) return CategoryFormState.Gone
        val rows = tree.rows(kind)
        val targets = if (editing) {
            val allowed = tree.moveTargets(id).mapTo(mutableSetOf()) { it.id }
            rows.filter { it.category.id in allowed }
        } else {
            rows
        }
        val problem = nameProblem(draft.name.trim())
        val top = tree.root(kind).id
        val usable = picked != null && picked.kind == kind && !picked.archived &&
            (picked.id == top || targets.any { it.category.id == picked.id })
        // A correction leaves what cannot be used unchosen; an ordinary form names it.
        val unchosen = !usable && writeId != null
        val parent = if (unchosen) tree.root(kind) else checkNotNull(picked)
        return CategoryFormState.Form(
            id = draft.id,
            editing = editing,
            name = draft.name,
            icon = draft.icon,
            parent = parent,
            targets = targets,
            top = top,
            subcategories = if (editing) tree.children(id).sortedWith(BY_NAME) else emptyList(),
            descendants = if (editing) {
                rows.map {
                    it.category
                }.filter { it.id != id && tree.path(it.id).any { p -> p.id == id } }
            } else {
                emptyList()
            },
            savedName = category?.name.orEmpty(),
            closesImport = !editing && writeId == null && workspace.firstWriteClosesImport,
            problem = problem.takeIf { tried || it != NameProblem.REQUIRED },
            failed = failed,
            parentUnusable = !usable,
            reason = reason,
            unchosen = unchosen,
        )
    }

    fun name(text: String) = change { it.copy(name = text) }

    fun icon(name: String?) = change { it.copy(icon = name) }

    fun inside(parent: CategoryId) = change { it.copy(parent = parent.value) }

    private fun change(edit: (CategoryDraft) -> CategoryDraft) {
        val next = edit(draft.value ?: return)
        next.save(saved, prefix)
        draft.value = next
    }

    fun save() {
        val draft = draft.value ?: return
        val form = state.value as? CategoryFormState.Form ?: return
        val name = draft.name.trim()
        if (nameProblem(name) != null) {
            tried.value = true
            return
        }
        val id = CategoryId(draft.id)
        if (form.parentUnusable) return
        val content = CategoryContent(CategoryId(draft.parent), name, draft.icon)
        once {
            val before = original
            if (writeId != null) {
                val write = if (before == null) {
                    Write.CreateCategory(id, form.parent.kind, content)
                } else {
                    Write.ReviseCategory(id, content)
                }
                // Sent or discarded meanwhile: sending it again would make it twice.
                if (outbox.refused(writeId) == null) {
                    writing = false
                    mutableState.value = CategoryFormState.Settled
                    return@once
                }
                outbox.correct(writeId, write)
            } else if (before == null) {
                submit(Write.CreateCategory(id, form.parent.kind, content))
            } else if (content != CategoryContent(CategoryId(before.parent), before.name, before.icon) && isLive(id)) {
                submit(Write.ReviseCategory(id, content))
            }
            mutableDone.value = true
        }
    }

    fun archive() {
        val id = CategoryId(draft.value?.id ?: return)
        if (!editing || writeId != null) return
        once {
            // Gone or archived already: there is nothing to do.
            if (isLive(id)) submit(Write.ArchiveCategory(id))
            mutableDone.value = true
        }
    }

    private suspend fun isLive(id: CategoryId) = ledger.categories(checkNotNull(workspaceId)).first()[id]?.archived == false

    // A second tap, before the page is left, writes nothing; after a failure it tries again.
    private fun once(action: suspend () -> Unit) {
        if (writing) return
        writing = true
        failed.value = false
        writes.launch {
            try {
                action()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                writing = false
                failed.value = true
            }
        }
    }

    private suspend fun submit(write: Write) = outbox.submit(checkNotNull(workspaceId), write)
}
