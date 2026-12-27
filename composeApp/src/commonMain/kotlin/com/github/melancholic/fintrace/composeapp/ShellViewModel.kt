package com.github.melancholic.fintrace.composeapp

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.melancholic.fintrace.core.domain.Account
import com.github.melancholic.fintrace.core.domain.Ledger
import com.github.melancholic.fintrace.core.domain.Sync
import com.github.melancholic.fintrace.core.domain.SyncState
import com.github.melancholic.fintrace.core.domain.Workspace
import com.github.melancholic.fintrace.feature.manage.SyncProgress
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

// What the + of the bar adds.
internal enum class AddTarget { ENTRY, ACCOUNT }

// Null: there is no +. An entry needs an account to be on, so without one the + leads to adding it.
internal fun addTarget(workspace: Workspace?, accounts: List<Account>): AddTarget? = when {
    workspace == null || !workspace.writable || workspace.pulledAt == null -> null
    accounts.all { it.archived } -> AddTarget.ACCOUNT
    else -> AddTarget.ENTRY
}

// What the bars around the tabs show.
internal class ShellViewModel(
    ledger: Ledger,
    sync: Sync,
    progress: SyncProgress,
) : ViewModel() {
    val workspace: StateFlow<Workspace?> = ledger.openWorkspace().stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val sync: StateFlow<SyncState> = sync.state
    val progress: StateFlow<SyncState.Progress?> = progress.shown

    @OptIn(ExperimentalCoroutinesApi::class)
    val add: StateFlow<AddTarget?> = ledger.openWorkspace()
        .flatMapLatest { open ->
            if (open == null) flowOf(null) else ledger.accounts(open.id).map { addTarget(open, it) }
        }.stateIn(viewModelScope, SharingStarted.Eagerly, null)
}
