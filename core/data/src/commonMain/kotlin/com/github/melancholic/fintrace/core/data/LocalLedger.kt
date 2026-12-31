package com.github.melancholic.fintrace.core.data

import com.github.melancholic.fintrace.core.data.db.AccountFeed
import com.github.melancholic.fintrace.core.data.db.LocalDatabase
import com.github.melancholic.fintrace.core.domain.Account
import com.github.melancholic.fintrace.core.domain.AccountId
import com.github.melancholic.fintrace.core.domain.AccountRef
import com.github.melancholic.fintrace.core.domain.Amount
import com.github.melancholic.fintrace.core.domain.AnchorId
import com.github.melancholic.fintrace.core.domain.Balance
import com.github.melancholic.fintrace.core.domain.Category
import com.github.melancholic.fintrace.core.domain.CategoryId
import com.github.melancholic.fintrace.core.domain.CategoryRef
import com.github.melancholic.fintrace.core.domain.CategoryTree
import com.github.melancholic.fintrace.core.domain.FeedItem
import com.github.melancholic.fintrace.core.domain.FeedPage
import com.github.melancholic.fintrace.core.domain.Kind
import com.github.melancholic.fintrace.core.domain.Ledger
import com.github.melancholic.fintrace.core.domain.OccurredAt
import com.github.melancholic.fintrace.core.domain.Operation
import com.github.melancholic.fintrace.core.domain.OperationId
import com.github.melancholic.fintrace.core.domain.PhoneClock
import com.github.melancholic.fintrace.core.domain.RecordedBalance
import com.github.melancholic.fintrace.core.domain.SystemCategory
import com.github.melancholic.fintrace.core.domain.Transfer
import com.github.melancholic.fintrace.core.domain.TransferId
import com.github.melancholic.fintrace.core.domain.Workspace
import com.github.melancholic.fintrace.core.domain.WorkspaceId
import com.github.melancholic.fintrace.core.domain.WorkspaceStatus
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.datetime.LocalDate
import kotlinx.datetime.UtcOffset
import kotlin.math.abs
import kotlin.time.Clock
import kotlin.time.Instant

