package com.github.melancholic.fintrace.core.fakes

import com.github.melancholic.fintrace.core.domain.AccountId
import com.github.melancholic.fintrace.core.domain.CategoryId
import com.github.melancholic.fintrace.core.domain.Kind
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth

// The mocks' history for the statistics, August 2026 to the fakes' today. Its own: the ledger's entries are others.

private const val CARD = "Card"
private const val CASH = "Cash"
private const val SAVINGS = "Savings"

internal val HISTORY_START = LocalDate(2026, 8, 1)

// [amount] is signed, in the account's own currency. A transfer's leg has no category.
internal data class Movement(
    val day: LocalDate,
    val account: AccountId,
    val amount: Long,
    val category: CategoryId?,
)

internal class History(
    val opening: Map<AccountId, Long>, // held from HISTORY_START
    val movements: List<Movement>,
)

private val NONE = History(emptyMap(), emptyList())

// Only a book with the mocks' three accounts has it.
internal fun historyOf(book: Book): History {
    val accounts = book.accounts.associate { it.name to it.id }
    val card = accounts[CARD] ?: return NONE
    val cash = accounts[CASH] ?: return NONE
    val savings = accounts[SAVINGS] ?: return NONE
    val ids = mapOf(CARD to card, CASH to cash, SAVINGS to savings)

    fun categoryOf(name: String, kind: Kind): CategoryId {
        fun named(wanted: String) = book.categories.find { it.name == wanted && it.kind == kind }
        // A ledger without the mocks' category: coffee is food's own, anything else goes to Others.
        val found = named(name) ?: (if (name == "Coffee") named("Food") else null) ?: named("Others")
        return checkNotNull(found).id
    }

    val movements = mutableListOf<Movement>()

    fun on(month: YearMonth, day: Int) = LocalDate(month.year, month.month, day)

    fun spent(
        month: YearMonth,
        day: Int,
        category: String,
        units: Long,
        account: String = CARD
    ) {
        movements += Movement(on(month, day), ids.getValue(account), -units(units).tenThousandths, categoryOf(category, Kind.EXPENSE))
    }

    fun salary(
        month: YearMonth,
        day: Int,
        units: Long
    ) {
        movements += Movement(on(month, day), card, units(units).tenThousandths, categoryOf("Salary", Kind.INCOME))
    }

    fun transfer(
        day: LocalDate,
        from: AccountId,
        to: AccountId,
        sent: Long,
        received: Long = sent
    ) {
        movements += Movement(day, from, -units(sent).tenThousandths, category = null)
        movements += Movement(day, to, units(received).tenThousandths, category = null)
    }

    // What each month spends over the 1040 it always does, on the 16th.
    listOf(
        YearMonth(2026, 8) to 680L,
        YearMonth(2026, 9) to 810L,
        YearMonth(2026, 10) to 600L,
        YearMonth(2026, 11) to 1_270L,
        YearMonth(2026, 12) to 1_340L,
    ).forEach { (month, clothes) ->
        transfer(on(month, 1), card, cash, 40)
        salary(month, 4, 2_000)
        spent(month, 2, "Rent", 600)
        spent(month, 3, "Transport", 30, CASH)
        spent(month, 5, "Groceries", 80)
        spent(month, 7, "Restaurants", 40)
        spent(month, 10, "Coffee", 5, CASH)
        spent(month, 12, "Groceries", 70)
        spent(month, 14, "Health", 30)
        spent(month, 16, "Clothes", clothes)
        spent(month, 19, "Subscriptions", 15)
        spent(month, 21, "Groceries", 75)
        spent(month, 24, "Coffee", 5, CASH)
        spent(month, 27, "Restaurants", 50)
        spent(month, 28, "Groceries", 40)
    }
    salary(YearMonth(2026, 12), 18, 600)

    // January day by day, as the mocks list it.
    val january = YearMonth(2027, 1)
    transfer(on(january, 1), card, cash, 100)
    salary(january, 4, 2_000)
    listOf(1 to 45L, 8 to 28L, 15 to 36L, 17 to 42L, 24 to 55L, 29 to 31L)
        .forEach { (day, units) -> spent(january, day, "Restaurants", units) }
    listOf(3 to 62L, 6 to 38L, 9 to 71L, 16 to 66L, 20 to 41L, 23 to 58L, 30 to 10L, 31 to 45L)
        .forEach { (day, units) -> spent(january, day, "Groceries", units) }
    listOf(13 to 34L, 27 to 33L).forEach { (day, units) -> spent(january, day, "Groceries", units, CASH) }
    listOf(4 to 60L, 16 to 12L, 30 to 5L).forEach { (day, units) -> spent(january, day, "Transport", units, CASH) }
    listOf(5 to 4L, 11 to 4L, 22 to 5L).forEach { (day, units) -> spent(january, day, "Coffee", units, CASH) }
    listOf(12 to 30L, 26 to 22L).forEach { (day, units) -> spent(january, day, "Health", units) }
    listOf(9 to 85L, 23 to 40L).forEach { (day, units) -> spent(january, day, "Clothes", units) }
    spent(january, 2, "Rent", 600)
    spent(january, 19, "Subscriptions", 15)
    transfer(on(january, 31), card, savings, sent = 100, received = 110)

    // The running month as the mocks' ledger has it, without what is pending or planned.
    val february = YearMonth(2027, 2)
    salary(february, 1, 2_000)
    spent(february, 1, "Restaurants", 20, CASH)
    spent(february, 2, "Groceries", 35)
    transfer(on(february, 2), card, cash, 100)
    spent(february, 3, "Transport", 5, CASH)
    spent(february, 3, "Restaurants", 15, CASH)
    spent(february, 3, "Groceries", 40)

    return History(
        opening = mapOf(
            card to units(640).tenThousandths,
            cash to units(337).tenThousandths,
            savings to units(1_100).tenThousandths,
        ),
        movements,
    )
}
