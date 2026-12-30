package com.github.melancholic.fintrace.core.fakes

import com.github.melancholic.fintrace.core.domain.AccountId
import com.github.melancholic.fintrace.core.domain.AccountRef
import com.github.melancholic.fintrace.core.domain.Amount
import com.github.melancholic.fintrace.core.domain.AnchorId
import com.github.melancholic.fintrace.core.domain.CategoryContent
import com.github.melancholic.fintrace.core.domain.CategoryId
import com.github.melancholic.fintrace.core.domain.CategoryRef
import com.github.melancholic.fintrace.core.domain.InitialBalance
import com.github.melancholic.fintrace.core.domain.Kind
import com.github.melancholic.fintrace.core.domain.OperationContent
import com.github.melancholic.fintrace.core.domain.OperationId
import com.github.melancholic.fintrace.core.domain.Refusal
import com.github.melancholic.fintrace.core.domain.RefusedWrite
import com.github.melancholic.fintrace.core.domain.SessionState
import com.github.melancholic.fintrace.core.domain.Stopped
import com.github.melancholic.fintrace.core.domain.SyncState
import com.github.melancholic.fintrace.core.domain.SystemCategory
import com.github.melancholic.fintrace.core.domain.Transfer
import com.github.melancholic.fintrace.core.domain.User
import com.github.melancholic.fintrace.core.domain.WorkspaceStatus
import com.github.melancholic.fintrace.core.domain.Write
import com.github.melancholic.fintrace.core.domain.WriteId
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

internal val USER = User(id = fakeId(space = 9, number = 1), username = "user", name = "Test User", email = "user@example.com")

internal enum class CreationEnd { DONE, REFUSED, PARTIAL, NO_ANSWER }

internal enum class ImportEnd { DONE, REFUSED, OFFLINE, SIGN_IN_NEEDED, TOO_LARGE, UNKNOWN }

internal class Dataset(
    val books: List<Book>,
    val session: SessionState = SessionState.SignedIn(USER, expired = false),
    val sync: SyncState = SyncState(lastPassAt = NOW.instant),
    val refused: List<RefusedWrite> = emptyList(),
    val creationEnd: CreationEnd = CreationEnd.DONE,
    val importEnd: ImportEnd = ImportEnd.DONE,
    val listed: Boolean = true, // Core's list was fetched at least once
    val opened: Boolean = true, // the first book is the open workspace
    val openTakes: Duration = Duration.ZERO,
    val statistics: StatisticsCache = StatisticsCache.ALL,
)