@OptIn(ExperimentalCoroutinesApi::class)
internal class LocalLedger(
    private val store: LocalStore,
    private val clock: PhoneClock,
    private val time: Clock = Clock.System,
) : Ledger {
    override fun workspaces(): Flow<List<Workspace>> = store.watch(emptyList()) { allWorkspaces(time.now()) }

    override fun workspaceList(): Flow<List<Workspace>?> = store.watch<List<Workspace>?>(null) {
        // A file of an earlier version has workspaces and no mark.
        allWorkspaces(time.now()).takeIf {
            it.isNotEmpty() ||
                cachedAnswerQueries.latest(NO_WORKSPACE, LIST_FETCHED).executeAsOneOrNull() != null
        }
    }

    override fun openWorkspace(): Flow<Workspace?> = store.watch<Workspace?>(null) {
        val open = ownerQueries.read().executeAsOneOrNull()?.open_workspace_id
        allWorkspaces(time.now()).firstOrNull { it.id.value == open }
    }

    override suspend fun open(id: WorkspaceId) {
        val file = store.current() ?: return
        file.write {
            if (ownerQueries.read().executeAsOneOrNull() == null) {
                ownerQueries.insertRow(com.github.melancholic.fintrace.core.data.db.Owner(1, file.userId, id.value))
            } else {
                ownerQueries.openWorkspace(id.value)
            }
        }
    }

    override fun accounts(workspace: WorkspaceId): Flow<List<Account>> = clock.today.flatMapLatest { today ->
        store.watch(emptyList()) {
            accountRowQueries.accounts(today.toString(), workspace.value).executeAsList().map {
                val core = it.core_balance?.takeIf { _ -> !it.moved && it.balances_day == today.toString() }
                Account(
                    id = AccountId(it.id),
                    name = it.name,
                    currency = it.currency,
                    icon = it.icon,
                    archived = it.archived != 0L,
                    balance = Balance(Amount(core ?: it.estimate), estimated = core == null, waiting = it.waiting.toInt()),
                    touchedAt = it.touched_at?.let(::instant),
                    pending = it.pending != 0L,
                )
            }
        }
    }.distinctUntilChanged()

    override fun categories(workspace: WorkspaceId): Flow<CategoryTree> = store
        .watch(emptyList()) {
            categoryRowQueries.ofWorkspace(workspace.value).executeAsList().map {
                Category(
                    id = CategoryId(it.id),
                    parentId = it.parent_id?.let(::CategoryId),
                    name = it.name,
                    kind = Kind.valueOf(it.kind),
                    icon = it.icon,
                    archived = it.archived != 0L,
                    system = it.system_code?.let(SystemCategory::valueOf),
                    touchedAt = it.touched_at?.let(::instant),
                    pending = it.pending != 0L,
                )
            }
        }.map(::CategoryTree)

    override fun feed(workspace: WorkspaceId, limit: Int): Flow<FeedPage> = clock.today.flatMapLatest { today ->
        store.watch(FeedPage(emptyList(), hasOlder = false)) {
            // One more than asked tells whether anything is older.
            val rows = entryRowQueries.workspaceFeed(workspace.value, limit + 1L, entryMapper(today)).executeAsList()
            FeedPage(rows.take(limit).mapNotNull { it.item }, hasOlder = rows.size > limit)
        }
    }.distinctUntilChanged()

    override fun feed(account: AccountId, limit: Int): Flow<FeedPage> = clock.today.flatMapLatest { today ->
        store.watch(FeedPage(emptyList(), hasOlder = false)) {
            val own = accountRef(account) ?: return@watch FeedPage(emptyList(), hasOlder = false)
            val anchors = anchors(own)
            val byId = anchors.associateBy { it.id.value }
            val rows = entryRowQueries.accountFeed(account.value, limit + 1L).executeAsList()
            val items = rows.take(limit).mapNotNull { if (it.rank == 1L) byId[it.id] else it.item(own, today) }
            FeedPage(items, hasOlder = rows.size > limit)
        }
    }.distinctUntilChanged()

    override fun recordedBalances(account: AccountId): Flow<List<RecordedBalance>> = store.watch(emptyList()) {
        accountRef(account)?.let { anchors(it) }.orEmpty()
    }

    override fun changedDays(workspace: WorkspaceId): Flow<Set<LocalDate>> = store.watch(emptySet()) {
        entryRowQueries.changedExpenseDays(workspace.value).executeAsList().map(LocalDate::parse).toSet()
    }

    override suspend fun operation(id: OperationId): Operation? = entry(id.value) as? Operation

    override suspend fun transfer(id: TransferId): Transfer? = entry(id.value) as? Transfer

    private suspend fun entry(id: String): FeedItem? {
        val today = clock.today.value
        return store.current()?.read { entryRowQueries.byId(id, entryMapper(today)).executeAsList().firstOrNull()?.item }
    }
}

internal fun instant(micros: Long) = Instant.fromEpochSeconds(micros.floorDiv(1_000_000L), micros.mod(1_000_000L) * 1_000)

private fun occurred(micros: Long, offsetSeconds: Long) = OccurredAt(micros, UtcOffset(seconds = offsetSeconds.toInt()))

private fun planned(day: String, today: LocalDate) = LocalDate.parse(day) > today

internal fun LocalDatabase.allWorkspaces(now: Instant): List<Workspace> {
    val queued = queuedWriteQueries.workspacesWithWrites().executeAsList().toSet()
    val blocked = blocked(now)
    return workspaceQueries.listed().executeAsList().sortedWith(byRecentUse).map {
        // Core still says NEW. Told apart from Core's own IMPORTING by firstWriteClosesImport, which that never has.
        val own = it.id in blocked
        val status = if (own) WorkspaceStatus.IMPORTING else WorkspaceStatus.valueOf(it.status)
        val gone = it.gone != 0L
        Workspace(
            id = WorkspaceId(it.id),
            name = it.name,
            status = status,
            defaultCurrency = it.default_currency,
            pulledAt = it.pulled_at?.let(::instant),
            gone = gone,
            writable = !gone && (status == WorkspaceStatus.NEW || status == WorkspaceStatus.ACTIVE),
            firstWriteClosesImport = own || (status == WorkspaceStatus.NEW && it.id !in queued),
        )
    }
}

