package com.github.melancholic.fintrace.feature.statistics

import com.github.melancholic.fintrace.core.domain.Account
import com.github.melancholic.fintrace.core.domain.Amount
import com.github.melancholic.fintrace.core.domain.CashFlow
import com.github.melancholic.fintrace.core.domain.Fetched
import com.github.melancholic.fintrace.core.domain.Flows
import com.github.melancholic.fintrace.core.domain.Period
import com.github.melancholic.fintrace.core.domain.Stopped
import com.github.melancholic.fintrace.core.ui.FirstPull
import kotlinx.datetime.YearMonth
import kotlinx.datetime.yearMonth

data class MonthRow(
    val month: YearMonth,
    val flows: Flows?, // null: no income or expenses; it may have transfers
)

data class MonthFigures(
    val currency: String,
    val rows: List<MonthRow>, // the newest first
)

data class MonthStatisticsState(
    val pick: StatisticsPick,
    val listed: Period, // a picked month lists its year
    val figures: MonthFigures?, // null: no answer
    val withoutRate: List<String> = emptyList(),
    val noRate: List<String>? = null, // as StatisticsState's
    val age: Age? = null,
    val withoutPending: Boolean = false,
    val refreshing: Boolean = false,
    val instead: Instead? = null,
    val noEntries: NoEntries? = null,
)

fun listedPeriod(picked: Period): Period = if (picked is Period.Month) Period.Year(picked.month.year) else picked

// [allTime] is the held answer of all time, read to tell where the entries begin.
fun monthStatisticsState(
    pick: StatisticsPick,
    answer: Fetched<CashFlow>?,
    allTime: Fetched<CashFlow>?,
    accounts: List<Account>,
    lastHeld: Period.Dated? = null,
    age: Age? = null,
    refreshing: Boolean = false,
    stopped: Stopped? = null,
    pulling: FirstPull? = null,
): MonthStatisticsState {
    val listed = listedPeriod(pick.period)
    val flow = answer?.value
    val blank = flow?.total?.let { it.income == null && it.expenses == null && it.net == null }
    return MonthStatisticsState(
        pick = pick,
        listed = listed,
        figures = flow?.let { MonthFigures(it.currency, rowsOf(it, listed, allTime?.value)) },
        withoutRate = flow?.withoutRate.orEmpty(),
        noRate = pick.accounts.map { it.currency }.distinct().sorted().takeIf { blank == true },
        age = age,
        withoutPending = accounts.any {
            (pick.filter.accounts.isEmpty() || it.id in pick.filter.accounts) && it.balance.waiting > 0
        },
        refreshing = refreshing,
        instead = insteadOf(pick, accounts, answer != null, lastHeld, stopped, pulling),
        noEntries = noEntriesOf(listed, HeldAnswers(answer, null, null, null, null, null, allTime)),
    )
}

private fun rowsOf(
    flow: CashFlow,
    listed: Period,
    allTime: CashFlow?
): List<MonthRow> {
    val first = allTime?.takeIf { !it.empty }?.from?.yearMonth
    return flow.months
        .map { MonthRow(it.month, it.flows.takeUnless(::nothingIn)) }
        // Empty months before the first entry: of all time all of them, of a year those known to be before it.
        .dropWhile { it.flows == null && (listed == Period.AllTime || (first != null && it.month < first)) }
        .reversed()
}

// Zero, not null: money without a rate is still an entry.
private fun nothingIn(flows: Flows): Boolean {
    val none = Amount(0)
    return flows.income == none && flows.expenses == none && flows.net == none
}
