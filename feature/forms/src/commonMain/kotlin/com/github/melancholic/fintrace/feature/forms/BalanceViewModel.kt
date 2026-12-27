package com.github.melancholic.fintrace.feature.forms

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.melancholic.fintrace.core.domain.Account
import com.github.melancholic.fintrace.core.domain.AccountId
import com.github.melancholic.fintrace.core.domain.AmountText
import com.github.melancholic.fintrace.core.domain.AnchorId
import com.github.melancholic.fintrace.core.domain.Ledger
import com.github.melancholic.fintrace.core.domain.OccurredAt
import com.github.melancholic.fintrace.core.domain.Outbox
import com.github.melancholic.fintrace.core.domain.PhoneClock
import com.github.melancholic.fintrace.core.domain.RecordedBalance
import com.github.melancholic.fintrace.core.domain.RefusalReason
import com.github.melancholic.fintrace.core.domain.WorkspaceId
import com.github.melancholic.fintrace.core.domain.Write
import com.github.melancholic.fintrace.core.domain.WriteId
import com.github.melancholic.fintrace.core.domain.contextOf
import com.github.melancholic.fintrace.core.domain.formWorkspace
import com.github.melancholic.fintrace.core.domain.newId
import com.github.melancholic.fintrace.core.domain.refusalReason
import com.github.melancholic.fintrace.core.domain.stillRefused
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlin.coroutines.cancellation.CancellationException

// A correction keeps its fields apart from a new balance's.
private const val CORRECT = "correct."
private const val ID = "balance.id"
private const val AMOUNT = "balance.amount"
private const val DATE = "balance.date"

sealed interface BalanceState {
    data object Loading : BalanceState

    data object Gone : BalanceState

    // Sent or discarded since it was listed as refused.
    data object Settled : BalanceState

    data object ReadOnly : BalanceState

    data class Archived(
        val name: String
    ) : BalanceState

    data class Form(
        val account: Account,
        val amount: String,
        val day: LocalDate?, // null: "Now"
        val time: LocalTime?,
        val today: LocalDate,
        val newest: LocalDateTime?, // of the account's newest recorded balance
        val problem: Problem?,
        val ready: Boolean,
        val failed: Boolean = false,
        val reason: RefusalReason? = null, // of the refused write being corrected
    ) : BalanceState

    enum class Problem { BEFORE_NEWEST, LATER }
}

