package com.github.melancholic.fintrace.feature.accounts

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.melancholic.fintrace.core.domain.Account
import com.github.melancholic.fintrace.core.domain.AccountId
import com.github.melancholic.fintrace.core.domain.AmountText
import com.github.melancholic.fintrace.core.domain.InitialBalance
import com.github.melancholic.fintrace.core.domain.Ledger
import com.github.melancholic.fintrace.core.domain.NameProblem
import com.github.melancholic.fintrace.core.domain.OccurredAt
import com.github.melancholic.fintrace.core.domain.Outbox
import com.github.melancholic.fintrace.core.domain.PhoneClock
import com.github.melancholic.fintrace.core.domain.Workspace
import com.github.melancholic.fintrace.core.domain.WorkspaceId
import com.github.melancholic.fintrace.core.domain.Write
import com.github.melancholic.fintrace.core.domain.nameProblem
import com.github.melancholic.fintrace.core.domain.newId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlin.coroutines.cancellation.CancellationException

sealed interface AccountFormState {
    data object Loading : AccountFormState

    // Refused or gone since its page was drawn.
    data object Gone : AccountFormState

    sealed interface Closed : AccountFormState {
        data object Workspace : Closed

        data class Archived(
            val name: String
        ) : Closed
    }

    data class Form(
        val id: String,
        val editing: Boolean,
        val name: String, // as typed
        val icon: String?,
        val currency: String,
        val used: List<String>, // the workspace's accounts' currencies
        val value: String, // as typed
        val day: LocalDate?, // null: "Now"
        val time: LocalTime?,
        val today: LocalDate,
        val closesImport: Boolean,
        val ready: Boolean, // false only while the figure is half typed
        val problem: NameProblem?,
        val failed: Boolean = false,
        val later: Boolean = false, // the picked time has not come yet (§4.6)
    ) : AccountFormState
}

