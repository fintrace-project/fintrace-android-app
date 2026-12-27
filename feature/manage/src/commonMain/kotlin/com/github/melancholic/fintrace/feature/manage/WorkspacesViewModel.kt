package com.github.melancholic.fintrace.feature.manage

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.melancholic.fintrace.core.domain.Ledger
import com.github.melancholic.fintrace.core.domain.Stopped
import com.github.melancholic.fintrace.core.domain.Sync
import com.github.melancholic.fintrace.core.domain.SyncState
import com.github.melancholic.fintrace.core.domain.Workspace
import com.github.melancholic.fintrace.core.domain.WorkspaceId
import com.github.melancholic.fintrace.core.domain.WorkspaceStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlin.time.Duration.Companion.seconds

sealed interface WorkspacesState {
    data object Loading : WorkspacesState

    // Core's list was never fetched: "none" cannot be said.
    data class Unlisted(
        val stage: ListStage
    ) : WorkspacesState

    data object None : WorkspacesState

    data class Listed(
        val live: List<WorkspaceRow>,
        val archived: List<WorkspaceRow>,
    ) : WorkspacesState
}

enum class ListStage { FETCHING, OFFLINE, SIGN_IN_NEEDED, FAILED }

data class WorkspaceRow(
    val workspace: Workspace,
    val note: RowNote? = null,
    val open: Boolean = false,
    val opening: Boolean = false, // tapped, and not yet written
)

// Said of a workspace whose ledger is not here.
enum class RowNote { SYNCING, NOT_ON_PHONE }

// Kept over a rotation, during which nobody listens.
private val LINGER = 5.seconds

class WorkspacesViewModel(
    private val ledger: Ledger,
    private val sync: Sync,
) : ViewModel() {
    private val opening = MutableStateFlow<WorkspaceId?>(null)

    val state: StateFlow<WorkspacesState> = combine(
        ledger.workspaceList(),
        ledger.openWorkspace().map { it?.id }.distinctUntilChanged(),
        sync.state,
        opening,
    ) { list, open, sync, opening ->
        when {
            list == null -> WorkspacesState.Unlisted(stageOf(sync))
            list.isEmpty() -> WorkspacesState.None
            else -> listed(list, open, sync, opening)
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(LINGER.inWholeMilliseconds), WorkspacesState.Loading)

    val syncState: StateFlow<SyncState> = sync.state

    // The write waits its turn behind a pull's: until it is in, the row says so and other taps do nothing.
    fun open(workspace: Workspace, onOpened: () -> Unit = {}) {
        if (opening.value != null) return
        opening.value = workspace.id
        viewModelScope.launch {
            try {
                ledger.open(workspace.id)
                // The pass takes the open one first, and one may be due.
                if (workspace.pulledAt == null) sync.request()
                onOpened()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // The row is released for another try; a copy that cannot be read says so by itself.
            } finally {
                opening.value = null
            }
        }
    }

    fun retry() = sync.request()
}

private fun stageOf(sync: SyncState) = when {
    sync.activity != SyncState.Activity.IDLE -> ListStage.FETCHING

    sync.stopped == Stopped.Offline -> ListStage.OFFLINE

    sync.stopped == Stopped.SignInNeeded -> ListStage.SIGN_IN_NEEDED

    sync.stopped != null -> ListStage.FAILED

    // No pass has run yet.
    else -> ListStage.FETCHING
}

private fun listed(
    list: List<Workspace>,
    open: WorkspaceId?,
    sync: SyncState,
    opening: WorkspaceId?,
): WorkspacesState.Listed {
    val rows = list.map { workspace ->
        val note = when {
            workspace.pulledAt != null || workspace.status == WorkspaceStatus.IMPORTING -> null
            sync.pulled?.pulling == workspace.id -> RowNote.SYNCING
            else -> RowNote.NOT_ON_PHONE
        }
        WorkspaceRow(workspace, note, workspace.id == open, workspace.id == opening)
    }
    val (archived, live) = rows.partition { it.workspace.status == WorkspaceStatus.ARCHIVED }
    return WorkspacesState.Listed(live, archived)
}
