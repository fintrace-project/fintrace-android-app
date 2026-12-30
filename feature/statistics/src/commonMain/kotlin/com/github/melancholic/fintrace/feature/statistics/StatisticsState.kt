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
import com.github.melancholic.fintrace.core.domain.Period
import com.github.melancholic.fintrace.core.domain.Ratio
import com.github.melancholic.fintrace.core.domain.Stopped
import com.github.melancholic.fintrace.core.domain.WeekdayAverages
import com.github.melancholic.fintrace.core.ui.FirstPull
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.YearMonth
import kotlinx.datetime.yearMonth
import kotlin.time.Duration
import kotlin.time.Instant

private const val TOP = 3
private const val MAIN_ACCOUNTS = 5

// What the phone holds for one pick, as it came; null: never fetched.
data class HeldAnswers(
    val cashFlow: Fetched<CashFlow>?,
    val sixMonths: Fetched<CashFlow>?,
    val balance: Fetched<BalanceHistory>?,
    val categories: Fetched<CategoryTotals>?,
    val accounts: Fetched<AccountBalances>?,
    val weekdays: Fetched<WeekdayAverages>?,
    val allTime: Fetched<CashFlow>? = null, // read for the first month alone, never asked for
    val lastHeld: Period.Dated? = null,
)

// What the page says in place of its cards.
sealed interface Instead {
    data class Pulling(
        val stage: FirstPull
    ) : Instead

    data object NoAccounts : Instead

    data object AccountsGone : Instead

    data class NotHeld(
        val why: Stopped,
        val goTo: Period.Dated?
    ) : Instead
}

data class NoEntries(
    val firstEntries: YearMonth?, // only where the period is before them
    val alone: Boolean, // no money either: there is nothing else to show
)

data class Age(
    val at: LocalDateTime,
    val ago: Duration,
)

data class ExpensesCard(
    val currency: String,
    val rows: List<ExpenseRow>, // those of categories the phone knows
    val empty: Boolean = rows.isEmpty(), // Core gave none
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
    val stopped: Stopped? = null, // why the last refresh left something out of date; null before the first ended
    val instead: Instead? = null,
    val noEntries: NoEntries? = null,
)

// [accounts] are all of the workspace's, [categories] its tree: the answers name both by id alone.
fun statisticsState(
    pick: StatisticsPick,
    answers: HeldAnswers,
    categories: CategoryTree,
    accounts: List<Account>,
    age: Age? = null,
    refreshing: Boolean = false,
    stopped: Stopped? = null,
    pulling: FirstPull? = null, // for a workspace not pulled yet
): StatisticsState {
    val cashFlow = answers.cashFlow?.value
    val sixMonths = answers.sixMonths?.value
    val balance = answers.balance?.value
    val totals = answers.categories?.value
    val weekdays = answers.weekdays?.value
    // The balance tells it: a period's cash flow may lack a rate while what is held has one.
    val blank = balance?.let { it.closing == null }
        ?: cashFlow?.total?.let { it.income == null && it.expenses == null && it.net == null }
    return StatisticsState(
        pick = pick,
        cashFlow = cashFlow,
        sixMonths = sixMonths,
        balance = balance,
        expenses = totals?.let { expensesOf(it, categories) },
        // The card leads to the page that lists them all.
        accounts = answers.accounts?.value?.let { accountsOf(it, accounts) }?.let { it.copy(rows = it.rows.take(MAIN_ACCOUNTS)) },
        weekdays = weekdays,
        withoutRate = listOfNotNull(
            cashFlow?.withoutRate,
            sixMonths?.withoutRate,
            balance?.withoutRate,
            totals?.withoutRate,
            weekdays?.withoutRate,
        ).flatten().distinct().sorted(),
        noRate = pick.accountCurrencies.takeIf { blank == true },
        age = age,
        withoutPending = pick.withoutPending(accounts),
        refreshing = refreshing,
        stopped = stopped,
        instead = insteadOf(pick, accounts, answers.any, answers.lastHeld, stopped, pulling),
        noEntries = noEntriesOf(pick.period, answers.cashFlow, answers.allTime, alone = answers.noMoney),
    )
}

private val HeldAnswers.any: Boolean
    get() = listOf(cashFlow, sixMonths, balance, categories, accounts, weekdays).any { it != null }

// For every statistics page: [held] is whether it has any of its answers, [lastHeld] where it could be read instead.
internal fun insteadOf(
    pick: StatisticsPick,
    accounts: List<Account>,
    held: Boolean,
    lastHeld: Period.Dated?,
    stopped: Stopped?,
    pulling: FirstPull?,
): Instead? = when {
    pulling != null -> Instead.Pulling(pulling)

    accounts.isEmpty() -> Instead.NoAccounts

    // Nothing is asked for them, so no answer would ever come.
    pick.filter.accounts.isNotEmpty() && pick.picked.isEmpty() -> Instead.AccountsGone

    stopped != null && !held -> Instead.NotHeld(stopped, lastHeld?.takeIf { it != pick.period })

    else -> null
}

// A page that does not ask for [cashFlow] gives [pulledAt]: one a pull has overtaken says nothing.
internal fun noEntriesOf(
    period: Period,
    cashFlow: Fetched<CashFlow>?,
    allTime: Fetched<CashFlow>?,
    alone: Boolean,
    pulledAt: Instant? = null,
): NoEntries? {
    if (cashFlow == null || !cashFlow.value.empty || (pulledAt != null && cashFlow.at < pulledAt)) return null
    val first = allTime?.value
        ?.takeIf { !it.empty && period is Period.Dated && period.last < it.from }
        ?.from?.yearMonth
    return NoEntries(first, alone)
}

// Zero everywhere in a held balance: a page of zeros says nothing more.
internal val HeldAnswers.noMoney: Boolean
    get() {
        val history = balance?.value ?: return false
        val none = Amount(0)
        return history.points.all { it.balance == none } &&
            history.byCurrency.all { it.total.amount == none } &&
            accounts?.value?.rows.orEmpty().all { it.balance.amount == none }
    }

// The branch's largest top categories.
private fun expensesOf(totals: CategoryTotals, tree: CategoryTree): ExpensesCard {
    val root = totals.rows.firstOrNull { it.parentId == null }?.id
    val top = totals.rows.filter { root != null && it.parentId == root }
    val rows = top
        .sortedByDescending { it.total.amount?.tenThousandths ?: Long.MIN_VALUE }
        .mapNotNull { row ->
            tree[row.id]?.let { ExpenseRow(row.id, it.name, it.icon, row.total.amount, row.total.ratio) }
        }
    return ExpensesCard(totals.currency, rows.take(TOP), empty = top.isEmpty())
}

fun accountsOf(balances: AccountBalances, accounts: List<Account>): AccountsCard {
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
