package com.github.melancholic.fintrace.core.fakes

import com.github.melancholic.fintrace.core.domain.CreationState
import com.github.melancholic.fintrace.core.domain.DraftCategory
import com.github.melancholic.fintrace.core.domain.Refusal
import com.github.melancholic.fintrace.core.domain.WorkspaceCreation
import com.github.melancholic.fintrace.core.domain.WorkspaceDraft
import com.github.melancholic.fintrace.core.domain.WorkspaceId
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

// Ends at once; a retry succeeds, except where Core refused the workspace itself.
internal class FakeCreation(
    private val end: CreationEnd,
    private val drafts: MutableStateFlow<List<WorkspaceDraft>>,
    private val add: (name: String, currency: String) -> WorkspaceId,
    private val activate: (WorkspaceId) -> Unit,
) : WorkspaceCreation {
    override val state = MutableStateFlow<CreationState>(CreationState.Idle)

    override fun create(draft: WorkspaceDraft) {
        drafts.update { it + draft }
        state.value = when (end) {
            CreationEnd.DONE -> done(draft, workspace = null)
            CreationEnd.REFUSED -> CreationState.Failed(null, draft.categoryNames + draft.accountNames, refusal())
            CreationEnd.NO_ANSWER -> CreationState.Failed(null, draft.categoryNames + draft.accountNames, refusal = null)
            CreationEnd.PARTIAL -> partial(draft)
        }
    }

    override fun retry() {
        val failed = state.value as? CreationState.Failed ?: return
        if (end != CreationEnd.REFUSED) state.value = done(drafts.value.last(), failed.workspace)
    }

    override fun dismiss() {
        state.value = CreationState.Idle
    }

    // The accounts are what is left out, or the tree when there are none; an empty draft has nothing to leave out.
    private fun partial(draft: WorkspaceDraft): CreationState {
        val unsent = draft.accountNames.ifEmpty { draft.categoryNames }
        if (unsent.isEmpty()) return done(draft, workspace = null)
        val workspace = add(draft.name, draft.defaultCurrency)
        if (draft.accounts.isNotEmpty() && draft.categoryNames.isNotEmpty()) activate(workspace)
        return CreationState.Failed(workspace, unsent, refusal())
    }

    private fun done(draft: WorkspaceDraft, workspace: WorkspaceId?): CreationState.Done {
        val id = workspace ?: add(draft.name, draft.defaultCurrency)
        if (draft.accounts.isNotEmpty() || draft.categoryNames.isNotEmpty()) activate(id)
        return CreationState.Done(id)
    }

    private fun refusal() = Refusal("VALIDATION_FAILED", setOf("name"), traceId = "trace-creation")
}

private val WorkspaceDraft.accountNames get() = accounts.map { it.name }

private val WorkspaceDraft.categoryNames get() = namesOf(expense + income)

private fun namesOf(tree: List<DraftCategory>): List<String> = tree.flatMap { listOf(it.name) + namesOf(it.children) }
