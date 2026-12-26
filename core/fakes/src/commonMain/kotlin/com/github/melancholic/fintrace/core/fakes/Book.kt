package com.github.melancholic.fintrace.core.fakes

import com.github.melancholic.fintrace.core.domain.Account
import com.github.melancholic.fintrace.core.domain.AccountId
import com.github.melancholic.fintrace.core.domain.AccountRef
import com.github.melancholic.fintrace.core.domain.Amount
import com.github.melancholic.fintrace.core.domain.AnchorId
import com.github.melancholic.fintrace.core.domain.Balance
import com.github.melancholic.fintrace.core.domain.Category
import com.github.melancholic.fintrace.core.domain.CategoryId
import com.github.melancholic.fintrace.core.domain.CategoryRef
import com.github.melancholic.fintrace.core.domain.FeedItem
import com.github.melancholic.fintrace.core.domain.Kind
import com.github.melancholic.fintrace.core.domain.OccurredAt
import com.github.melancholic.fintrace.core.domain.Operation
import com.github.melancholic.fintrace.core.domain.OperationId
import com.github.melancholic.fintrace.core.domain.RecordedBalance
import com.github.melancholic.fintrace.core.domain.SystemCategory
import com.github.melancholic.fintrace.core.domain.Transfer
import com.github.melancholic.fintrace.core.domain.TransferId
import com.github.melancholic.fintrace.core.domain.Workspace
import com.github.melancholic.fintrace.core.domain.WorkspaceId
import com.github.melancholic.fintrace.core.domain.WorkspaceStatus
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.UtcOffset
import kotlinx.datetime.minus
import kotlin.time.Instant

internal val NOW = OccurredAt.parse("2027-02-03T10:00:00+02:00")

internal val OccurredAt.instant get() = Instant.fromEpochSeconds(epochMicros / 1_000_000)

internal fun daysAgo(
    days: Int,
    hour: Int = 9,
    offset: UtcOffset = NOW.offset
) = OccurredAt.of(LocalDateTime(NOW.day.minus(DatePeriod(days = days)), LocalTime(hour, 0)), offset)

internal fun units(whole: Long) = Amount(whole * 10_000)

// Of UUIDv7's shape, in the order they are made.
internal fun fakeId(space: Int, number: Int) = "0194000$space-0000-7000-8000-${number.toString().padStart(12, '0')}"

// What one workspace holds, newest first.
internal data class Book(
    val workspace: Workspace,
    val accounts: List<Account>,
    val categories: List<Category>,
    val entries: List<FeedItem>,
    val balances: List<RecordedBalance>,
)