// A balance as it was counted.
class BalanceViewModel(
    private val accountId: AccountId,
    private val ledger: Ledger,
    private val outbox: Outbox,
    private val clock: PhoneClock,
    private val saved: SavedStateHandle,
    private val writes: CoroutineScope, // outlives the page
    private val correcting: WriteId? = null,
) : ViewModel() {
    private val mutableState = MutableStateFlow<BalanceState>(BalanceState.Loading)
    val state: StateFlow<BalanceState> = mutableState

    private val mutableDone = MutableStateFlow(false)
    val done: StateFlow<Boolean> = mutableDone

    private val amountKey = if (correcting == null) AMOUNT else CORRECT + AMOUNT
    private val dateKey = if (correcting == null) DATE else CORRECT + DATE
    private val amount = saved.getStateFlow(amountKey, "")

    // [NOW], a local date and time, or empty: as the refused write has it.
    private val date = saved.getStateFlow(dateKey, NOW)
    private val failed = MutableStateFlow(false)
    private val checks = MutableStateFlow(0)
    private var writing = false
    private var workspaceId: WorkspaceId? = null
    private var newest: RecordedBalance? = null
    private var original: Write.RecordBalance? = null
    private var reason: RefusalReason? = null

    init {
        viewModelScope.launch { fill() }
    }

    private suspend fun fill() {
        val refused = correcting?.let { outbox.refused(it) }
        original = refused?.write as? Write.RecordBalance
        if (correcting != null && original == null) {
            mutableState.value = BalanceState.Settled
            return
        }
        val workspace = ledger.formWorkspace(refused).first()
        workspaceId = workspace.id
        if (refused != null) {
            val write = checkNotNull(original)
            reason = refusalReason(write, refused.refusal, ledger.contextOf(refused))
            // Not typed over after the process was killed.
            if (saved.get<String>(CORRECT + ID) != write.id.value) {
                saved[CORRECT + ID] = write.id.value
                saved[amountKey] = AmountText.of(write.value, signed = true).text
                saved[dateKey] = ""
            }
        } else {
            // Saved just before the app was killed.
            val id = saved.get<String>(ID)
            if (id != null && ledger.recordedBalances(accountId).first().any { it.id.value == id }) {
                mutableDone.value = true
                return
            }
            if (id == null) saved[ID] = newId()
        }
        val form = combine(
            ledger.formWorkspace(refused),
            ledger.accounts(workspace.id),
            ledger.recordedBalances(accountId),
            combine(amount, date) { amount, date -> amount to date },
            combine(clock.today, checks, failed) { _, _, failed -> failed },
        ) { open, accounts, balances, (amount, date), failed ->
            val account = accounts.find { it.id == accountId }
            newest = balances.firstOrNull()
            when {
                account == null -> BalanceState.Gone

                !open.writable -> BalanceState.ReadOnly

                account.archived -> BalanceState.Archived(account.name)

                else -> {
                    val picked = picked(date)
                    val problem = problemOf(date)
                    BalanceState.Form(
                        account = account,
                        amount = amount,
                        day = picked?.date,
                        time = picked?.time,
                        today = clock.now().day,
                        newest = newest?.at?.let(::inPhone),
                        problem = problem,
                        ready = problem == null && AmountText(amount, signed = true).amount != null,
                        failed = failed,
                        reason = reason,
                    )
                }
            }
        }
        combine(form, outbox.stillRefused(correcting)) { state, listed -> if (listed) state else BalanceState.Settled }
            .collect { if (!writing) mutableState.value = it }
    }

    private fun picked(date: String) = when (date) {
        NOW -> null
        "" -> original?.at?.let(::inPhone)
        else -> LocalDateTime.parse(date)
    }

    // Left alone, a refused balance keeps its instant and offset.
    private fun at(date: String): OccurredAt = if (date == "") {
        checkNotNull(original).at
    } else {
        picked(date)?.let(clock::at) ?: current()
    }

    private fun current(): OccurredAt = clock.now().let { now ->
        // "Now" is to the second, as the newest one may be.
        if (now.epochMicros == newest?.at?.epochMicros) now.copy(epochMicros = now.epochMicros + 1) else now
    }

    // Core takes a tie, but then measures the next difference wrongly and it can never be booked.
    private fun problemOf(date: String): BalanceState.Problem? {
        val at = at(date)
        return when {
            newest?.let { at.epochMicros <= it.at.epochMicros } == true -> BalanceState.Problem.BEFORE_NEWEST
            date != NOW && at.epochMicros > clock.now().epochMicros -> BalanceState.Problem.LATER
            else -> null
        }
    }

    // It may have been entered at another offset than the phone's.
    private fun inPhone(at: OccurredAt): LocalDateTime {
        val near = OccurredAt(at.epochMicros, clock.at(at.local).offset).local
        return OccurredAt(at.epochMicros, clock.at(near).offset).local
    }

    // The first moment to pick after [last]: a second on, or less where that has not come yet.
    private fun after(last: OccurredAt): LocalDateTime {
        val second = last.epochMicros + 1_000_000
        val next = if (second <= clock.now().epochMicros) second else last.epochMicros + 1
        return inPhone(OccurredAt(next, last.offset))
    }

    private fun notAfterNewest(local: LocalDateTime) =
        newest?.at?.takeIf { inPhone(it).date == local.date && clock.at(local).epochMicros <= it.epochMicros }

    fun amount(text: String) {
        saved[amountKey] = text
    }

    fun now() {
        saved[dateKey] = NOW
    }

    fun clockTime() = clock.now().local.time

    fun checkToday() {
        checks.value++
    }

    // The time shown is kept, moved into the range where the day is at one of its ends.
    fun day(day: LocalDate) {
        val now = clock.now()
        var local = LocalDateTime(day, picked(date.value)?.time ?: now.local.time)
        notAfterNewest(local)?.let { local = after(it) }
        if (clock.at(local).epochMicros > now.epochMicros) local = now.local
        dated(local)
    }

    fun time(time: LocalTime) {
        // The time shown, confirmed: its seconds and offset stay, unless it cannot be saved as it is.
        val shown = picked(date.value)
        if (shown != null && shown.hour == time.hour && shown.minute == time.minute && problemOf(date.value) == null) return
        var local = LocalDateTime(picked(date.value)?.date ?: clock.now().day, time)
        // The field has no seconds: the newest one's own minute means the moment after it.
        notAfterNewest(local)
            ?.takeIf { inPhone(it).let { last -> time.hour == last.hour && time.minute == last.minute } }
            ?.let { local = after(it) }
        dated(local)
    }

    private fun dated(local: LocalDateTime) {
        saved[dateKey] = if (local == original?.at?.let(::inPhone)) "" else local.toString()
    }

    fun save() {
        val form = state.value as? BalanceState.Form ?: return
        val value = AmountText(amount.value, signed = true).amount ?: return
        if (!form.ready || writing) return
        // "Now" is read here.
        val at = at(date.value)
        if (problemOf(date.value) != null) {
            checkToday()
            return
        }
        writing = true
        failed.value = false
        val id = original?.id ?: AnchorId(checkNotNull(saved.get<String>(ID)))
        val write = Write.RecordBalance(id, accountId, value, at)
        writes.launch {
            try {
                if (correcting == null) {
                    outbox.submit(checkNotNull(workspaceId), write)
                } else if (outbox.refused(correcting) != null) {
                    outbox.correct(correcting, write)
                } else {
                    writing = false
                    mutableState.value = BalanceState.Settled
                    return@launch
                }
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
