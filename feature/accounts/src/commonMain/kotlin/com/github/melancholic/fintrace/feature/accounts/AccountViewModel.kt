package com.github.melancholic.fintrace.feature.accounts

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.melancholic.fintrace.core.domain.Account
import com.github.melancholic.fintrace.core.domain.AccountId
import com.github.melancholic.fintrace.core.domain.Amount
import com.github.melancholic.fintrace.core.domain.AnchorId
import com.github.melancholic.fintrace.core.domain.Booking
import com.github.melancholic.fintrace.core.domain.FeedItem
import com.github.melancholic.fintrace.core.domain.FeedPage
import com.github.melancholic.fintrace.core.domain.Ledger
import com.github.melancholic.fintrace.core.domain.Money
import com.github.melancholic.fintrace.core.domain.Outbox
import com.github.melancholic.fintrace.core.domain.PhoneClock
import com.github.melancholic.fintrace.core.domain.RecordedBalance
import com.github.melancholic.fintrace.core.domain.Statistics
import com.github.melancholic.fintrace.core.domain.StatisticsFilter
import com.github.melancholic.fintrace.core.domain.Sync
import com.github.melancholic.fintrace.core.domain.WorkspaceId
import com.github.melancholic.fintrace.core.domain.Write
import com.github.melancholic.fintrace.core.domain.bookingOf
import com.github.melancholic.fintrace.core.ui.FeedPaging
import com.github.melancholic.fintrace.core.ui.FeedSpending
import com.github.melancholic.fintrace.core.ui.FirstPull
import com.github.melancholic.fintrace.core.ui.firstPull
import com.github.melancholic.fintrace.core.ui.planned
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate
import kotlin.coroutines.cancellation.CancellationException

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
        val bookable: Set<AnchorId> = emptySet(),
        val opened: OpenBalance? = null,
        val failed: Boolean = false, // the last write did not happen
        val spent: Map<LocalDate, List<Money>> = emptyMap(),
    ) : AccountState {
        // Nothing is recorded, booked or deleted otherwise.
        val writable: Boolean get() = editable && !account.archived
    }
}

// The recorded balance whose sheet is open.
data class OpenBalance(
    val balance: RecordedBalance,
    val previous: RecordedBalance?,
    val said: Amount?, // what the entries said it was
    val newest: Boolean,
    val booking: Booking,
    val opening: Boolean = false, // the one the account was opened with
)

private const val OPENED = "balance"

class AccountViewModel(
    private val id: AccountId,
    private val ledger: Ledger,
    private val outbox: Outbox,
    statistics: Statistics,
    private val sync: Sync,
    clock: PhoneClock,
    private val saved: SavedStateHandle,
    private val writes: CoroutineScope, // outlives the page
) : ViewModel() {
    private val paging = FeedPaging()
    private val spending = FeedSpending(ledger, statistics, sync, clock)
    private val opened = saved.getStateFlow<String?>(OPENED, null)
    private val failed = MutableStateFlow(false)
    private var writing = false
    private var workspaceId: WorkspaceId? = null

    @OptIn(ExperimentalCoroutinesApi::class)
    val state: StateFlow<AccountState> = ledger.openWorkspace()
        .flatMapLatest { workspace ->
            if (workspace == null) {
                flowOf(AccountState.Loading)
            } else if (workspace.pulledAt == null) {
                sync.state.map { AccountState.NeverPulled(firstPull(workspace.status, it)) }
            } else {
                workspaceId = workspace.id
                combine(
                    ledger.accounts(workspace.id),
                    combine(
                        paging.pages { ledger.feed(id, it) }.onEach { spending.show(it.items) },
                        spending.days(workspace, StatisticsFilter(setOf(id))),
                        ::Pair,
                    ),
                    ledger.recordedBalances(id),
                    clock.today,
                    combine(opened, failed, outbox.refused(), ::Triple),
                ) { accounts, (page, spent), recorded, today, (open, failed, refused) ->
                    val account = accounts.find { it.id == id } ?: return@combine AccountState.Gone
                    val (planned, past) = page.items.partition { it.planned }
                    val bookings = if (workspace.writable) {
                        recorded.associate { it.id to bookingOf(account, recorded, it, refused) }
                    } else {
                        emptyMap()
                    }
                    // Or it would come back by itself once the account takes writes again.
                    if (open != null && (!workspace.writable || account.archived)) saved[OPENED] = null
                    val index = recorded.indexOfFirst { it.id.value == open }
                    val sheet = recorded.getOrNull(index)?.let {
                        OpenBalance(
                            balance = it,
                            previous = recorded.getOrNull(index + 1),
                            said = it.difference?.let { gap -> Amount(it.value.tenThousandths - gap.tenThousandths) },
                            newest = index == 0,
                            booking = bookings[it.id] ?: Booking.Never,
                            // A pending one has no difference yet, whatever lies before it.
                            opening = index == recorded.lastIndex && !(
                                it.pending && (
                                    page.hasOlder ||
                                        past.any { item -> item !is RecordedBalance && item.at.epochMicros < it.at.epochMicros }
                                    )
                                ),
                        )
                    }
                    AccountState.Loaded(
                        account,
                        workspace.writable,
                        today,
                        planned,
                        past,
                        page.hasOlder,
                        bookings.filterValues { it is Booking.Open }.keys,
                        sheet.takeIf { workspace.writable && !account.archived },
                        failed,
                        spent,
                    )
                }
            }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(LINGER.inWholeMilliseconds), AccountState.Loading)

    fun retry() = sync.request()

    fun older() = paging.older()

    fun open(balance: AnchorId) {
        failed.value = false
        saved[OPENED] = balance.value
    }

    fun close() {
        failed.value = false
        saved[OPENED] = null
    }

    // Each looks at the ledger again, so that a second tap finds it done.
    fun delete(balance: AnchorId) = write(
        // A delete Core refuses brings the balance back, and its sheet must not come with it.
        written = { if (saved.get<String>(OPENED) == balance.value) saved[OPENED] = null },
    ) {
        ledger.recordedBalances(id).first().find { it.id == balance && it.deletable }
            ?.let { Write.DeleteBalance(it.id, id) }
    }

    fun restore() = write {
        val accounts = ledger.accounts(checkNotNull(workspaceId)).first()
        Write.RestoreAccount(id).takeIf { accounts.any { it.id == id && it.archived } }
    }

    private fun write(written: () -> Unit = {}, build: suspend () -> Write?) {
        if (writing) return
        writing = true
        failed.value = false
        writes.launch {
            try {
                build()?.let {
                    outbox.submit(checkNotNull(workspaceId), it)
                    written()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failed.value = true
            } finally {
                writing = false
            }
        }
    }
}
