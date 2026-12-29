package com.github.melancholic.fintrace.core.fakes

import com.github.melancholic.fintrace.core.domain.Account
import com.github.melancholic.fintrace.core.domain.AccountId
import com.github.melancholic.fintrace.core.domain.Amount
import com.github.melancholic.fintrace.core.domain.Balance
import com.github.melancholic.fintrace.core.domain.CategoryRef
import com.github.melancholic.fintrace.core.domain.CategoryTree
import com.github.melancholic.fintrace.core.domain.Chart
import com.github.melancholic.fintrace.core.domain.Connection
import com.github.melancholic.fintrace.core.domain.ConnectionSettings
import com.github.melancholic.fintrace.core.domain.FeedItem
import com.github.melancholic.fintrace.core.domain.FeedPage
import com.github.melancholic.fintrace.core.domain.Fetched
import com.github.melancholic.fintrace.core.domain.Import
import com.github.melancholic.fintrace.core.domain.ImportFile
import com.github.melancholic.fintrace.core.domain.ImportTarget
import com.github.melancholic.fintrace.core.domain.Kind
import com.github.melancholic.fintrace.core.domain.Ledger
import com.github.melancholic.fintrace.core.domain.LocalData
import com.github.melancholic.fintrace.core.domain.Money
import com.github.melancholic.fintrace.core.domain.OccurredAt
import com.github.melancholic.fintrace.core.domain.Operation
import com.github.melancholic.fintrace.core.domain.OperationId
import com.github.melancholic.fintrace.core.domain.Outbox
import com.github.melancholic.fintrace.core.domain.Period
import com.github.melancholic.fintrace.core.domain.PhoneClock
import com.github.melancholic.fintrace.core.domain.RecordedBalance
import com.github.melancholic.fintrace.core.domain.Refusal
import com.github.melancholic.fintrace.core.domain.RefusedWrite
import com.github.melancholic.fintrace.core.domain.Session
import com.github.melancholic.fintrace.core.domain.SessionState
import com.github.melancholic.fintrace.core.domain.SignInResult
import com.github.melancholic.fintrace.core.domain.Statistics
import com.github.melancholic.fintrace.core.domain.StatisticsFilter
import com.github.melancholic.fintrace.core.domain.Stopped
import com.github.melancholic.fintrace.core.domain.Sync
import com.github.melancholic.fintrace.core.domain.Totals
import com.github.melancholic.fintrace.core.domain.Transfer
import com.github.melancholic.fintrace.core.domain.TransferContent
import com.github.melancholic.fintrace.core.domain.TransferId
import com.github.melancholic.fintrace.core.domain.Workspace
import com.github.melancholic.fintrace.core.domain.WorkspaceCreation
import com.github.melancholic.fintrace.core.domain.WorkspaceDraft
import com.github.melancholic.fintrace.core.domain.WorkspaceId
import com.github.melancholic.fintrace.core.domain.WorkspaceStatus
import com.github.melancholic.fintrace.core.domain.Write
import com.github.melancholic.fintrace.core.domain.WriteId
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.datetime.LocalDateTime

