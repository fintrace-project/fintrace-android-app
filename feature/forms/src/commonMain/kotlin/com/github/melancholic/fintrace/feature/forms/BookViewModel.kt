package com.github.melancholic.fintrace.feature.forms

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.melancholic.fintrace.core.domain.AccountId
import com.github.melancholic.fintrace.core.domain.AnchorId
import com.github.melancholic.fintrace.core.domain.Booking
import com.github.melancholic.fintrace.core.domain.Category
import com.github.melancholic.fintrace.core.domain.CategoryId
import com.github.melancholic.fintrace.core.domain.CategoryTree
import com.github.melancholic.fintrace.core.domain.Ledger
import com.github.melancholic.fintrace.core.domain.OccurredAt
import com.github.melancholic.fintrace.core.domain.OperationContent
import com.github.melancholic.fintrace.core.domain.OperationId
import com.github.melancholic.fintrace.core.domain.Outbox
import com.github.melancholic.fintrace.core.domain.PhoneClock
import com.github.melancholic.fintrace.core.domain.WorkspaceId
import com.github.melancholic.fintrace.core.domain.Write
import com.github.melancholic.fintrace.core.domain.bookingOf
import com.github.melancholic.fintrace.core.domain.newId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate
import kotlin.coroutines.cancellation.CancellationException

private const val ID = "book.id"
private const val CATEGORY = "book.category"
private const val COMMENT = "book.comment"

data class BookRequest(
    val accountId: AccountId,
    val balanceId: AnchorId
)

sealed interface BookState {
    data object Loading : BookState

    // Gone, already explained, or not to be written here.
    data object Closed : BookState

    data object Stale : BookState

    // The same entry waits among the refused changes.
    data object Refused : BookState

    data class Form(
        val booking: Booking.Open,
        val account: String,
        val currency: String,
        val balanceAt: OccurredAt,
        val today: LocalDate,
        val categories: CategoryTree,
        val category: Category,
        val tiles: List<Category>,
        val comment: String,
        val failed: Boolean = false,
    ) : BookState
}

// The difference of a recorded balance as an operation: only where it went is asked.
class BookViewModel(
    private val request: BookRequest,
    private val ledger: Ledger,
    private val outbox: Outbox,
    private val clock: PhoneClock,
    private val saved: SavedStateHandle,
    private val writes: CoroutineScope, // outlives the sheet
) : ViewModel() {
    private val mutableDone = MutableStateFlow(false)
    val done: StateFlow<Boolean> = mutableDone

    private val category = saved.getStateFlow<String?>(CATEGORY, null)
    private val comment = saved.getStateFlow(COMMENT, "")
    private val failed = MutableStateFlow(false)
    private var writing = false
    private var workspaceId: WorkspaceId? = null

    // Read only while the sheet is there: the model itself outlives it.
    val state: StateFlow<BookState> = flow { emitAll(states()) }
        // The queued write must not read as stale on the way out.
        .filter { !writing }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(), BookState.Loading)

    private suspend fun states(): Flow<BookState> {
        val workspace = ledger.openWorkspace().filterNotNull().first()
        workspaceId = workspace.id
        // Saved just before the app was killed.
        val id = saved.get<String>(ID)
        if (id != null && ledger.operation(OperationId(id)) != null) {
            mutableDone.value = true
            return emptyFlow()
        }
        if (id == null) saved[ID] = newId()
        val figures = combine(
            ledger.accounts(workspace.id),
            ledger.recordedBalances(request.accountId),
            outbox.refused(),
        ) { accounts, balances, refused ->
            val account = accounts.find { it.id == request.accountId }
            val balance = balances.find { it.id == request.balanceId }
            if (account == null || balance == null) {
                null
            } else {
                Triple(account, balance, bookingOf(account, balances, balance, refused))
            }
        }
        return combine(
            ledger.openWorkspace().filterNotNull(),
            figures,
            ledger.categories(workspace.id),
            combine(category, comment) { category, comment -> category to comment },
            combine(failed, clock.today) { failed, today -> failed to today },
        ) { open, found, categories, (chosen, comment), (failed, today) ->
            val (account, balance, booking) = found ?: return@combine BookState.Closed
            when {
                // An emptied copy, as at a sign-out, has not even the system categories.
                !open.writable || booking == Booking.Never || categories.all.isEmpty() -> BookState.Closed

                booking == Booking.Refused -> BookState.Refused

                booking !is Booking.Open -> BookState.Stale

                else -> {
                    val picked = chosen?.let { categories[CategoryId(it)] }
                        ?.takeIf { it.kind == booking.kind && !it.archived && it.parentId != null }
                        ?: categories.others(booking.kind)
                    BookState.Form(
                        booking,
                        account.name,
                        account.currency,
                        balance.at,
                        today,
                        categories,
                        picked,
                        recentTiles(categories, booking.kind, picked),
                        comment,
                        failed,
                    )
                }
            }
        }
    }

    fun category(id: CategoryId) {
        saved[CATEGORY] = id.value
    }

    fun comment(text: String) {
        saved[COMMENT] = text
    }

    fun book() {
        val form = state.value as? BookState.Form ?: return
        if (writing) return
        writing = true
        failed.value = false
        val content = OperationContent(
            request.accountId,
            form.category.id,
            form.booking.kind,
            form.booking.amount,
            form.booking.at,
            comment.value.trim().ifEmpty { null },
        )
        val id = OperationId(checkNotNull(saved.get<String>(ID)))
        writes.launch {
            try {
                outbox.submit(checkNotNull(workspaceId), Write.CreateOperation(id, content))
                mutableDone.value = true
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                writing = false
                failed.value = true
            }
        }
    }
}
