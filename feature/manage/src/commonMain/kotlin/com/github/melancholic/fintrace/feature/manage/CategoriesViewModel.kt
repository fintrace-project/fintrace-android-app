package com.github.melancholic.fintrace.feature.manage

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.melancholic.fintrace.core.domain.Category
import com.github.melancholic.fintrace.core.domain.CategoryId
import com.github.melancholic.fintrace.core.domain.CategoryTree
import com.github.melancholic.fintrace.core.domain.Kind
import com.github.melancholic.fintrace.core.domain.Ledger
import com.github.melancholic.fintrace.core.domain.Outbox
import com.github.melancholic.fintrace.core.domain.Sync
import com.github.melancholic.fintrace.core.domain.Workspace
import com.github.melancholic.fintrace.core.domain.WorkspaceId
import com.github.melancholic.fintrace.core.domain.Write
import com.github.melancholic.fintrace.core.ui.FirstPull
import com.github.melancholic.fintrace.core.ui.firstPull
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Duration.Companion.seconds

private const val KIND = "kind"
private const val OPEN = "archivedOpen"

data class ArchivedCategory(
    val category: Category,
    val inside: Int, // archived below it, which a restore leaves as they are
)

sealed interface CategoriesState {
    data object Loading : CategoriesState

    data class NeverPulled(
        val stage: FirstPull
    ) : CategoriesState

    data class Loaded(
        val kind: Kind,
        val root: CategoryId,
        val rows: List<CategoryRow>,
        val others: Category,
        val archivedCount: Int,
        val restorable: List<ArchivedCategory>,
        val archivedOpen: Boolean,
        val writable: Boolean,
        val failed: Boolean = false,
    ) : CategoriesState
}

class CategoriesViewModel(
    private val ledger: Ledger,
    private val outbox: Outbox,
    private val sync: Sync,
    private val saved: SavedStateHandle,
    private val writes: CoroutineScope,
) : ViewModel() {
    private val failed = MutableStateFlow(false)
    private val restoring = mutableSetOf<CategoryId>()
    private var workspaceId: WorkspaceId? = null

    @OptIn(ExperimentalCoroutinesApi::class)
    val state: StateFlow<CategoriesState> = ledger.openWorkspace()
        .flatMapLatest { workspace ->
            workspaceId = workspace?.id
            if (workspace == null) {
                flowOf(CategoriesState.Loading)
            } else if (workspace.pulledAt == null) {
                sync.state.map { CategoriesState.NeverPulled(firstPull(workspace.status, it)) }
            } else {
                combine(
                    ledger.categories(workspace.id),
                    saved.getStateFlow(KIND, Kind.EXPENSE.name),
                    saved.getStateFlow(OPEN, false),
                    failed,
                ) { tree, kind, open, failed ->
                    // An emptied copy, as at a sign-out, has not even the system categories.
                    if (tree.all.isEmpty()) CategoriesState.Loading else loaded(workspace, tree, Kind.valueOf(kind), open, failed)
                }
            }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5.seconds.inWholeMilliseconds), CategoriesState.Loading)

    fun kind(kind: Kind) {
        saved[KIND] = kind.name
    }

    fun toggleArchived() {
        saved[OPEN] = !(saved.get<Boolean>(OPEN) ?: false)
    }

    fun retry() = sync.request()

    fun restore(id: CategoryId) {
        val workspace = workspaceId ?: return
        if (!restoring.add(id)) return
        failed.value = false
        writes.launch {
            try {
                // Restored already, by a tap before the row left.
                if (ledger.categories(workspace).first()[id]?.archived == true) {
                    outbox.submit(workspace, Write.RestoreCategory(id))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failed.value = true
            } finally {
                restoring -= id
            }
        }
    }

    private fun loaded(
        workspace: Workspace,
        tree: CategoryTree,
        kind: Kind,
        open: Boolean,
        failed: Boolean,
    ): CategoriesState {
        val archived = tree.all.filter { it.kind == kind && it.archived }
        fun below(id: CategoryId) = archived.count { other -> other.id != id && tree.path(other.id).any { it.id == id } }
        return CategoriesState.Loaded(
            kind = kind,
            root = tree.root(kind).id,
            rows = tree.rows(kind),
            others = tree.others(kind),
            archivedCount = archived.size,
            restorable = tree.restorable(kind).sortedWith(BY_NAME).map { ArchivedCategory(it, below(it.id)) },
            archivedOpen = open,
            writable = workspace.writable,
            failed = failed,
        )
    }
}
