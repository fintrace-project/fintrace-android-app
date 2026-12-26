package com.github.melancholic.fintrace.feature.accounts

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.melancholic.fintrace.core.domain.Account
import com.github.melancholic.fintrace.core.domain.Ledger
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

    data class Loaded(
        val live: List<Account>,
        val archived: List<Account>
    ) : AccountsState
}

// Kept over a rotation, during which nobody listens.
private val LINGER = 5.seconds

class AccountsViewModel(
    ledger: Ledger
) : ViewModel() {
    @OptIn(ExperimentalCoroutinesApi::class)
    val state: StateFlow<AccountsState> = ledger.openWorkspace()
        .flatMapLatest { workspace ->
            if (workspace?.pulledAt == null) flowOf(AccountsState.Loading) else ledger.accounts(workspace.id).map(::loaded)
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(LINGER.inWholeMilliseconds), AccountsState.Loading)
}

private fun loaded(accounts: List<Account>): AccountsState {
    val (archived, live) = accounts.partition { it.archived }
    return AccountsState.Loaded(live, archived)
}
