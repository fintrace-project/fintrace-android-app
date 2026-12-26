package com.github.melancholic.fintrace.composeapp

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.melancholic.fintrace.core.domain.Ledger
import com.github.melancholic.fintrace.core.domain.Sync
import com.github.melancholic.fintrace.core.domain.SyncState
import com.github.melancholic.fintrace.core.domain.Workspace
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn

// What the bars around the tabs show.
internal class ShellViewModel(
    ledger: Ledger,
    sync: Sync
) : ViewModel() {
    val workspace: StateFlow<Workspace?> = ledger.openWorkspace().stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val sync: StateFlow<SyncState> = sync.state
}
