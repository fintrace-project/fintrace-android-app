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
import com.github.melancholic.fintrace.core.domain.RefusalReason
import com.github.melancholic.fintrace.core.domain.Workspace
import com.github.melancholic.fintrace.core.domain.WorkspaceId
import com.github.melancholic.fintrace.core.domain.Write
import com.github.melancholic.fintrace.core.domain.WriteId
import com.github.melancholic.fintrace.core.domain.contextOf
import com.github.melancholic.fintrace.core.domain.formWorkspace
import com.github.melancholic.fintrace.core.domain.nameProblem
import com.github.melancholic.fintrace.core.domain.newId
import com.github.melancholic.fintrace.core.domain.refusalReason
import com.github.melancholic.fintrace.core.domain.stillRefused
import com.github.melancholic.fintrace.core.domain.subjectId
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

    // Sent or discarded since it was listed as refused.
    data object Settled : AccountFormState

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
        val reason: RefusalReason? = null, // of the refused write being corrected
        val currencyNote: CurrencyNote? = null,
    ) : AccountFormState
}

// Why a refused new account's currency stays, or what changing it does to the entries waiting for it.
enum class CurrencyNote { HELD, KEEPS_NUMBERS }

// A new account, the one of [accountId], or the refused write [correcting].
class AccountFormViewModel(
    private val accountId: String?,
    private val ledger: Ledger,
    private val outbox: Outbox,
    private val clock: PhoneClock,
    private val saved: SavedStateHandle,
    private val writes: CoroutineScope, // outlives the page: leaving it must not drop a write
    private val correcting: WriteId? = null,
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

    private var editing = accountId != null
    private var reason: RefusalReason? = null

    private var currencyNote: CurrencyNote? = null

    // What the refused new account had on it.
    private var refusedBalance: InitialBalance? = null
    private val prefix = if (correcting == null) AccountDraft.DRAFT else AccountDraft.CORRECT

    init {
        viewModelScope.launch { fill() }
    }

    private suspend fun fill() {
        val refused = correcting?.let { outbox.refused(it) }
        val create = refused?.write as? Write.CreateAccount
        val revise = refused?.write as? Write.ReviseAccount
        if (correcting != null && create == null && revise == null) {
            mutableState.value = AccountFormState.Settled
            return
        }
        if (correcting != null) {
            editing = revise != null
            refusedBalance = create?.initialBalance
            // Writes made for it are in its currency, listed as waiting or not.
            if (create != null) {
                val about = refused.refusal.fields.any { it.substringAfterLast('.') == "currency" }
                currencyNote = if (about) CurrencyNote.KEEPS_NUMBERS else CurrencyNote.HELD
            }
        }
        val workspace = ledger.formWorkspace(refused).first()
        workspaceId = workspace.id
        val accounts = ledger.accounts(workspace.id).first()
        // Another write's draft is not this form's.
        val restored = AccountDraft.restore(saved, prefix)?.takeIf { correcting == null || it.id == refused?.write?.subjectId }
        // Saved just before the app was killed.
        if (restored != null && !editing && accounts.any { it.id.value == restored.id }) {
            mutableDone.value = true
            return
        }
        if (refused != null) reason = refusalReason(refused.write, refused.refusal, ledger.contextOf(refused))
        // Held, it is the refused write's, whatever was kept.
        val held = currencyNote == CurrencyNote.HELD
        val filled = restored?.let { if (held) it.copy(currency = checkNotNull(create).currency) else it } ?: when {
            create != null -> correction(create)

            revise != null -> accounts.find { it.id == revise.id }
                ?.let { AccountDraft(revise.id.value, revise.name, revise.icon, it.currency) }

            else -> newDraft(workspace, accounts)
        }
        if (filled == null) {
            mutableState.value = AccountFormState.Gone
            return
        }
        original = if (editing) AccountDraft.restore(saved, AccountDraft.ORIGINAL)?.takeIf { it.id == filled.id } ?: filled else null
        original?.save(saved, AccountDraft.ORIGINAL)
        filled.save(saved, prefix)
        draft.value = filled
        val inputs = combine(tried, failed, combine(clock.today, todayChecks) { _, _ -> clock.now().day }, ::Triple)
        val form = combine(
            ledger.formWorkspace(refused),
            ledger.accounts(workspace.id),
            draft.filterNotNull(),
            inputs,
        ) { open, all, typed, (tried, failed, today) -> stateOf(open, all, typed, tried, failed, today) }
        combine(form, outbox.stillRefused(correcting)) { state, listed -> if (listed) state else AccountFormState.Settled }
            .collect { if (!writing) mutableState.value = it }
    }

    private fun correction(write: Write.CreateAccount) = AccountDraft(
        write.id.value,
        write.name,
        write.icon,
        write.currency,
        value = write.initialBalance?.let { AmountText.of(it.value, signed = true).text }.orEmpty(),
        date = if (write.initialBalance == null) NOW else "",
    )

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
        val later = at(draft)?.let(::isLater) == true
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
            closesImport = !editing && correcting == null && workspace.firstWriteClosesImport,
            ready = !later && (draft.value.isEmpty() || amount(draft) != null),
            problem = problem.takeIf { tried || it != NameProblem.REQUIRED },
            failed = failed,
            later = later,
            reason = reason,
            currencyNote = currencyNote,
        )
    }

    private fun amount(draft: AccountDraft) = AmountText(draft.value, signed = true).amount

    // Null: "Now".
    private fun dateOf(draft: AccountDraft) = when (draft.date) {
        NOW -> null
        "" -> refusedBalance?.at?.local
        else -> LocalDateTime.parse(draft.date)
    }

    // Left alone, a refused balance keeps its instant and offset.
    private fun at(draft: AccountDraft) = if (draft.date == "") refusedBalance?.at else dateOf(draft)?.let(clock::at)

    private fun AccountDraft.dated(at: LocalDateTime) = copy(date = if (at == refusedBalance?.at?.local) "" else at.toString())

    fun name(text: String) = change { it.copy(name = text) }

    fun icon(name: String?) = change { it.copy(icon = name) }

    fun currency(code: String) = change { if (editing || currencyNote == CurrencyNote.HELD) it else it.copy(currency = code) }

    fun value(text: String) = change { it.copy(value = text) }

    fun now() = change { it.copy(date = NOW) }

    fun clockTime() = clock.now().local.time

    fun checkToday() = todayChecks.update { it + 1 }

    // The time shown is kept, moved back to now where the day picked has not got that far.
    fun day(day: LocalDate) = change {
        val picked = LocalDateTime(day, dateOf(it)?.time ?: clock.now().local.time)
        it.dated(if (isLater(clock.at(picked))) clock.now().local else picked)
    }

    // From "Now" it dates the balance today.
    fun time(time: LocalTime) = change {
        val shown = dateOf(it)
        if (shown != null && shown.hour == time.hour && shown.minute == time.minute) {
            it
        } else {
            it.dated(LocalDateTime(shown?.date ?: clock.now().day, time))
        }
    }

    private fun isLater(at: OccurredAt) = at.epochMicros > clock.now().epochMicros

    private fun change(edit: (AccountDraft) -> AccountDraft) {
        val next = edit(draft.value ?: return)
        next.save(saved, prefix)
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
        if (at(draft)?.let(::isLater) == true) {
            checkToday()
            return
        }
        val id = AccountId(draft.id)
        once {
            val before = original
            if (correcting != null) {
                val write = if (before == null) {
                    Write.CreateAccount(id, name, draft.currency, draft.icon, initialBalance(draft))
                } else {
                    Write.ReviseAccount(id, name, draft.icon)
                }
                // Sent or discarded meanwhile: sending it again would make it twice.
                if (outbox.refused(correcting) == null) {
                    writing = false
                    mutableState.value = AccountFormState.Settled
                    return@once
                }
                outbox.correct(correcting, write)
            } else if (before == null) {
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
        return InitialBalance(value, at(draft) ?: clock.now())
    }

    fun archive() {
        val id = AccountId(draft.value?.id ?: return)
        if (!editing || correcting != null) return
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
