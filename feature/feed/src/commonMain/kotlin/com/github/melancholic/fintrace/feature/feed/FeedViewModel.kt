package com.github.melancholic.fintrace.feature.feed

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.melancholic.fintrace.core.domain.FeedItem
import com.github.melancholic.fintrace.core.domain.Ledger
import com.github.melancholic.fintrace.core.domain.PhoneClock
import com.github.melancholic.fintrace.core.domain.Sync
import com.github.melancholic.fintrace.core.ui.FeedPaging
import com.github.melancholic.fintrace.core.ui.FirstPull
import com.github.melancholic.fintrace.core.ui.firstPull
import com.github.melancholic.fintrace.core.ui.planned
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.datetime.LocalDate
import kotlin.time.Duration.Companion.seconds

private val LINGER = 5.seconds

sealed interface FeedState {
    data object Loading : FeedState

    data class NeverPulled(
        val stage: FirstPull
    ) : FeedState

    data class Loaded(
        val editable: Boolean,
        val today: LocalDate,
        val planned: List<FeedItem>,
        val past: List<FeedItem>,
        val hasOlder: Boolean,
    ) : FeedState
}

class FeedViewModel(
    ledger: Ledger,
    private val sync: Sync,
    clock: PhoneClock,
) : ViewModel() {
    private val paging = FeedPaging()

    @OptIn(ExperimentalCoroutinesApi::class)
    val state: StateFlow<FeedState> = ledger.openWorkspace()
        .flatMapLatest { workspace ->
            if (workspace == null) {
                flowOf(FeedState.Loading)
            } else if (workspace.pulledAt == null) {
                sync.state.map { FeedState.NeverPulled(firstPull(workspace.status, it)) }
            } else {
                combine(paging.pages { ledger.feed(workspace.id, it) }, clock.today) { page, today ->
                    val (planned, past) = page.items.partition { it.planned }
                    FeedState.Loaded(workspace.writable, today, planned, past, page.hasOlder)
                }
            }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(LINGER.inWholeMilliseconds), FeedState.Loading)

    fun older() = paging.older()

    fun retry() = sync.request()
}
