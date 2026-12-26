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
import com.github.melancholic.fintrace.core.domain.Transfer
import com.github.melancholic.fintrace.core.domain.TransferContent
import com.github.melancholic.fintrace.core.domain.TransferId
import com.github.melancholic.fintrace.core.domain.Workspace
import com.github.melancholic.fintrace.core.domain.WorkspaceId
import com.github.melancholic.fintrace.core.domain.Write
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
import kotlin.time.Instant

private const val TILES = 7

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
    private var original: FeedItem? = null
    private var writing = false
    private val failed = MutableStateFlow(false)

    // The phone's today may lag behind its clock, after the device slept.
    private val todayChecks = MutableStateFlow(0)

    // Counts changes to the figures made past their fields, which then take the text anew.
    private var refills = 0

    // Of the form, not the one open when the write happens.
    private var workspaceId: WorkspaceId? = null

    init {
        viewModelScope.launch { fill() }
    }

    private suspend fun fill() {
        val workspace = ledger.openWorkspace().filterNotNull().first()
        workspaceId = workspace.id
        val restored = Draft.restore(saved)
        val mode = restored?.mode ?: request.mode
        val source = if (request.id != null && (restored == null || mode == EntryMode.EDIT)) read(request.id) else null
        if (source == null && request.id != null && (restored == null || mode == EntryMode.EDIT)) {
            mutableState.value = EntryState.Gone
            return
        }
        if (mode == EntryMode.EDIT) original = source
        val accounts = ledger.accounts(workspace.id).first()
        val categories = ledger.categories(workspace.id).first()
        draft.value = restored ?: newDraft(accounts, categories, source)
        val form = combine(
            ledger.openWorkspace().filterNotNull(),
            ledger.accounts(workspace.id),
            ledger.categories(workspace.id),
            draft.filterNotNull(),
            combine(clock.today, todayChecks) { _, _ -> clock.now().day },
            ::stateOf,
        )
        combine(form, failed) { state, failed ->
            if (state is EntryState.Form) state.copy(failed = failed) else state
        }.collect { mutableState.value = it }
    }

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
        val editing = draft.mode == EntryMode.EDIT
        val closed = original?.takeIf { editing }?.accountIds.orEmpty()
            .firstNotNullOfOrNull { id -> accounts.find { it.id == id && it.archived } }
        if (closed != null) return EntryState.Closed.ArchivedAccount(closed.name)
        val live = accounts.filterNot { it.archived }
        if (live.isEmpty()) return EntryState.Closed.NoAccount

        val account = live.find { it.id.value == draft.account }
        val target = live.find { it.id.value == draft.target }
        val kind = draft.type.kind
        val category = draft.category?.let { categories[CategoryId(it)] }
            ?.takeIf { it.kind == kind && !it.archived && it.parentId != null }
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
                editing && original is Transfer -> listOf(EntryType.TRANSFER)
                editing || live.size < 2 -> listOf(EntryType.EXPENSE, EntryType.INCOME)
                else -> EntryType.entries
            },
            editing = editing,
            amount = draft.amount,
            arrival = draft.arrival,
            accounts = live,
            account = account,
            target = target,
            twoAmounts = two,
            categories = categories,
            category = category,
            tiles = kind?.let { tiles(categories, it, category) }.orEmpty(),
            comment = draft.comment,
            day = date?.date,
            time = date?.time,
            today = today,
            planned = date != null && date.date > today,
            closesImport = !editing && workspace.firstWriteClosesImport,
            ready = ready,
            refills = refills,
        )
    }

    // A transfer of one currency whose two sides differ keeps both figures while its accounts stay.
    private fun split(account: AccountId, target: AccountId): Boolean {
        val edited = original as? Transfer ?: return false
        return edited.source.amount != edited.target.amount &&
            setOf(edited.source.account.id, edited.target.account.id) == setOf(account, target)
    }

    // Those used last; the chosen one always among them.
    private fun tiles(
        categories: CategoryTree,
        kind: Kind,
        chosen: Category?
    ): List<Category> {
        val recent = categories.all
            .filter { it.kind == kind && !it.archived && it.parentId != null }
            .sortedWith(compareByDescending<Category, Instant?>(nullsFirst()) { it.touchedAt }.thenBy { it.name })
            .take(TILES)
        return if (chosen == null || chosen in recent) recent else recent.take(TILES - 1) + chosen
    }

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
        if (form()?.twoAmounts != true) return turned
        refills++
        return turned.copy(amount = arrival, arrival = amount)
    }

    // The arriving figure is dropped when it would now be read in, or against, another currency.
    private fun Draft.moved(account: String?, target: String?): Draft {
        fun currency(id: String?) = form()?.accounts?.find { it.id.value == id }?.currency
        val kept = currency(account) == currency(this.account) && currency(target) == currency(this.target)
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
            val edited = original
            if (edited != null && read(draft.id) == null) {
                mutableState.value = EntryState.Gone
                return@once
            }
            if (edited == null || !unchanged(write, edited)) submit(write)
            mutableDone.value = true
        }
    }

    fun delete() {
        val draft = draft.value?.takeIf { it.mode == EntryMode.EDIT } ?: return
        val edited = original ?: return
        once {
            // Already gone: there is nothing to cancel.
            if (read(draft.id) != null) {
                submit(
                    if (edited is Transfer) Write.CancelTransfer(edited.id) else Write.CancelOperation(OperationId(draft.id)),
                )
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
        val comment = draft.comment.takeIf { it == original?.note } ?: draft.comment.trim().ifEmpty { null }
        val editing = draft.mode == EntryMode.EDIT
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

    private fun unchanged(write: Write, edited: FeedItem) = when (write) {
        is Write.ReviseOperation ->
            edited is Operation &&
                write.content == with(edited) { OperationContent(account.id, category.id, kind, amount, at, comment) }

        is Write.ReviseTransfer ->
            edited is Transfer &&
                write.content == with(edited) {
                    TransferContent(
                        TransferContent.Leg(source.account.id, source.amount),
                        TransferContent.Leg(target.account.id, target.amount),
                        at,
                        comment,
                    )
                }

        else -> false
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

private val FeedItem.accountIds: List<AccountId>
    get() = when (this) {
        is Operation -> listOf(account.id)
        is Transfer -> listOf(source.account.id, target.account.id)
        else -> emptyList()
    }

private val FeedItem.note: String?
    get() = when (this) {
        is Operation -> comment
        is Transfer -> comment
        else -> null
    }