// A new account, or the one of [accountId].
class AccountFormViewModel(
    private val accountId: String?,
    private val ledger: Ledger,
    private val outbox: Outbox,
    private val clock: PhoneClock,
    private val saved: SavedStateHandle,
    private val writes: CoroutineScope, // outlives the page: leaving it must not drop a write
) : ViewModel() {
    private val mutableState = MutableStateFlow<AccountFormState>(AccountFormState.Loading)
    val state: StateFlow<AccountFormState> = mutableState

    // Set once: the page is left.
    private val mutableDone = MutableStateFlow(false)
    val done: StateFlow<Boolean> = mutableDone

    private val draft = MutableStateFlow<AccountDraft?>(null)
    private var original: AccountDraft? = null
    private var writing = false
    private val failed = MutableStateFlow(false)

    // Save was pressed: an empty name is now said to be one.
    private val tried = MutableStateFlow(false)

    // The phone's today may lag behind its clock, after the device slept.
    private val todayChecks = MutableStateFlow(0)

    // Of the form, not the one open when the write happens.
    private var workspaceId: WorkspaceId? = null

    private val editing = accountId != null

    init {
        viewModelScope.launch { fill() }
    }

    private suspend fun fill() {
        val workspace = ledger.openWorkspace().filterNotNull().first()
        workspaceId = workspace.id
        val accounts = ledger.accounts(workspace.id).first()
        val restored = AccountDraft.restore(saved)
        // Saved just before the app was killed.
        if (restored != null && !editing && accounts.any { it.id.value == restored.id }) {
            mutableDone.value = true
            return
        }
        val filled = restored ?: newDraft(workspace, accounts)
        if (filled == null) {
            mutableState.value = AccountFormState.Gone
            return
        }
        original = if (editing) AccountDraft.restore(saved, AccountDraft.ORIGINAL) ?: filled else null
        original?.save(saved, AccountDraft.ORIGINAL)
        filled.save(saved)
        draft.value = filled
        val inputs = combine(tried, failed, combine(clock.today, todayChecks) { _, _ -> clock.now().day }, ::Triple)
        combine(
            ledger.openWorkspace().filterNotNull(),
            ledger.accounts(workspace.id),
            draft.filterNotNull(),
            inputs,
        ) { open, all, typed, (tried, failed, today) -> stateOf(open, all, typed, tried, failed, today) }
            .collect { if (!writing) mutableState.value = it }
    }

    private fun newDraft(workspace: Workspace, accounts: List<Account>): AccountDraft? {
        if (!editing) return AccountDraft(newId(), currency = workspace.defaultCurrency)
        val account = accounts.find { it.id.value == accountId } ?: return null
        return AccountDraft(account.id.value, account.name, account.icon, account.currency)
    }

    private fun stateOf(
        workspace: Workspace,
        accounts: List<Account>,
        draft: AccountDraft,
        tried: Boolean,
        failed: Boolean,
        today: LocalDate,
    ): AccountFormState {
        if (!workspace.writable) return AccountFormState.Closed.Workspace
        if (editing) {
            val account = accounts.find { it.id.value == draft.id } ?: return AccountFormState.Gone
            if (account.archived) return AccountFormState.Closed.Archived(account.name)
        }
        val date = dateOf(draft)
        val problem = nameProblem(draft.name.trim())
        val later = date != null && isLater(clock.at(date))
        return AccountFormState.Form(
            id = draft.id,
            editing = editing,
            name = draft.name,
            icon = draft.icon,
            currency = draft.currency,
            used = accounts.map { it.currency },
            value = draft.value,
            day = date?.date,
            time = date?.time,
            today = today,
            closesImport = !editing && workspace.firstWriteClosesImport,
            ready = !later && (draft.value.isEmpty() || amount(draft) != null),
            problem = problem.takeIf { tried || it != NameProblem.REQUIRED },
            failed = failed,
            later = later,
        )
    }

    private fun amount(draft: AccountDraft) = AmountText(draft.value, signed = true).amount

    private fun dateOf(draft: AccountDraft) = draft.date.takeIf { it != NOW }?.let(LocalDateTime::parse)

    fun name(text: String) = change { it.copy(name = text) }

    fun icon(name: String?) = change { it.copy(icon = name) }

    fun currency(code: String) = change { if (editing) it else it.copy(currency = code) }

    fun value(text: String) = change { it.copy(value = text) }

    fun now() = change { it.copy(date = NOW) }

    fun clockTime() = clock.now().local.time

    fun checkToday() = todayChecks.update { it + 1 }

    // The time shown is kept, moved back to now where the day picked has not got that far.
    fun day(day: LocalDate) = change {
        val picked = LocalDateTime(day, dateOf(it)?.time ?: clock.now().local.time)
        it.copy(date = (if (isLater(clock.at(picked))) clock.now().local else picked).toString())
    }

    // From "Now" it dates the balance today.
    fun time(time: LocalTime) = change { it.copy(date = LocalDateTime(dateOf(it)?.date ?: clock.now().day, time).toString()) }

    private fun isLater(at: OccurredAt) = at.epochMicros > clock.now().epochMicros

    private fun change(edit: (AccountDraft) -> AccountDraft) {
        val next = edit(draft.value ?: return)
        next.save(saved)
        draft.value = next
    }

    fun save() {
        val draft = draft.value ?: return
        val form = state.value as? AccountFormState.Form ?: return
        if (!form.ready) return
        val name = draft.name.trim()
        if (nameProblem(name) != null) {
            tried.value = true
            return
        }
        // The clock may have moved since the form was drawn.
        if (dateOf(draft)?.let { isLater(clock.at(it)) } == true) {
            checkToday()
            return
        }
        val id = AccountId(draft.id)
        once {
            val before = original
            if (before == null) {
                submit(Write.CreateAccount(id, name, draft.currency, draft.icon, initialBalance(draft)))
            } else if ((name != before.name || draft.icon != before.icon) && isLive(id)) {
                submit(Write.ReviseAccount(id, name, draft.icon))
            }
            mutableDone.value = true
        }
    }

    // "Now" is read here, as the account is added.
    private fun initialBalance(draft: AccountDraft): InitialBalance? {
        val value = amount(draft) ?: return null
        return InitialBalance(value, dateOf(draft)?.let(clock::at) ?: clock.now())
    }

    fun archive() {
        val id = AccountId(draft.value?.id ?: return)
        if (!editing) return
        once {
            // Gone or archived already: there is nothing to do.
            if (isLive(id)) submit(Write.ArchiveAccount(id))
            mutableDone.value = true
        }
    }

    private suspend fun isLive(id: AccountId) = ledger.accounts(checkNotNull(workspaceId)).first().any { it.id == id && !it.archived }

    // A second tap, before the page is left, writes nothing; after a failure it tries again.
    private fun once(action: suspend () -> Unit) {
        if (writing) return
        writing = true
        failed.value = false
        writes.launch {
            try {
                action()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                writing = false
                failed.value = true
            }
        }
    }

    private suspend fun submit(write: Write) = outbox.submit(checkNotNull(workspaceId), write)
}
