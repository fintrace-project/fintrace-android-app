package com.github.melancholic.fintrace.feature.forms

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.melancholic.fintrace.core.domain.Account
import com.github.melancholic.fintrace.core.domain.AccountId
import com.github.melancholic.fintrace.core.domain.AmountText
import com.github.melancholic.fintrace.core.domain.Category
import com.github.melancholic.fintrace.core.domain.CategoryId
import com.github.melancholic.fintrace.core.domain.CategoryTree
import com.github.melancholic.fintrace.core.domain.FeedItem
import com.github.melancholic.fintrace.core.domain.Kind
import com.github.melancholic.fintrace.core.domain.Ledger
import com.github.melancholic.fintrace.core.domain.OccurredAt
import com.github.melancholic.fintrace.core.domain.Operation
import com.github.melancholic.fintrace.core.domain.OperationContent
import com.github.melancholic.fintrace.core.domain.OperationId
import com.github.melancholic.fintrace.core.domain.Outbox
import com.github.melancholic.fintrace.core.domain.PhoneClock
import com.github.melancholic.fintrace.core.domain.RefusalReason
import com.github.melancholic.fintrace.core.domain.RefusedWrite
import com.github.melancholic.fintrace.core.domain.Transfer
import com.github.melancholic.fintrace.core.domain.TransferContent
import com.github.melancholic.fintrace.core.domain.TransferId
import com.github.melancholic.fintrace.core.domain.Workspace
import com.github.melancholic.fintrace.core.domain.WorkspaceId
import com.github.melancholic.fintrace.core.domain.Write
import com.github.melancholic.fintrace.core.domain.WriteId
import com.github.melancholic.fintrace.core.domain.contextOf
import com.github.melancholic.fintrace.core.domain.formWorkspace
import com.github.melancholic.fintrace.core.domain.makes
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
import kotlin.time.Instant

private val LAST_USED = compareByDescending<Account, Instant?>(nullsFirst()) { it.touchedAt }.thenBy { it.name }

