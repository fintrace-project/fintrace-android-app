package com.github.melancholic.fintrace.feature.manage

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.melancholic.fintrace.core.domain.Ledger
import com.github.melancholic.fintrace.core.domain.Outbox
import com.github.melancholic.fintrace.core.domain.PhoneClock
import com.github.melancholic.fintrace.core.domain.WorkspaceId
import com.github.melancholic.fintrace.core.domain.WriteId
import kotlinx.coroutines.CancellationException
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
import kotlin.time.Duration.Companion.seconds

// Kept over a rotation, during which nobody listens.
private val LINGER = 5.seconds

@OptIn(ExperimentalCoroutinesApi::class)
class RefusedViewModel(
    private val ledger: Ledger,
    private val outbox: Outbox,
    private val clock: PhoneClock,
    private val writes: CoroutineScope, // outlives the page: leaving it must not drop a write
) : ViewModel() {
    private val failed = MutableStateFlow(false)
    private val busy = mutableSetOf<WriteId>()
    private var opening = false

    // Read again whenever a ledger it names things from changes.
    private val groups = outbox.refused().flatMapLatest { refused ->
        if (refused.isEmpty()) {
            flowOf(emptyList())
        } else {
            val ledgers = refused.map { it.workspace.id }.distinct().map { id ->
                combine(ledger.accounts(id), ledger.categories(id)) { _, _ -> }
            }
            combine(ledgers) {}.map { refusedGroups(refused, ledger, clock) }
        }
    }

    val state: StateFlow<RefusedState> = combine(groups, clock.today, failed) { groups, today, failed ->
        if (groups.isEmpty()) RefusedState.Empty else RefusedState.Listed(groups, today, failed)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(LINGER.inWholeMilliseconds), RefusedState.Loading)

    fun resend(id: WriteId) = once(id) { outbox.resend(id) }

    fun discard(id: WriteId) = once(id) { outbox.discard(id) }

    // A second tap does nothing while the first is under way.
    private fun once(id: WriteId, action: suspend () -> Unit) {
        if (!busy.add(id)) return
        failed.value = false
        writes.launch {
            try {
                action()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                failed.value = true
            } finally {
                busy.remove(id)
            }
        }
    }

    // A form works in its write's workspace. Opening another replaces every page, so [switching] is told first
    // what to show after it, and null if the workspace did not open.
    fun edit(
        edit: RefusedEdit,
        workspace: WorkspaceId,
        open: (RefusedEdit) -> Unit,
        switching: (WorkspaceId, RefusedEdit?) -> Unit,
    ) {
        if (opening) return
        opening = true
        viewModelScope.launch {
            try {
                if (ledger.openWorkspace().first()?.id == workspace) {
                    open(edit)
                    opening = false
                } else {
                    switching(workspace, edit)
                    switchTo(workspace, switching)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                failed.value = true
                opening = false
            }
        }
    }

    // In the writes' scope: the switch clears this model, and leaving the page must not cut it short.
    private fun switchTo(workspace: WorkspaceId, switching: (WorkspaceId, RefusedEdit?) -> Unit) {
        writes.launch {
            var opened = false
            try {
                ledger.open(workspace)
                opened = true
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                failed.value = true
            } finally {
                if (!opened) switching(workspace, null)
                opening = false
            }
        }
    }
}
