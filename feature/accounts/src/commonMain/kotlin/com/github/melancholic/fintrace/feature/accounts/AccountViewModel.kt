package com.github.melancholic.fintrace.feature.accounts

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.melancholic.fintrace.core.domain.Account
import com.github.melancholic.fintrace.core.domain.AccountId
import com.github.melancholic.fintrace.core.domain.FeedItem
import com.github.melancholic.fintrace.core.domain.FeedPage
import com.github.melancholic.fintrace.core.domain.Ledger
import com.github.melancholic.fintrace.core.domain.PhoneClock
import com.github.melancholic.fintrace.core.domain.Sync
import com.github.melancholic.fintrace.core.ui.FirstPull
import com.github.melancholic.fintrace.core.ui.firstPull
import com.github.melancholic.fintrace.core.ui.planned
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.stateIn
import kotlinx.datetime.LocalDate

internal const val PAGE = 50

sealed interface AccountState {
    data object Loading : AccountState

    data class NeverPulled(
        val stage: FirstPull
    ) : AccountState

    // Discarded, or gone with a pull.
    data object Gone : AccountState

    data class Loaded(
        val account: Account,
        val editable: Boolean, // the workspace's; an archived account takes no balance either way
        val today: LocalDate,
        val planned: List<FeedItem>,
        val past: List<FeedItem>,
        val hasOlder: Boolean,
    ) : AccountState
}

class AccountViewModel(
    private val id: AccountId,
    private val ledger: Ledger,
    private val sync: Sync,
    clock: PhoneClock,
) : ViewModel() {
    private val limit = MutableStateFlow(PAGE)
    private var shown = PAGE

    @OptIn(ExperimentalCoroutinesApi::class)
    val state: StateFlow<AccountState> = ledger.openWorkspace()
        .flatMapLatest { workspace ->
            if (workspace == null) {
                flowOf(AccountState.Loading)
            } else if (workspace.pulledAt == null) {
                sync.state.map { AccountState.NeverPulled(firstPull(workspace.status, it)) }
            } else {
                combine(ledger.accounts(workspace.id), feed(), clock.today) { accounts, page, today ->
                    val account = accounts.find { it.id == id } ?: return@combine AccountState.Gone
                    val (planned, past) = page.items.partition { it.planned }
                    AccountState.Loaded(account, workspace.writable, today, planned, past, page.hasOlder)
                }
            }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(LINGER.inWholeMilliseconds), AccountState.Loading)

    fun retry() = sync.request()

    fun older() {
        // Once per page shown, however often the end of the list comes into view.
        if (limit.value <= shown) limit.value = shown + PAGE
    }

    // The feed starts with what is planned: a longer one is asked for until it reaches past today.
    @OptIn(ExperimentalCoroutinesApi::class)
    private fun feed(): Flow<FeedPage> = limit.flatMapLatest { wanted ->
        ledger.feed(id, wanted).mapNotNull { page ->
            if (page.hasOlder && page.items.all { it.planned }) {
                limit.value = wanted * 2
                null
            } else {
                shown = wanted
                page
            }
        }
    }
}