internal fun datasetOf(scenario: Scenario): Dataset {
    val anHourAgo = NOW.instant - 1.hours
    return when (scenario) {
        Scenario.ORDINARY -> Dataset(ordinaryBooks())

        Scenario.CREATION_REFUSED -> Dataset(ordinaryBooks(), creationEnd = CreationEnd.REFUSED)

        Scenario.CREATION_PARTIAL -> Dataset(ordinaryBooks(), creationEnd = CreationEnd.PARTIAL)

        Scenario.CREATION_NO_ANSWER -> Dataset(ordinaryBooks(), creationEnd = CreationEnd.NO_ANSWER)

        Scenario.IMPORT_REFUSED -> Dataset(ordinaryBooks(), importEnd = ImportEnd.REFUSED)

        Scenario.IMPORT_OFFLINE -> Dataset(ordinaryBooks(), importEnd = ImportEnd.OFFLINE)

        Scenario.IMPORT_TOO_LARGE -> Dataset(ordinaryBooks(), importEnd = ImportEnd.TOO_LARGE)

        Scenario.IMPORT_UNKNOWN -> Dataset(ordinaryBooks(), importEnd = ImportEnd.UNKNOWN)

        Scenario.EMPTY -> Dataset(listOf(emptyBook(space = 1)))

        Scenario.FIRST_PULL -> Dataset(
            listOf(BookBuilder(1, "Personal", pulledAt = null).build()),
            sync = SyncState(SyncState.Activity.PULLING),
        )

        Scenario.PENDING -> Dataset(
            listOf(Household().apply { addPending() }.book.build(), emptyBook(space = 2)),
            sync = SyncState(waiting = 4, stopped = Stopped.Offline, lastPassAt = anHourAgo),
        )

        Scenario.REFUSED -> refusedDataset()

        Scenario.LONG_TEXT -> Dataset(listOf(longBook()))

        Scenario.MANY_ACCOUNTS -> Dataset(
            listOf(manyAccountsBook(), emptyBook(space = 2)),
            sync = SyncState(waiting = 2, stopped = Stopped.Offline, lastPassAt = anHourAgo),
        )

        Scenario.ARCHIVED -> Dataset(listOf(archivedBook()))

        Scenario.SIGNED_OUT -> Dataset(
            listOf(BookBuilder(1, "Personal", pulledAt = null).build()),
            session = SessionState.SignedOut,
            sync = SyncState(),
        )

        Scenario.SIGN_IN_EXPIRED -> Dataset(
            listOf(Household().book.build(), emptyBook(space = 2)),
            session = SessionState.SignedIn(USER, expired = true),
            sync = SyncState(stopped = Stopped.SignInNeeded, lastPassAt = anHourAgo),
            importEnd = ImportEnd.SIGN_IN_NEEDED,
        )

        Scenario.FAILED -> Dataset(
            ordinaryBooks(),
            sync = SyncState(stopped = Stopped.Failed, lastPassAt = anHourAgo),
        )

        Scenario.MISSING_RATE -> Dataset(
            listOf(
                Household()
                    .apply { book.balance(book.account("Trip fund", "GEL", "icon.finance.wallet"), units(300), daysAgo(62)) }
                    .book.build(),
                emptyBook(space = 2),
            ),
        )

        Scenario.CLOCK_AHEAD -> Dataset(
            listOf(
                Household().apply { book.balance(savings, units(1_500), daysAgo(0), pending = true) }.book.build(),
                emptyBook(space = 2),
            ),
            sync = SyncState(waiting = 1, stopped = Stopped.ClockAhead(12.minutes), lastPassAt = anHourAgo),
        )

        Scenario.WORKSPACES -> Dataset(threeBooks(), opened = false)

        Scenario.UNLISTED -> Dataset(
            emptyList(),
            sync = SyncState(SyncState.Activity.PULLING),
            listed = false,
            opened = false,
        )

        Scenario.UNLISTED_OFFLINE -> Dataset(
            emptyList(),
            sync = SyncState(stopped = Stopped.Offline),
            listed = false,
            opened = false,
        )

        Scenario.NO_WORKSPACES -> Dataset(emptyList(), opened = false)

        Scenario.NOT_FETCHED -> Dataset(
            unfetchedBooks(),
            sync = SyncState(SyncState.Activity.PULLING),
            opened = false,
        )

        Scenario.NOT_FETCHED_OFFLINE -> Dataset(
            unfetchedBooks(),
            sync = SyncState(stopped = Stopped.Offline),
            opened = false,
        )

        Scenario.SYNCING -> {
            val books = listOf(Household().book.build()) + unfetchedBooks().drop(1)
            Dataset(
                books,
                sync = SyncState(SyncState.Activity.PULLING, pulled = SyncState.Progress(1, 3, books[1].workspace.id)),
                opened = false,
            )
        }

        Scenario.IMPORTING -> {
            val (personal, holiday, household) = threeBooks()
            val importing = holiday.workspace.copy(status = WorkspaceStatus.IMPORTING, pulledAt = null, writable = false)
            Dataset(
                listOf(personal, BookBuilder(2, "Holiday").build().copy(workspace = importing), household),
                opened = false,
            )
        }

        Scenario.GONE -> goneDataset()

        Scenario.UNLISTED_SIGN_IN -> Dataset(
            emptyList(),
            session = SessionState.SignedIn(USER, expired = true),
            sync = SyncState(stopped = Stopped.SignInNeeded),
            listed = false,
            opened = false,
        )

        Scenario.SYNCING_ONE -> {
            val books = listOf(Household().book.build()) + unfetchedBooks().drop(1)
            Dataset(
                books,
                sync = SyncState(SyncState.Activity.PULLING, pulled = SyncState.Progress(0, 1, books[1].workspace.id)),
                opened = false,
            )
        }

        Scenario.SLOW_OPEN -> Dataset(threeBooks(), opened = false, openTakes = 5.seconds)

        Scenario.STATISTICS -> Dataset(statisticsBooks())

        Scenario.STATISTICS_OFFLINE -> Dataset(
            statisticsBooks(),
            sync = SyncState(stopped = Stopped.Offline, lastPassAt = anHourAgo),
            statistics = StatisticsCache.PARTLY,
        )

        Scenario.STATISTICS_OLDER_CORE -> Dataset(statisticsBooks(), statistics = StatisticsCache.OLDER_CORE)

        Scenario.STATISTICS_NO_RATE -> Dataset(
            statisticsBooks().map { it.copy(workspace = it.workspace.copy(defaultCurrency = "GEL")) },
        )
    }
}