// Core's interfaces over lists in memory, for tests, previews and a start of the debug build.
class FakeWorld(
    scenario: Scenario
) {
    private val data = datasetOf(scenario)
    private val books = MutableStateFlow(data.books)
    private val open = MutableStateFlow(data.books.firstOrNull()?.workspace?.id.takeIf { data.opened })
    private val refusedWrites = MutableStateFlow(data.refused)
    private val syncState = MutableStateFlow(data.sync)

    // What a test asserts on.
    val submitted = MutableStateFlow<List<Write>>(emptyList())
    val drafts = MutableStateFlow<List<WorkspaceDraft>>(emptyList())
    val startedImports = MutableStateFlow<List<Pair<ImportTarget, ImportFile>>>(emptyList())
    private var added = 0

    val ledger: Ledger = object : Ledger {
        override fun workspaces() = books.map { all -> all.map { it.workspace } }

        override fun workspaceList() = workspaces().map { list -> list.takeIf { data.listed } }

        override fun openWorkspace() = combine(open, books) { id, all -> all.of(id)?.workspace }

        override suspend fun open(id: WorkspaceId) {
            delay(data.openTakes)
            open.value = id
        }

        override fun accounts(workspace: WorkspaceId) = books.map { it.of(workspace)?.accounts.orEmpty() }

        override fun categories(workspace: WorkspaceId) = books.map { CategoryTree(it.of(workspace)?.categories.orEmpty()) }

        override fun feed(workspace: WorkspaceId, limit: Int) = books.map { page(it.of(workspace)?.entries.orEmpty(), limit) }

        override fun feed(account: AccountId, limit: Int) = books.map { all ->
            val entries = all.flatMap { it.entries }.filter { item -> item.accounts.any { it.id == account } }
            // Sorting is stable: a balance stays before the entries of its instant.
            page((balancesOf(all, account) + entries).sortedByDescending { it.at.epochMicros }, limit)
        }

        override fun recordedBalances(account: AccountId) = books.map { balancesOf(it, account) }

        override suspend fun operation(id: OperationId) = entries().filterIsInstance<Operation>().find { it.id == id }

        override suspend fun transfer(id: TransferId) = entries().filterIsInstance<Transfer>().find { it.id == id }
    }

    val outbox: Outbox = object : Outbox {
        override suspend fun submit(workspace: WorkspaceId, write: Write) {
            submitted.update { it + write }
            syncState.update { it.copy(waiting = it.waiting + 1) }
            books.update { all -> all.map { if (it.workspace.id == workspace) it.with(write).managed(write) else it } }
        }

        override fun refused(): Flow<List<RefusedWrite>> = refusedWrites

        override suspend fun refused(id: WriteId) = refusedWrites.value.find { it.id == id }

        override suspend fun correct(id: WriteId, write: Write) {
            submitted.update { it + write }
            settle(id, sent = true)
        }

        override suspend fun resend(id: WriteId) = settle(id, sent = true)

        override suspend fun discard(id: WriteId) = settle(id, sent = false)

        private fun settle(id: WriteId, sent: Boolean) {
            val held = mutableSetOf(id)
            // One through another: a category under a refused category, then its expense.
            refusedWrites.value.sortedBy { it.id.seq }.forEach { if (it.waitsFor in held) held += it.id }
            val settled = refusedWrites.value.filter { it.id in held }
            refusedWrites.update { it - settled.toSet() }
            syncState.update {
                it.copy(waiting = it.waiting + if (sent) settled.size else 0, refused = it.refused - settled.size)
            }
        }
    }

    val sync: Sync = object : Sync {
        override val state = syncState

        override fun request() = Unit

        override suspend fun run() = state.value
    }

    val session: Session = object : Session {
        override val state = MutableStateFlow(data.session)

        override suspend fun signIn(): SignInResult {
            state.value = SessionState.SignedIn(USER, expired = false)
            return SignInResult.DONE
        }

        override suspend fun forget() {
            state.value = SessionState.SignedOut
        }
    }

    val connection: Connection = object : Connection {
        override val settings = MutableStateFlow(
            ConnectionSettings(
                baseUrl = "https://api.example",
                issuer = "https://sign-in.example",
                accessClientId = null,
                accessClientSecret = null,
            ),
        )

        override suspend fun change(settings: ConnectionSettings) {
            this.settings.value = settings
        }
    }

    val localData: LocalData = object : LocalData {
        override suspend fun unsettled() = syncState.value.let { it.waiting + it.refused }

        override suspend fun erase() {
            books.value = emptyList()
            open.value = null
            refusedWrites.value = emptyList()
            syncState.update { it.copy(waiting = 0, refused = 0) }
        }
    }

    val statistics: Statistics = object : Statistics {
        override fun totals(workspace: WorkspaceId) = books.map { all -> all.of(workspace)?.let(::totalsOf) }

        override fun cashFlow(
            workspace: WorkspaceId,
            period: Period,
            filter: StatisticsFilter
        ) = flowOf(null)

        override fun sixMonths(
            workspace: WorkspaceId,
            period: Period,
            filter: StatisticsFilter
        ) = flowOf(null)

        override fun balance(
            workspace: WorkspaceId,
            period: Period,
            filter: StatisticsFilter
        ) = flowOf(null)

        override fun categories(
            workspace: WorkspaceId,
            period: Period,
            kind: Kind,
            filter: StatisticsFilter,
        ) = flowOf(null)

        override fun accounts(
            workspace: WorkspaceId,
            period: Period,
            filter: StatisticsFilter
        ) = flowOf(null)

        override fun weekdays(
            workspace: WorkspaceId,
            period: Period,
            filter: StatisticsFilter
        ) = flowOf(null)

        override fun days(
            workspace: WorkspaceId,
            period: Period.Dated,
            filter: StatisticsFilter
        ) = flowOf(null)

        override fun lastHeld(workspace: WorkspaceId, filter: StatisticsFilter) = flowOf(null)

        override suspend fun refresh(
            workspace: WorkspaceId,
            filter: StatisticsFilter,
            charts: Set<Chart>
        ) = Stopped.Failed
    }

    val creation: WorkspaceCreation = FakeCreation(data.creationEnd, drafts, ::addWorkspace, ::activate)

    val imports: Import = FakeImport(data.importEnd, startedImports, ::addWorkspace, ::activate)

    // Stands still at 2027-02-03 10:00, +02:00.
    val clock: PhoneClock = object : PhoneClock {
        override fun now() = NOW

        override fun at(picked: LocalDateTime) = OccurredAt.of(picked, NOW.offset)

        override val today = MutableStateFlow(NOW.day)
    }

    // Among the refused writes, as a sync would leave one. [workspace] is the open one unless said.
    fun refuse(
        write: Write,
        code: String,
        field: String? = null,
        workspace: Workspace? = null,
        waitsFor: WriteId? = null,
    ): WriteId {
        val id = WriteId((refusedWrites.value.maxOfOrNull { it.id.seq } ?: 0) + 1)
        val of = workspace ?: checkNotNull(books.value.of(open.value)).workspace
        val refusal = Refusal(code, setOfNotNull(field), traceId = "trace-${id.seq}")
        refusedWrites.update { it + RefusedWrite(id, of, write, NOW.instant, refusal, waitsFor, waiting = 0) }
        syncState.update { it.copy(refused = it.refused + 1) }
        return id
    }

    private fun entries() = books.value.flatMap { it.entries }

    // A new workspace as its first pull would find it, less what was sent into it.
    private fun addWorkspace(name: String, currency: String): WorkspaceId {
        val book = BookBuilder(
            // Past the spaces of the scenarios' own ids.
            space = 4 + added++,
            name,
            WorkspaceStatus.NEW,
            firstWriteClosesImport = true,
            defaultCurrency = currency,
        ).systemCategories().build()
        books.update { it + book }
        return book.workspace.id
    }

    private fun activate(id: WorkspaceId) {
        books.update { all ->
            all.map {
                if (it.workspace.id != id) {
                    it
                } else {
                    it.copy(workspace = it.workspace.copy(status = WorkspaceStatus.ACTIVE, firstWriteClosesImport = false))
                }
            }
        }
    }
}

