package com.github.melancholic.fintrace.feature.accounts

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.melancholic.fintrace.core.domain.Account
import com.github.melancholic.fintrace.core.domain.Ledger
import com.github.melancholic.fintrace.core.domain.Sync
import com.github.melancholic.fintrace.core.ui.FirstPull
import com.github.melancholic.fintrace.core.ui.firstPull
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlin.time.Duration.Companion.seconds

sealed interface AccountsState {
    data object Loading : AccountsState

    data class NeverPulled(
        val stage: FirstPull
    ) : AccountsState

    data class Loaded(
        val live: List<Account>,
        val archived: List<Account>,
        val writable: Boolean,
    ) : AccountsState
}

// Kept over a rotation, during which nobody listens.
internal val LINGER = 5.seconds

class AccountsViewModel(
    ledger: Ledger,
    private val sync: Sync,
) : ViewModel() {
    @OptIn(ExperimentalCoroutinesApi::class)
    val state: StateFlow<AccountsState> = ledger.openWorkspace()
        .flatMapLatest { workspace ->
            if (workspace == null) {
                flowOf(AccountsState.Loading)
            } else if (workspace.pulledAt == null) {
                sync.state.map { AccountsState.NeverPulled(firstPull(workspace.status, it)) }
            } else {
                ledger.accounts(workspace.id).map { loaded(it, workspace.writable) }
            }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(LINGER.inWholeMilliseconds), AccountsState.Loading)

    fun retry() = sync.request()
}

private fun loaded(accounts: List<Account>, writable: Boolean): AccountsState {
    val (archived, live) = accounts.partition { it.archived }
    return AccountsState.Loaded(live, archived, writable)
}