internal class BookBuilder(
    private val space: Int,
    private val name: String,
    private val status: WorkspaceStatus = WorkspaceStatus.ACTIVE,
    private val pulledAt: Instant? = NOW.instant,
    private val firstWriteClosesImport: Boolean = false,
    private val defaultCurrency: String = "EUR",
) {
    private class Opened(
        val ref: AccountRef,
        val archived: Boolean,
        val pending: Boolean
    )

    private var made = 0
    private val accounts = mutableListOf<Opened>()
    private val categories = mutableListOf<Category>()
    private val entries = mutableListOf<FeedItem>()
    private val balances = mutableListOf<RecordedBalance>()

    val id = WorkspaceId(nextId())
    lateinit var income: CategoryRef
    lateinit var expense: CategoryRef

    private fun nextId() = fakeId(space, ++made)

    fun systemCategories() = apply {
        income = category("Income", Kind.INCOME, "icon.general.income", parent = null, system = SystemCategory.INCOME_ROOT)
        category("Others", Kind.INCOME, "icon.general.others", income, system = SystemCategory.INCOME_OTHERS)
        expense = category("Expenses", Kind.EXPENSE, "icon.general.expense", parent = null, system = SystemCategory.EXPENSE_ROOT)
        category("Others", Kind.EXPENSE, "icon.general.others", expense, system = SystemCategory.EXPENSE_OTHERS)
    }

    fun category(
        name: String,
        kind: Kind,
        icon: String?,
        parent: CategoryRef?,
        archived: Boolean = false,
        system: SystemCategory? = null,
    ): CategoryRef {
        val id = CategoryId(nextId())
        categories += Category(id, parent?.id, name, kind, icon, archived, system, touchedAt = null, pending = false)
        return CategoryRef(id, name, icon)
    }

    fun account(
        name: String,
        currency: String,
        icon: String?,
        archived: Boolean = false,
        pending: Boolean = false,
    ): AccountRef {
        val ref = AccountRef(AccountId(nextId()), name, currency, icon)
        accounts += Opened(ref, archived, pending)
        return ref
    }

    fun entry(
        kind: Kind,
        account: AccountRef,
        category: CategoryRef,
        amount: Amount,
        at: OccurredAt,
        comment: String? = null,
        pending: Boolean = false,
    ) {
        entries += Operation(
            OperationId(nextId()),
            account,
            category,
            kind,
            amount,
            at,
            comment,
            planned = at.day > NOW.day,
            pending,
        )
    }

    fun transfer(
        source: Transfer.Leg,
        target: Transfer.Leg,
        at: OccurredAt,
        rate: String?,
        pending: Boolean = false
    ) {
        entries += Transfer(
            TransferId(nextId()),
            source,
            target,
            rate,
            at,
            comment = null,
            planned = at.day > NOW.day,
            pending,
        )
    }

    // The account's first is its opening balance and has no difference, nor does a pending one.
    fun balance(
        account: AccountRef,
        value: Amount,
        at: OccurredAt,
        pending: Boolean = false
    ) {
        val opening = balances.none { it.account == account }
        val difference = Amount(value.tenThousandths - balanceOf(account, at, entries, balances)).takeUnless { opening || pending }
        balances.indices.filter { balances[it].account == account }.forEach { balances[it] = balances[it].copy(deletable = false) }
        balances += RecordedBalance(
            AnchorId(nextId()),
            account,
            value,
            difference,
            at,
            deletable = !(opening && pending),
            pending,
        )
    }

    fun build() = Book(
        Workspace(
            id,
            name,
            status,
            defaultCurrency,
            pulledAt,
            gone = false,
            writable = status == WorkspaceStatus.NEW || status == WorkspaceStatus.ACTIVE,
            firstWriteClosesImport,
        ),
        accounts.map(::accountOf).sortedBy { it.name },
        categories.map { category -> category.copy(touchedAt = lastUse { (it as? Operation)?.category?.id == category.id }) },
        entries.sortedByDescending { it.at.epochMicros },
        balances.sortedByDescending { it.at.epochMicros },
    )

    private fun accountOf(opened: Opened): Account {
        val ref = opened.ref
        val waiting = (entries.filter { ref in it.accounts } + balances.filter { it.account == ref }).count { it.pending }
        val amount = Amount(balanceOf(ref, NOW, entries, balances))
        return Account(
            ref.id,
            ref.name,
            ref.currency,
            ref.icon,
            opened.archived,
            Balance(amount, estimated = waiting > 0, waiting),
            touchedAt = lastUse { ref in it.accounts },
            opened.pending,
        )
    }

    private fun lastUse(uses: (FeedItem) -> Boolean) = entries.filter { uses(it) && !it.planned }.maxOfOrNull { it.at.instant }
}

// So that a fake balance is the one its fake entries add up to.
internal fun balanceOf(
    account: AccountRef,
    until: OccurredAt,
    entries: List<FeedItem>,
    balances: List<RecordedBalance>,
): Long {
    val newest = balances
        .filter { it.account == account && it.at.epochMicros <= until.epochMicros }
        .maxByOrNull { it.at.epochMicros }
    val since = newest?.at?.epochMicros ?: Long.MIN_VALUE
    return (newest?.value?.tenThousandths ?: 0) +
        entries.filter { it.at.epochMicros in since + 1..until.epochMicros }.sumOf { effect(it, account) }
}

private fun effect(item: FeedItem, account: AccountRef): Long = when (item) {
    is Operation -> when {
        item.account != account -> 0
        item.kind == Kind.INCOME -> item.amount.tenThousandths
        else -> -item.amount.tenThousandths
    }

    is Transfer -> when (account) {
        item.source.account -> -item.source.amount.tenThousandths
        item.target.account -> item.target.amount.tenThousandths
        else -> 0
    }

    is RecordedBalance -> 0
}

internal val FeedItem.planned: Boolean
    get() = at.day > NOW.day

internal val FeedItem.accounts: List<AccountRef>
    get() = when (this) {
        is Operation -> listOf(account)
        is Transfer -> listOf(source.account, target.account)
        is RecordedBalance -> listOf(account)
    }

internal val Account.ref get() = AccountRef(id, name, currency, icon)