private fun List<Book>.of(id: WorkspaceId?) = find { it.workspace.id == id }

private fun balancesOf(books: List<Book>, account: AccountId): List<RecordedBalance> =
    books.flatMap { it.balances }.filter { it.account.id == account }

private fun page(items: List<FeedItem>, limit: Int) = FeedPage(items.take(limit), hasOlder = items.size > limit)

// A new operation or transfer goes on top, whatever its date; one naming what is not here is not shown.
private fun Book.with(write: Write): Book {
    when (write) {
        is Write.RecordBalance -> return recorded(write)
        is Write.DeleteBalance -> return copy(balances = balances.filterNot { it.id == write.id })
        else -> Unit
    }
    val item = when (write) {
        is Write.CreateOperation -> operationOf(write)
        is Write.CreateTransfer -> transferOf(write)
        else -> null
    }
    if (item == null) return this
    // The figure stays: the fake only marks it as waiting.
    return item.accounts.distinct().fold(copy(entries = listOf(item) + entries)) { book, ref ->
        book.changed(ref.id) { it.copy(balance = it.balance.copy(estimated = true, waiting = it.balance.waiting + 1)) }
    }
}

private fun Book.changed(id: AccountId, change: (Account) -> Account) =
    copy(accounts = accounts.map { if (it.id == id) change(it) else it })

private fun Book.recorded(write: Write.RecordBalance): Book {
    val account = refOf(write.accountId) ?: return this
    val balance = RecordedBalance(write.id, account, write.value, difference = null, write.at, deletable = true, pending = true)
    val others = balances.map { if (it.account.id == account.id) it.copy(deletable = false) else it }
    return copy(balances = (listOf(balance) + others).sortedByDescending { it.at.epochMicros })
        .changed(account.id) { it.copy(balance = Balance(write.value, estimated = true, it.balance.waiting + 1)) }
}

private fun Book.operationOf(write: Write.CreateOperation): Operation? {
    val content = write.content
    return Operation(
        write.id,
        refOf(content.accountId) ?: return null,
        categories.find { it.id == content.categoryId }?.let { CategoryRef(it.id, it.name, it.icon) } ?: return null,
        content.kind,
        content.amount,
        content.at,
        content.comment,
        planned = content.at.day > NOW.day,
        pending = true,
    )
}

private fun Book.transferOf(write: Write.CreateTransfer): Transfer? {
    fun legOf(leg: TransferContent.Leg) = refOf(leg.accountId)?.let { Transfer.Leg(it, leg.amount) }
    val content = write.content
    return Transfer(
        write.id,
        legOf(content.source) ?: return null,
        legOf(content.target) ?: return null,
        rate = null,
        content.at,
        content.comment,
        planned = content.at.day > NOW.day,
        pending = true,
    )
}

private fun Book.refOf(id: AccountId) = accounts.find { it.id == id }?.ref

private val WITH_RATE = setOf("EUR", "USD")

// As Core last answered: nothing pending in it.
private fun totalsOf(book: Book): Fetched<Totals>? {
    val at = book.workspace.pulledAt ?: return null
    val entries = book.entries.filterNot { it.pending }
    val balances = book.balances.filterNot { it.pending }
    val byCurrency = book.accounts
        .filterNot { it.archived || it.pending }
        .groupBy({ it.currency }, { balanceOf(it.ref, NOW, entries, balances) })
        .map { (currency, amounts) -> Money(Amount(amounts.sum()), currency) }
    val (covered, left) = byCurrency.partition { it.currency in WITH_RATE }
    // A dollar is ten elevenths of a euro here, the sum rounded to cents.
    val euros = covered.sumOf { if (it.currency == "EUR") it.amount.tenThousandths else it.amount.tenThousandths * 10 / 11 }
    val cents = (euros + if (euros < 0) -50 else 50) / 100 * 100
    val withoutRate = left.filter { it.amount != Amount(0) }.map { it.currency }
    return Fetched(Totals(byCurrency, Money(Amount(cents), "EUR"), ratesAsOf = NOW.day, withoutRate), at)
}