private fun statisticsBooks(): List<Book> {
    val household = Household()
    val book = household.book
    book.category("Coffee", Kind.EXPENSE, "icon.food.coffee", household.food)
    listOf(
        "Rent" to "icon.home.rent",
        "Clothes" to "icon.shopping.clothes",
        "Health" to "icon.health.medical",
        "Subscriptions" to "icon.online.subscriptions",
    ).forEach { (name, icon) -> book.category(name, Kind.EXPENSE, icon, book.expense) }
    return listOf(book.build(), emptyBook(space = 2))
}

// An active, a new and an archived workspace.
private fun threeBooks() = listOf(
    Household().book.build(),
    emptyBook(space = 2),
    BookBuilder(3, "Household", WorkspaceStatus.ARCHIVED).systemCategories().build(),
)

private fun unfetchedBooks() = listOf(
    BookBuilder(1, "Personal", pulledAt = null).build(),
    BookBuilder(2, "Holiday", WorkspaceStatus.NEW, pulledAt = null, defaultCurrency = "USD").build(),
    BookBuilder(3, "Household", WorkspaceStatus.ARCHIVED, pulledAt = null).build(),
)

private fun goneDataset(): Dataset {
    val (personal, holiday) = threeBooks()
    val gone = holiday.copy(workspace = holiday.workspace.copy(gone = true, writable = false))
    val write = Write.RecordBalance(
        AnchorId(fakeId(space = 3, number = 5)),
        AccountId(fakeId(space = 3, number = 1)),
        units(180),
        daysAgo(6),
    )
    val refused = RefusedWrite(
        WriteId(1),
        gone.workspace,
        write,
        madeAt = NOW.instant - 1.hours,
        Refusal("NOT_FOUND", emptySet(), traceId = "trace-1"),
        waitsFor = null,
        waiting = 0,
    )
    return Dataset(
        listOf(personal, gone),
        sync = SyncState(refused = 1, lastPassAt = NOW.instant),
        refused = listOf(refused),
        opened = false,
    )
}

private fun ordinaryBooks() = listOf(Household().book.build(), emptyBook(space = 2))

private fun emptyBook(space: Int) = BookBuilder(
    space,
    if (space == 1) "Personal" else "Holiday",
    WorkspaceStatus.NEW,
    firstWriteClosesImport = true,
).systemCategories().build()

private fun leg(account: AccountRef, amount: Long) = Transfer.Leg(account, units(amount))