// The form of an operation and of a transfer: a new one may be switched between the two.
class EntryViewModel(
    private val request: EntryRequest,
    private val ledger: Ledger,
    private val outbox: Outbox,
    private val clock: PhoneClock,
    private val saved: SavedStateHandle,
    private val writes: CoroutineScope, // outlives the page: leaving it must not drop an entry
) : ViewModel() {
    private val mutableState = MutableStateFlow<EntryState>(EntryState.Loading)
    val state: StateFlow<EntryState> = mutableState

    // Set once: the page is left.
    private val mutableDone = MutableStateFlow(false)
    val done: StateFlow<Boolean> = mutableDone

    private val draft = MutableStateFlow<Draft?>(null)
    private var original: Original? = null
    private var writing = false
    private val failed = MutableStateFlow(false)
    private val gone = MutableStateFlow(false)

    // The phone's today may lag behind its clock, after the device slept.
    private val todayChecks = MutableStateFlow(0)

    // Counts changes to the figures made past their fields, which then take the text anew.
    private var refills = 0

    // Of the form, not the one open when the write happens.
    private var workspaceId: WorkspaceId? = null

    private val correcting = request.mode == EntryMode.CORRECT
    private val writeId = request.id?.takeIf { correcting }?.let { WriteId(it.toLong()) }
    private var refused: RefusedWrite? = null
    private var reason: RefusalReason? = null

    // The entry a refused change is of: it may stay on what is archived now, each account on its own side.
    private var current: FeedItem? = null

    // The archived ones too: an unchosen account's currency is still known.
    private var allAccounts: List<Account> = emptyList()

    init {
        viewModelScope.launch { fill() }
    }

    private suspend fun fill() {
        refused = writeId?.let { outbox.refused(it) }
        if (correcting && refused == null) {
            mutableState.value = EntryState.Settled
            return
        }
        val workspace = ledger.formWorkspace(refused).first()
        workspaceId = workspace.id
        // Another write's draft is not this form's.
        val restored = Draft.restore(saved, correcting)?.takeIf { !correcting || it.id == refused?.write?.subjectId }
        val mode = restored?.mode ?: request.mode
        // Saved just before the app was killed.
        if (restored != null && mode != EntryMode.EDIT && !correcting && isThere(restored.id)) {
            mutableDone.value = true
            return
        }
        val id = request.id?.takeUnless { correcting }
        val source = if (id != null && (restored == null || mode == EntryMode.EDIT)) read(id) else null
        if (source == null && id != null && (restored == null || mode == EntryMode.EDIT)) {
            mutableState.value = EntryState.Gone
            return
        }
        if (mode == EntryMode.EDIT && source != null) {
            original = restored?.let { Original.restore(saved) } ?: Original.of(source)?.also { it.save(saved) }
        }
        val accounts = ledger.accounts(workspace.id).first()
        val categories = ledger.categories(workspace.id).first()
        val corrected = refused
        if (corrected != null) {
            val context = ledger.contextOf(corrected)
            original = Original.of(corrected.write)
            // Another kind of write, or a change of what is not here any more.
            if (original == null || !context.thingThere) {
                mutableState.value = EntryState.Gone
                return
            }
            reason = refusalReason(corrected.write, corrected.refusal, context)
            current = context.current
        }
        draft.value = restored ?: corrected?.let { correction(it.write) } ?: newDraft(accounts, categories, source)
        val form = combine(
            ledger.formWorkspace(refused),
            ledger.accounts(workspace.id),
            ledger.categories(workspace.id),
            draft.filterNotNull(),
            combine(clock.today, todayChecks) { _, _ -> clock.now().day },
            ::stateOf,
        )
        combine(form, failed, gone, outbox.stillRefused(writeId)) { state, failed, gone, listed ->
            when {
                gone -> EntryState.Gone

                // Its own send takes it off the list too.
                !listed && !writing -> EntryState.Settled

                state is EntryState.Form -> state.copy(failed = failed)

                else -> state
            }
        }.collect { mutableState.value = it }
    }

    // As the refused write says it: what cannot be used now is left unchosen by the form.
    private fun correction(write: Write): Draft {
        val kept = checkNotNull(original)
        val operation = (kept.write as? Write.ReviseOperation)?.content
        val transfer = kept.transfer
        val draft = if (operation != null) {
            Draft(
                id = (kept.write as Write.ReviseOperation).id.value,
                mode = EntryMode.CORRECT,
                type = operation.kind.type,
                amount = AmountText.of(operation.amount).text,
                account = operation.accountId.value,
                category = operation.categoryId.value,
                comment = operation.comment.orEmpty(),
            )
        } else {
            checkNotNull(transfer)
            Draft(
                id = (kept.write as Write.ReviseTransfer).id.value,
                mode = EntryMode.CORRECT,
                type = EntryType.TRANSFER,
                amount = AmountText.of(transfer.source.amount).text,
                arrival = AmountText.of(transfer.target.amount).text,
                account = transfer.source.accountId.value,
                target = transfer.target.accountId.value,
                comment = transfer.comment.orEmpty(),
            )
        }
        return draft.copy(date = "").also { it.save(saved) }
    }

    private suspend fun isThere(id: String) = ledger.operation(OperationId(id)) != null || ledger.transfer(TransferId(id)) != null

    private suspend fun read(id: String): FeedItem? =
        if (request.transfer) ledger.transfer(TransferId(id)) else ledger.operation(OperationId(id))

    private fun newDraft(
        accounts: List<Account>,
        categories: CategoryTree,
        source: FeedItem?
    ): Draft {
        val live = accounts.filterNot { it.archived }.sortedWith(LAST_USED)
        fun liveId(id: AccountId?) = live.find { it.id == id }?.id?.value
        val first = liveId(request.accountId?.let(::AccountId)) ?: live.firstOrNull()?.id?.value
        fun second(account: String?) = live.firstOrNull { it.id.value != account }?.id?.value
        val draft = when (source) {
            is Operation -> Draft(
                id = source.id.value,
                mode = request.mode,
                type = source.kind.type,
                amount = AmountText.of(source.amount).text,
                account = liveId(source.account.id) ?: first,
                category = source.category.id.value.takeIf { categories[source.category.id]?.archived == false },
                comment = source.comment.orEmpty(),
            )

            is Transfer -> {
                val account = liveId(source.source.account.id) ?: first
                Draft(
                    id = source.id.value,
                    mode = request.mode,
                    type = EntryType.TRANSFER,
                    amount = AmountText.of(source.source.amount).text,
                    arrival = AmountText.of(source.target.amount).text,
                    account = account,
                    target = liveId(source.target.account.id) ?: second(account),
                    comment = source.comment.orEmpty(),
                ).let { copied ->
                    // An archived side is replaced, maybe by an account of another currency.
                    fun currency(id: String?) = live.find { it.id.value == id }?.currency
                    val kept = currency(copied.account) == source.source.account.currency &&
                        currency(copied.target) == source.target.account.currency
                    if (kept) copied else copied.copy(arrival = "")
                }
            }

            else -> Draft(
                id = newId(),
                mode = request.mode,
                type = if (request.transfer && live.size > 1) EntryType.TRANSFER else EntryType.EXPENSE,
                account = first,
                target = second(first),
                category = categories.others(Kind.EXPENSE).id.value,
            )
        }
        val filled = if (draft.mode == EntryMode.EDIT) {
            draft.copy(date = "")
        } else {
            draft.copy(
                id = newId(),
                target = draft.target ?: second(draft.account),
                category = draft.category ?: draft.type.kind?.let { categories.others(it).id.value },
            )
        }
        return filled.also { it.save(saved) }
    }

    private fun stateOf(
        workspace: Workspace,
        accounts: List<Account>,
        categories: CategoryTree,
        draft: Draft,
        today: LocalDate,
    ): EntryState {
        if (!workspace.writable) return EntryState.Closed.Workspace
        allAccounts = accounts
        val editing = draft.mode == EntryMode.EDIT
        val closed = original?.takeIf { editing }?.accounts.orEmpty()
            .firstNotNullOfOrNull { id -> accounts.find { it.id == id && it.archived } }
        if (closed != null) return EntryState.Closed.ArchivedAccount(closed.name)
        val live = accounts.filterNot { it.archived }
        val operation = current as? Operation
        val transfer = current as? Transfer
        fun usable(own: AccountId?) = accounts.filter { !it.archived || it.id == own }
        val sources = usable(operation?.account?.id ?: transfer?.source?.account?.id)
        val targets = usable(transfer?.target?.account?.id)
        if (sources.isEmpty()) return EntryState.Closed.NoAccount

        val account = sources.find { it.id.value == draft.account }
        val target = targets.find { it.id.value == draft.target }
        val kind = draft.type.kind
        val own = operation?.category?.id?.let { categories[it] }?.takeIf { it.kind == kind }
        val category = draft.category?.let { categories[CategoryId(it)] }
            ?.takeIf { it.kind == kind && (!it.archived || it == own) && it.parentId != null }
        val two = draft.type == EntryType.TRANSFER &&
            account != null && target != null &&
            (account.currency != target.currency || split(account.id, target.id))
        val date = dateOf(draft)
        val ready = account != null &&
            positive(draft.amount) &&
            if (kind != null) {
                category != null
            } else {
                target != null && target.id != account.id && (!two || positive(draft.arrival))
            }
        return EntryState.Form(
            type = draft.type,
            types = when {
                (editing || correcting) && original?.transfer != null -> listOf(EntryType.TRANSFER)
                editing || correcting || live.size < 2 -> listOf(EntryType.EXPENSE, EntryType.INCOME)
                else -> EntryType.entries
            },
            editing = editing,
            amount = draft.amount,
            arrival = draft.arrival,
            accounts = sources,
            targets = targets,
            account = account,
            target = target,
            twoAmounts = two,
            categories = categories,
            category = category,
            tiles = kind?.let { recentTiles(categories, it, category) }.orEmpty().let { tiles ->
                // Archived, it is in no list: a tile keeps the way back to it.
                if (own?.archived == true && own !in tiles) tiles + own else tiles
            },
            comment = draft.comment,
            day = date?.date,
            time = date?.time,
            today = today,
            planned = date != null && date.date > today,
            closesImport = !editing && !correcting && workspace.firstWriteClosesImport,
            ready = ready,
            refills = refills,
            reason = reason,
            currency = accounts.find { it.id.value == draft.account }?.currency,
        )
    }

    // A transfer of one currency whose two sides differ keeps both figures while its accounts stay.
    // A correction of one currency keeps them whatever the accounts: neither figure may be lost unseen.
    private fun split(account: AccountId, target: AccountId): Boolean {
        val edited = original?.transfer ?: return false
        return edited.source.amount != edited.target.amount &&
            (setOf(edited.source.accountId, edited.target.accountId) == setOf(account, target) || (correcting && oneCurrency(edited)))
    }

    // Not known to be two, where the phone does not hold an account.
    private fun oneCurrency(content: TransferContent): Boolean {
        val from = currencyOf(content.source.accountId.value)
        val to = currencyOf(content.target.accountId.value)
        return from == null || to == null || from == to
    }

    private fun currencyOf(id: String?) = allAccounts.find { it.id.value == id }?.currency

    private fun dateOf(draft: Draft): LocalDateTime? = when (draft.date) {
        NOW -> null
        "" -> original?.at?.local
        else -> LocalDateTime.parse(draft.date)
    }

    fun type(type: EntryType) = change {
        val categories = form()?.categories
        val kind = type.kind
        val kept = it.category?.let { id -> categories?.get(CategoryId(id)) }?.takeIf { category -> category.kind == kind }
        val category = when {
            kind == null || kept != null -> it.category
            else -> categories?.others(kind)?.id?.value
        }
        it.copy(type = type, category = category)
    }

    fun amount(text: String) = change { it.copy(amount = text) }

    fun arrival(text: String) = change { it.copy(arrival = text) }

    fun account(id: AccountId) = change {
        when {
            it.target != id.value -> it.moved(account = id.value, target = it.target)
            it.type == EntryType.TRANSFER -> it.swapped()
            else -> it.moved(account = id.value, target = it.account)
        }
    }

    fun target(id: AccountId) = change {
        when {
            it.account != id.value -> it.moved(account = it.account, target = id.value)
            it.type == EntryType.TRANSFER -> it.swapped()
            else -> it.moved(account = it.target, target = id.value)
        }
    }

    fun swap() = change { it.swapped() }

    // Each figure stays with its account.
    private fun Draft.swapped(): Draft {
        val turned = copy(account = target, target = account)
        // From the draft: with a side left unchosen the form shows one figure of the two.
        if (!twoFigures()) return turned
        refills++
        return turned.copy(amount = arrival, arrival = amount)
    }

    private fun Draft.twoFigures(): Boolean {
        if (type != EntryType.TRANSFER || arrival.isEmpty()) return false
        val from = currencyOf(account)
        val to = currencyOf(target)
        // An account the phone does not hold may be of any currency: its figure stays with it.
        return from == null || to == null || from != to || split(AccountId(account.orEmpty()), AccountId(target.orEmpty()))
    }

    // The arriving figure is dropped when it would now be read in, or against, another currency.
    private fun Draft.moved(account: String?, target: String?): Draft {
        val kept = currencyOf(account) == currencyOf(this.account) && currencyOf(target) == currencyOf(this.target)
        if (!kept) refills++
        return copy(account = account, target = target, arrival = if (kept) arrival else "")
    }

    fun category(id: CategoryId) = change { it.copy(category = id.value) }

    fun comment(text: String) = change { it.copy(comment = text) }

    fun now() = change { it.copy(date = NOW) }

    fun clockTime() = clock.now().local.time

    fun checkToday() = todayChecks.update { it + 1 }

    // The time stays as it is shown, or as the clock says.
    fun day(day: LocalDate) = change {
        val time = dateOf(it)?.time ?: clock.now().local.time
        it.dated(LocalDateTime(day, time))
    }

    // From "Now" it dates the entry today.
    fun time(time: LocalTime) = change {
        val shown = dateOf(it)
        if (shown != null && shown.hour == time.hour && shown.minute == time.minute) {
            it
        } else {
            it.dated(LocalDateTime(shown?.date ?: clock.now().day, time))
        }
    }

    private fun Draft.dated(at: LocalDateTime) = copy(date = if (at == original?.at?.local) "" else at.toString())

    private fun change(edit: (Draft) -> Draft) {
        val next = edit(draft.value ?: return)
        next.save(saved)
        draft.value = next
    }

    private fun form() = state.value as? EntryState.Form

    // A copy to be added, at "now".
    fun repeat() {
        if (writing) return
        original = null
        change { it.copy(mode = EntryMode.REPEAT, id = newId(), date = NOW) }
    }

    fun save() {
        val draft = draft.value ?: return
        val form = form()?.takeIf { it.ready } ?: return
        val write = writeOf(draft, form)
        once {
            val edited = original.takeUnless { correcting }
            if (edited != null && read(draft.id) == null) {
                gone.value = true
                return@once
            }
            if (writeId != null) {
                // Sent or discarded meanwhile: sending it again would make it twice.
                if (outbox.refused(writeId) == null) {
                    writing = false
                    mutableState.value = EntryState.Settled
                    return@once
                }
                outbox.correct(writeId, write)
            } else if (write != edited?.write) {
                submit(write)
                if (edited != null) Original(write).save(saved)
            }
            mutableDone.value = true
        }
    }

    fun delete() {
        val draft = draft.value?.takeIf { it.mode == EntryMode.EDIT } ?: return
        val edited = original ?: return
        once {
            // Already gone: there is nothing to cancel.
            if (read(draft.id) != null) {
                val isTransfer = edited.transfer != null
                submit(if (isTransfer) Write.CancelTransfer(TransferId(draft.id)) else Write.CancelOperation(OperationId(draft.id)))
            }
            mutableDone.value = true
        }
    }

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

    private fun writeOf(draft: Draft, form: EntryState.Form): Write {
        val account = checkNotNull(form.account).id
        val amount = checkNotNull(AmountText(draft.amount).amount)
        val at = at(draft)
        val comment = draft.comment.takeIf { it == original?.comment } ?: draft.comment.trim().ifEmpty { null }
        // The write's kind stays: a refused change is sent as a change.
        val editing = draft.mode == EntryMode.EDIT || refused?.write?.makes == false
        val kind = draft.type.kind
        return if (kind != null) {
            val id = OperationId(draft.id)
            val content = OperationContent(account, checkNotNull(form.category).id, kind, amount, at, comment)
            if (editing) Write.ReviseOperation(id, content) else Write.CreateOperation(id, content)
        } else {
            val id = TransferId(draft.id)
            val arriving = if (form.twoAmounts) checkNotNull(AmountText(draft.arrival).amount) else amount
            val content = TransferContent(
                TransferContent.Leg(account, amount),
                TransferContent.Leg(checkNotNull(form.target).id, arriving),
                at,
                comment,
            )
            if (editing) Write.ReviseTransfer(id, content) else Write.CreateTransfer(id, content)
        }
    }

    // "Now" is read here, as the entry is added; a date left alone goes back with its own offset.
    private fun at(draft: Draft): OccurredAt = when (draft.date) {
        NOW -> clock.now()
        "" -> checkNotNull(original).at
        else -> clock.at(LocalDateTime.parse(draft.date))
    }

    private fun positive(text: String) = (AmountText(text).amount?.tenThousandths ?: 0) > 0
}

private val Kind.type get() = if (this == Kind.INCOME) EntryType.INCOME else EntryType.EXPENSE

internal val EntryType.kind: Kind?
    get() = when (this) {
        EntryType.EXPENSE -> Kind.EXPENSE
        EntryType.INCOME -> Kind.INCOME
        EntryType.TRANSFER -> null
    }