private fun LocalDatabase.accountRef(id: AccountId): AccountRef? =
    accountRowQueries.byId(id.value).executeAsOneOrNull()?.let { AccountRef(id, it.name, it.currency, it.icon) }

private fun LocalDatabase.anchors(account: AccountRef): List<RecordedBalance> =
    anchorRowQueries.ofAccount(account.id.value).executeAsList().mapIndexed { index, it ->
        val pending = it.pending != 0L
        RecordedBalance(
            id = AnchorId(it.id),
            account = account,
            value = Amount(it.value_),
            difference = it.difference?.let(::Amount),
            at = occurred(it.occurred_at, it.offset_seconds),
            // An opening balance not pulled yet is under its account's id, and goes only with the account.
            deletable = index == 0 && it.id != account.id.value,
            pending = pending,
        )
    }

// Null when an account or a category the row names is not here until the next pull.
private class Row(
    val item: FeedItem?,
)

private fun entryMapper(today: LocalDate) = {
        id: String,
        side: String,
        kind: String,
        amount: Long,
        occurredAt: Long,
        offsetSeconds: Long,
        localDay: String,
        comment: String?,
        rate: String?,
        pending: Long,
        accountId: String,
        accountName: String,
        currency: String,
        accountIcon: String?,
        categoryId: String?,
        categoryName: String?,
        categoryIcon: String?,
        otherAmount: Long?,
        otherId: String?,
        otherName: String?,
        otherCurrency: String?,
        otherIcon: String?,
    ->
    val account = AccountRef(AccountId(accountId), accountName, currency, accountIcon)
    val at = occurred(occurredAt, offsetSeconds)
    val item = if (side == "NONE") {
        if (categoryId == null || categoryName == null) {
            null
        } else {
            Operation(
                OperationId(id),
                account,
                CategoryRef(CategoryId(categoryId), categoryName, categoryIcon),
                Kind.valueOf(kind),
                Amount(abs(amount)),
                at,
                comment,
                planned(localDay, today),
                pending != 0L,
            )
        }
    } else {
        if (otherId == null || otherName == null || otherCurrency == null || otherAmount == null) {
            null
        } else {
            val other = AccountRef(AccountId(otherId), otherName, otherCurrency, otherIcon)
            Transfer(
                TransferId(id),
                Transfer.Leg(account, Amount(abs(amount))),
                Transfer.Leg(other, Amount(abs(otherAmount))),
                rate,
                at,
                comment,
                planned(localDay, today),
                pending != 0L,
            )
        }
    }
    Row(item)
}

private fun AccountFeed.item(own: AccountRef, today: LocalDate): FeedItem? {
    val at = occurred(occurred_at, offset_seconds)
    if (side == "NONE") {
        val category = category_id ?: return null
        return Operation(
            OperationId(id),
            own,
            CategoryRef(CategoryId(category), category_name ?: return null, category_icon),
            Kind.valueOf(kind),
            Amount(abs(amount)),
            at,
            comment,
            planned(local_day, today),
            pending != 0L,
        )
    }
    val mine = Transfer.Leg(own, Amount(abs(amount)))
    val theirs = Transfer.Leg(
        AccountRef(
            AccountId(other_id ?: return null),
            other_name ?: return null,
            other_currency ?: return null,
            other_icon,
        ),
        Amount(abs(other_amount ?: return null)),
    )
    val (source, target) = if (side == "SOURCE") mine to theirs else theirs to mine
    return Transfer(TransferId(id), source, target, rate, at, comment, planned(local_day, today), pending != 0L)
}