private class Household(
    status: WorkspaceStatus = WorkspaceStatus.ACTIVE
) {
    val book = BookBuilder(1, "Personal", status).systemCategories()
    val card = book.account("Card", "EUR", "icon.finance.card")
    val cash = book.account("Cash", "EUR", "icon.finance.cash")
    val savings = book.account("Savings", "USD", "icon.finance.savings")
    val food: CategoryRef
    val groceries: CategoryRef

    init {
        food = book.category("Food", Kind.EXPENSE, icon = null, book.expense)
        groceries = book.category("Groceries", Kind.EXPENSE, "icon.food.groceries", food)
        val restaurants = book.category("Restaurants", Kind.EXPENSE, "icon.food.restaurant", food)
        val transport = book.category("Transport", Kind.EXPENSE, "icon.transport.public-transport", book.expense)
        val salary = book.category("Salary", Kind.INCOME, "icon.work.salary", book.income)

        book.balance(card, units(500), daysAgo(62))
        book.balance(cash, units(100), daysAgo(62))
        book.balance(savings, units(1_000), daysAgo(62))
        listOf(33, 2).forEach { book.entry(Kind.INCOME, card, salary, units(2_000), daysAgo(it)) }
        (1..60 step 4).forEach { book.entry(Kind.EXPENSE, card, groceries, units(40), daysAgo(it, hour = 18)) }
        (3..60 step 7).forEach { book.entry(Kind.EXPENSE, cash, transport, units(10), daysAgo(it, hour = 8)) }
        (6..60 step 14).forEach { book.entry(Kind.EXPENSE, card, restaurants, units(30), daysAgo(it, hour = 20), "With friends") }
        listOf(50, 20).forEach { book.transfer(leg(card, 100), leg(cash, 100), daysAgo(it, hour = 12), "1.000000") }
        book.transfer(leg(card, 200), leg(savings, 220), daysAgo(30, hour = 12), "1.100000")
        book.balance(cash, units(200), daysAgo(5, hour = 21))
        book.entry(Kind.EXPENSE, card, transport, units(60), daysAgo(-7), "Monthly pass")
    }

    fun addPending() {
        book.entry(Kind.EXPENSE, card, groceries, units(20), daysAgo(0), pending = true)
        book.transfer(leg(card, 50), leg(cash, 50), daysAgo(0), rate = null, pending = true)
        val travel = book.account("Travel card", "EUR", icon = null, pending = true)
        book.balance(travel, units(100), daysAgo(0), pending = true)
        book.balance(savings, units(1_250), daysAgo(0), pending = true)
    }
}

private fun manyAccountsBook(): Book {
    val book = BookBuilder(1, "Personal").systemCategories()
    val groceries = book.category("Groceries", Kind.EXPENSE, "icon.food.groceries", book.expense)

    // Opened with [opening], last used [days] ago for [amount].
    fun account(
        name: String,
        icon: String,
        opening: Long,
        days: Int,
        amount: Long,
        currency: String = "EUR",
    ): AccountRef {
        val account = book.account(name, currency, icon)
        book.balance(account, units(opening), daysAgo(62))
        book.entry(Kind.EXPENSE, account, groceries, units(amount), daysAgo(days))
        return account
    }

    val card = account("Card for everyday spending and the shared household bills", "icon.finance.card", 1_900, days = 3, amount = 60)
    val cash = account("Cash", "icon.finance.cash", 150, days = 1, amount = 10)
    account("Investment account", "icon.finance.account", 1_250_010, days = 4, amount = 10)
    account("Mortgage on the flat, shared", "icon.finance.account", -124_500, days = 5, amount = 500)
    account("Savings for the new roof and the windows", "icon.finance.savings", 48_500, days = 10, amount = 100, currency = "USD")
    account("Travel card", "icon.finance.card", 340, days = 20, amount = 30)
    account("Coin jar", "icon.finance.wallet", 65, days = 30, amount = 5)
    account("Business account", "icon.finance.wallet", 2_250, days = 40, amount = 50, currency = "USD")
    book.entry(Kind.EXPENSE, card, groceries, units(20), daysAgo(0), pending = true)
    book.transfer(leg(card, 50), leg(cash, 50), daysAgo(0), rate = null, pending = true)
    return book.build()
}

