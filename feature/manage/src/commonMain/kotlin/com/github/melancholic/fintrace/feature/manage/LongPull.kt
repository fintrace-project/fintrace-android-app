package com.github.melancholic.fintrace.feature.manage

import com.github.melancholic.fintrace.core.domain.Sync
import com.github.melancholic.fintrace.core.domain.SyncState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transformLatest
import kotlin.time.Duration.Companion.seconds

// A shorter pull would only flicker.
private val SHOWN_AFTER = 1.seconds

// How far a pull is, once it has lasted: null before that and outside one.
@OptIn(ExperimentalCoroutinesApi::class)
internal fun Flow<SyncState>.longPull(): Flow<SyncState.Progress?> {
    val lasted = map { it.activity == SyncState.Activity.PULLING }.distinctUntilChanged().transformLatest { pulling ->
        emit(false)
        if (pulling) {
            delay(SHOWN_AFTER)
            emit(true)
        }
    }
    return combine(this, lasted) { state, long -> state.pulled.takeIf { long } }.distinctUntilChanged()
}

// One for the app: the second is not counted again for another page or workspace.
class SyncProgress(
    sync: Sync,
    scope: CoroutineScope,
) {
    val shown: StateFlow<SyncState.Progress?> = sync.state.longPull().stateIn(scope, SharingStarted.Eagerly, null)
}
