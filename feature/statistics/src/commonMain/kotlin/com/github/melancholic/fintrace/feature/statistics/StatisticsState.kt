package com.github.melancholic.fintrace.feature.statistics

import com.github.melancholic.fintrace.core.domain.Account
import com.github.melancholic.fintrace.core.domain.AccountBalances
import com.github.melancholic.fintrace.core.domain.AccountId
import com.github.melancholic.fintrace.core.domain.Amount
import com.github.melancholic.fintrace.core.domain.BalanceHistory
import com.github.melancholic.fintrace.core.domain.CashFlow
import com.github.melancholic.fintrace.core.domain.CategoryId
import com.github.melancholic.fintrace.core.domain.CategoryTotals
import com.github.melancholic.fintrace.core.domain.CategoryTree
import com.github.melancholic.fintrace.core.domain.Fetched
import com.github.melancholic.fintrace.core.domain.Money
import com.github.melancholic.fintrace.core.domain.Ratio
import com.github.melancholic.fintrace.core.domain.WeekdayAverages
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlin.time.Duration

private const val TOP = 3

// What the phone holds for one pick, as it came; null: never fetched.
data class HeldAnswers(
    val cashFlow: Fetched<CashFlow>?,
    val sixMonths: Fetched<CashFlow>?,
    val balance: Fetched<BalanceHistory>?,
    val categories: Fetched<CategoryTotals>?,
    val accounts: Fetched<AccountBalances>?,
    val weekdays: Fetched<WeekdayAverages>?,
)

data class Age(
    val at: LocalDateTime,
    val ago: Duration,
)

data class ExpensesCard(
    val currency: String,
    val rows: List<ExpenseRow>,
)

data class ExpenseRow(
    val id: CategoryId,
    val name: String,
    val icon: String?,
    val amount: Amount?,
    val ratio: Ratio?, // of all expenses
)

data class AccountsCard(
    val asOf: LocalDate,
    val rows: List<AccountRow>,
)

data class AccountRow(
    val id: AccountId,
    val name: String,
    val icon: String?,
    val archived: Boolean,
    val balance: Money,
    val change: Amount?, // in its own currency
)

data class StatisticsState(
    val pick: StatisticsPick,
    val cashFlow: CashFlow?,
    val sixMonths: CashFlow?,
    val balance: BalanceHistory?,
    val expenses: ExpensesCard?,
    val accounts: AccountsCard?,
    val weekdays: WeekdayAverages?,
    val withoutRate: List<String>,
    val noRate: List<String>?, // no figure has a rate: the accounts' currencies to choose from
    val age: Age?,
    val withoutPending: Boolean,
    val refreshing: Boolean,
)

// [accounts] are all of the workspace's, [categories] its tree: the answers name both by id alone.
fun statisticsState(
    pick: StatisticsPick,
    answers: HeldAnswers,
    categories: CategoryTree,
    accounts: List<Account>,
    age: Age? = null,
    refreshing: Boolean = false,
): StatisticsState {
    val cashFlow = answers.cashFlow?.value
    val sixMonths = answers.sixMonths?.value
    val balance = answers.balance?.value
    val totals = answers.categories?.value
    val weekdays = answers.weekdays?.value
    val counted = accounts.filter { pick.filter.accounts.isEmpty() || it.id in pick.filter.accounts }
    // The balance tells it: a period's cash flow may lack a rate while what is held has one.
    val blank = balance?.let { it.closing == null }
        ?: cashFlow?.total?.let { it.income == null && it.expenses == null && it.net == null }
    return StatisticsState(
        pick = pick,
        cashFlow = cashFlow,
        sixMonths = sixMonths,
        balance = balance,
        expenses = totals?.let { expensesOf(it, categories) },
        accounts = answers.accounts?.value?.let { accountsOf(it, accounts) },
        weekdays = weekdays,
        withoutRate = listOfNotNull(
            cashFlow?.withoutRate,
            sixMonths?.withoutRate,
            balance?.withoutRate,
            totals?.withoutRate,
            weekdays?.withoutRate,
        ).flatten().distinct().sorted(),
        noRate = pick.accounts.map { it.currency }.distinct().sorted().takeIf { blank == true },
        age = age,
        withoutPending = counted.any { it.balance.waiting > 0 },
        refreshing = refreshing,
    )
}

// The branch's largest top categories.
private fun expensesOf(totals: CategoryTotals, tree: CategoryTree): ExpensesCard {
    val root = totals.rows.firstOrNull { it.parentId == null }?.id
    val rows = totals.rows
        .filter { root != null && it.parentId == root }
        .sortedByDescending { it.total.amount?.tenThousandths ?: Long.MIN_VALUE }
        .mapNotNull { row ->
            tree[row.id]?.let { ExpenseRow(row.id, it.name, it.icon, row.total.amount, row.total.ratio) }
        }
    return ExpensesCard(totals.currency, rows.take(TOP))
}

private fun accountsOf(balances: AccountBalances, accounts: List<Account>): AccountsCard {
    val rows = balances.rows.associateBy { it.id }
    return AccountsCard(
        balances.asOf,
        accounts.sortedBy { it.archived }.mapNotNull { account ->
            rows[account.id]?.let {
                AccountRow(account.id, account.name, account.icon, account.archived, it.balance, it.change)
            }
        },
    )
}