private fun refusedDataset(): Dataset {
    val household = Household()
    val book = household.book
    val closed = book.category("Subscriptions", Kind.EXPENSE, icon = null, book.expense, archived = true)
    val coffee = book.category("Coffee", Kind.EXPENSE, "icon.food.coffee", book.expense)
    val home = book.build()
    val travel = AccountId(fakeId(space = 3, number = 1))

    fun expense(
        number: Int,
        account: AccountId,
        category: CategoryRef,
        amount: Long
    ) = Write.CreateOperation(
        OperationId(fakeId(space = 3, number)),
        OperationContent(account, category.id, Kind.EXPENSE, units(amount), daysAgo(0), comment = null),
    )

    fun refused(
        seq: Long,
        write: Write,
        code: String,
        field: String? = null,
        waitsFor: Long? = null,
        waiting: Int = 0,
    ) = RefusedWrite(
        WriteId(seq),
        home.workspace,
        write,
        madeAt = NOW.instant - 1.hours,
        Refusal(code, setOfNotNull(field), traceId = "trace-$seq"),
        waitsFor?.let(::WriteId),
        waiting,
    )

    val account = Write.CreateAccount(travel, "Travel card", "EUR", icon = null, InitialBalance(units(100), daysAgo(0)))
    // Changed here, deleted elsewhere.
    val gone = expense(6, household.card.id, coffee, 4).let { Write.ReviseOperation(it.id, it.content) }
    // A category refused, with what was made inside it.
    val expenses = home.categories.first { it.system == SystemCategory.EXPENSE_ROOT }.id
    val pets = Write.CreateCategory(
        CategoryId(fakeId(space = 3, number = 7)),
        Kind.EXPENSE,
        CategoryContent(expenses, "Pets", icon = null),
    )
    val litter = Write.CreateCategory(
        CategoryId(fakeId(space = 3, number = 8)),
        Kind.EXPENSE,
        CategoryContent(pets.id, "Litter", icon = null),
    )
    val balance = Write.RecordBalance(
        AnchorId(fakeId(space = 3, number = 5)),
        household.cash.id,
        units(180),
        daysAgo(6),
    )
    return Dataset(
        listOf(home, emptyBook(space = 2)),
        sync = SyncState(refused = 9, lastPassAt = NOW.instant),
        refused = listOf(
            refused(1, account, "VALIDATION_FAILED", field = "name", waiting = 2),
            refused(2, expense(2, travel, household.groceries, 20), "NOT_FOUND", waitsFor = 1),
            refused(3, expense(3, travel, household.groceries, 30), "NOT_FOUND", waitsFor = 1),
            refused(4, expense(4, household.card.id, closed, 10), "CATEGORY_ARCHIVED"),
            refused(5, gone, "NOT_FOUND"),
            refused(6, pets, "VALIDATION_FAILED", field = "name", waiting = 2),
            refused(7, litter, "NOT_FOUND", waitsFor = 6, waiting = 1),
            refused(8, expense(9, household.card.id, CategoryRef(litter.id, "Litter", icon = null), 15), "NOT_FOUND", waitsFor = 7),
            refused(9, balance, "ANCHOR_ORDER"),
        ),
    )
}

private const val NAME_LENGTH = 60
private const val COMMENT_LENGTH = 255
private const val LARGEST = 9_999_999_999_999_900 // 999,999,999,999.99

private fun long(start: String, length: Int = NAME_LENGTH) = "$start ".repeat(length).take(length).replace(Regex(" $"), ".")

private fun longBook(): Book {
    val book = BookBuilder(1, long("Personal workspace")).systemCategories()
    val card = book.account(long("Card for everyday spending"), "EUR", "icon.finance.card")
    val cash = book.account(long("Cash"), "EUR", "icon.finance.cash")
    val savings = book.account("Savings".repeat(9).take(NAME_LENGTH), "USD", icon = null)
    val categories = (1..40).map { book.category(long("Groceries $it"), Kind.EXPENSE, "icon.food.groceries", book.expense) }
    val income = book.category(long("Salary"), Kind.INCOME, "icon.work.salary", book.income)
    val largest = Amount(LARGEST)

    book.balance(card, Amount(-LARGEST), daysAgo(40))
    book.balance(cash, units(0), daysAgo(40))
    book.balance(savings, largest, daysAgo(40))
    book.entry(Kind.INCOME, cash, income, largest, daysAgo(3), long("Comment", COMMENT_LENGTH))
    book.entry(Kind.EXPENSE, savings, categories.first(), Amount(LARGEST - 10_000), daysAgo(2), long("Comment", COMMENT_LENGTH))
    book.transfer(Transfer.Leg(savings, units(1)), Transfer.Leg(cash, units(1)), daysAgo(1), "1.000000")
    return book.build()
}

private fun archivedBook(): Book {
    val household = Household(WorkspaceStatus.ARCHIVED)
    val book = household.book
    val old = book.account("Old card", "EUR", "icon.finance.card", archived = true)
    book.balance(old, units(0), daysAgo(62))
    book.category("Subscriptions", Kind.EXPENSE, icon = null, book.expense, archived = true)
    return book.build()
}
