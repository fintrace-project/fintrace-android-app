package com.github.melancholic.fintrace.composeapp

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.melancholic.fintrace.core.domain.Session
import com.github.melancholic.fintrace.core.domain.SessionState
import com.github.melancholic.fintrace.core.domain.Workspace
import com.github.melancholic.fintrace.core.domain.WorkspaceId
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

// Where the app opens. Another start is another back stack: nothing of the old workspace stays behind.
internal data class Start(
    val graph: Any,
    val workspace: WorkspaceId? = null,
    val user: String? = null,
)

internal class StartViewModel(
    session: Session,
    openWorkspace: () -> Flow<Workspace?>,
    brokenCopy: Flow<Boolean>,
) : ViewModel() {
    // Null while the secure storage or the local copy is still being read. Before a sign-in there is no copy to ask.
    @OptIn(ExperimentalCoroutinesApi::class)
    val start: StateFlow<Start?> = combine(session.state, brokenCopy, ::Pair)
        .flatMapLatest { (state, broken) ->
            when (state) {
                SessionState.Starting -> flowOf(null)

                SessionState.SignedOut -> flowOf(Start(WelcomeRoute()))

                is SessionState.SignedIn -> if (broken) {
                    flowOf(Start(BrokenCopyRoute, user = state.user.id))
                } else {
                    openWorkspace().map { workspace ->
                        val graph: Any = if (workspace == null) WorkspacesRoute else OverviewTab
                        Start(graph, workspace?.id, state.user.id)
                    }
                }
            }
        }.stateIn(viewModelScope, SharingStarted.Eagerly, null)
}
