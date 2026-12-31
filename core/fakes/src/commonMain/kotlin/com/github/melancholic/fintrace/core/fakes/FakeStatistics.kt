package com.github.melancholic.fintrace.core.fakes

import com.github.melancholic.fintrace.core.domain.Account
import com.github.melancholic.fintrace.core.domain.AccountBalances
import com.github.melancholic.fintrace.core.domain.AccountId
import com.github.melancholic.fintrace.core.domain.Amount
import com.github.melancholic.fintrace.core.domain.BalanceHistory
import com.github.melancholic.fintrace.core.domain.CashFlow
import com.github.melancholic.fintrace.core.domain.CategoryId
import com.github.melancholic.fintrace.core.domain.CategoryTotals
import com.github.melancholic.fintrace.core.domain.Chart
import com.github.melancholic.fintrace.core.domain.DailySpending
import com.github.melancholic.fintrace.core.domain.Fetched
import com.github.melancholic.fintrace.core.domain.Flows
import com.github.melancholic.fintrace.core.domain.Kind
import com.github.melancholic.fintrace.core.domain.Money
import com.github.melancholic.fintrace.core.domain.Period
import com.github.melancholic.fintrace.core.domain.Ratio
import com.github.melancholic.fintrace.core.domain.Statistics
import com.github.melancholic.fintrace.core.domain.StatisticsFilter
import com.github.melancholic.fintrace.core.domain.Stopped
import com.github.melancholic.fintrace.core.domain.SyncState
import com.github.melancholic.fintrace.core.domain.WeekdayAverages
import com.github.melancholic.fintrace.core.domain.WorkspaceId
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import kotlinx.datetime.plusMonth
import kotlinx.datetime.yearMonth
import kotlin.math.abs

// How much of Core's answers a scenario has on the phone.
internal enum class StatisticsCache {
    ALL,

    // As ALL, from a Core of 0.2.0.
    OLDER_CORE,

    // January 2027's page and December's cash flow, nothing under another filter.
    PARTLY,
}

private val TODAY = NOW.day
private val JANUARY = Period.Month(YearMonth(2027, 1))
private val DECEMBER = Period.Month(YearMonth(2026, 12))

private val HELD_PARTLY = setOf(
    Chart.CashFlow(JANUARY),
    Chart.SixMonths(JANUARY),
    Chart.Balance(JANUARY),
    Chart.Categories(JANUARY, Kind.EXPENSE),
    Chart.Accounts(JANUARY),
    Chart.Weekdays(JANUARY),
    Chart.Days(JANUARY),
    Chart.CashFlow(DECEMBER),
    Chart.SixMonths(DECEMBER),
)

// A dollar is ten elevenths of a euro: what a unit of each is worth, in elevenths of a dollar.
private val WORTH = mapOf("USD" to 10L, "EUR" to 11L)

// Core's statistics, worked out here from the fake history: the app itself does none of this arithmetic.
internal class FakeStatistics(
    private val books: StateFlow<List<Book>>,
    private val sync: StateFlow<SyncState>,
    private val cache: StatisticsCache,
) : Statistics {
    override fun totals(workspace: WorkspaceId) = books.map { all -> all.find { it.workspace.id == workspace }?.let(::totalsOf) }

    override fun cashFlow(
        workspace: WorkspaceId,
        period: Period,
        filter: StatisticsFilter
    ) = answer(workspace, Chart.CashFlow(period), filter) { cashFlowOf(period.bounds(TODAY)!!.from, period.bounds(TODAY)!!.to) }

    override fun sixMonths(
        workspace: WorkspaceId,
        period: Period,
        filter: StatisticsFilter
    ) = answer(workspace, Chart.SixMonths(period), filter) {
        val bounds = period.sixMonths(TODAY)!!
        cashFlowOf(bounds.from, bounds.to)
    }

    override fun balance(
        workspace: WorkspaceId,
        period: Period,
        filter: StatisticsFilter
    ) = answer(workspace, Chart.Balance(period), filter) { balanceOfPeriod(period) }

    override fun categories(
        workspace: WorkspaceId,
        period: Period,
        kind: Kind,
        filter: StatisticsFilter,
    ) = answer(workspace, Chart.Categories(period, kind), filter) { categoriesOf(period, kind) }

    override fun accounts(
        workspace: WorkspaceId,
        period: Period,
        filter: StatisticsFilter
    ) = answer(workspace, Chart.Accounts(period), filter) { accountsOf(period) }

    override fun weekdays(
        workspace: WorkspaceId,
        period: Period,
        filter: StatisticsFilter
    ) = answer(workspace, Chart.Weekdays(period), filter) { weekdaysOf(period) }

    override fun days(
        workspace: WorkspaceId,
        period: Period.Dated,
        filter: StatisticsFilter
    ) = answer(workspace, Chart.Days(period), filter) { daysOf(period) }

    override fun lastHeld(workspace: WorkspaceId, filter: StatisticsFilter): Flow<Period.Dated?> = books.map { all ->
        val book = all.pulled(workspace) ?: return@map null
        if (cache != StatisticsCache.PARTLY) return@map Period.Month(TODAY.yearMonth)
        HELD_PARTLY.filterIsInstance<Chart.CashFlow>()
            .filter { holds(book, it, filter) }
            .mapNotNull { it.period as? Period.Dated }
            .maxByOrNull { it.last }
    }

    override suspend fun refresh(
        workspace: WorkspaceId,
        filter: StatisticsFilter,
        charts: Set<Chart>
    ): Stopped? {
        val book = books.value.pulled(workspace)
        val missing = charts.filter { it.begun() }.any { book == null || !holds(book, it, filter) }
        return if (missing) sync.value.stopped ?: Stopped.Failed else null
    }

    private fun List<Book>.pulled(id: WorkspaceId) = find { it.workspace.id == id && it.workspace.pulledAt != null }

    private fun Chart.begun() = (if (this is Chart.SixMonths) period.sixMonths(TODAY) else period.bounds(TODAY)) != null

    private fun holds(
        book: Book,
        chart: Chart,
        filter: StatisticsFilter
    ): Boolean = cache != StatisticsCache.PARTLY ||
        (chart in HELD_PARTLY && filter.accounts.isEmpty() && book.targetOf(filter) == book.workspace.defaultCurrency)

    private fun <T> answer(
        workspace: WorkspaceId,
        chart: Chart,
        filter: StatisticsFilter,
        of: Answers.() -> T,
    ): Flow<Fetched<T>?> = books.map { all ->
        val book = all.pulled(workspace)?.takeIf { chart.begun() && holds(it, chart, filter) } ?: return@map null
        // As the last pass left the phone: an hour old where it was stopped.
        val at = sync.value.lastPassAt ?: book.workspace.pulledAt!!
        Fetched(Answers(book, filter, cache == StatisticsCache.OLDER_CORE).of(), at)
    }
}

// As core:data: the currency asked for only where an account of the workspace holds it.
private fun Book.targetOf(filter: StatisticsFilter): String =
    filter.currency?.takeIf { target -> accounts.any { !it.pending && it.currency == target } } ?: workspace.defaultCurrency

// Every answer for one workspace under one filter.
private class Answers(
    private val book: Book,
    private val filter: StatisticsFilter,
    private val olderCore: Boolean,
) {
    private val history = historyOf(book)

    // A pending account is one Core does not know yet.
    private val accounts = book.accounts.filter { !it.pending && (filter.accounts.isEmpty() || it.id in filter.accounts) }
    private val currencyOf = accounts.associate { it.id to it.currency }
    private val movements = history.movements.filter { it.account in currencyOf }
    private val ownCurrency = accounts.map { it.currency }.distinct().singleOrNull()
    private val currency = ownCurrency ?: book.targetOf(filter)

    // Null where there is money and none of it has a rate, which is not zero.
    private fun sum(money: List<Money>): Long? {
        val converted = money.mapNotNull { converted(it) }
        return if (converted.isEmpty() && money.any { it.amount.tenThousandths != 0L }) null else converted.sum()
    }

    private fun converted(money: Money): Long? {
        val value = money.amount.tenThousandths
        if (money.currency == currency) return value
        val from = WORTH[money.currency] ?: return null
        val to = WORTH[currency] ?: return null
        return divided(value * from, to * 100) * 100
    }

    private fun withoutRate(money: List<Money>): List<String> = money
        .filter { it.amount.tenThousandths != 0L && converted(it) == null }
        .map { it.currency }
        .distinct()
        .sorted()

    private fun Movement.money(amount: Long = this.amount) = Money(Amount(amount), currencyOf.getValue(account))

    private fun entries(
        from: LocalDate?,
        to: LocalDate,
        transfers: Boolean = false
    ) = movements.filter {
        (from == null || it.day >= from) && it.day <= to && (transfers || it.category != null)
    }

    private fun flows(entries: List<Movement>, ratio: Boolean): Flows {
        val (came, went) = entries.partition { it.amount > 0 }
        val income = sum(came.map { it.money() })
        val expenses = sum(went.map { it.money(-it.amount) })
        val net = sum(entries.map { it.money() })
        val kept = if (ratio && net != null && income != null && income != 0L) ratioOf(net, income) else null
        return Flows(income?.let(::Amount), expenses?.let(::Amount), net?.let(::Amount), kept)
    }

    fun cashFlowOf(from: LocalDate?, to: LocalDate): CashFlow {
        val entries = entries(from, to, filter.countsTransfers)
        val first = from ?: entries.minOfOrNull { it.day }?.let { LocalDate(it.year, it.month, 1) }
        val months = generateSequence(first?.yearMonth) { it.plusMonth() }.takeWhile { it <= to.yearMonth }.toList()
        return CashFlow(
            currency,
            withoutRate(entries.map { it.money() }),
            empty = entries.isEmpty(),
            from = first ?: to,
            total = flows(entries, ratio = !olderCore || ownCurrency != null),
            months = months.map { month ->
                CashFlow.Month(month, flows(entries.filter { it.day.yearMonth == month }, ratio = !olderCore))
            },
        )
    }

    // At the end of [day]. An account outside the history has its recorded balances alone.
    private fun held(account: Account, day: LocalDate): Money {
        val opening = history.opening[account.id]
        val value = if (opening != null) {
            val moved = history.movements.filter { it.account == account.id && it.day <= day }.sumOf { it.amount }
            (if (day >= HISTORY_START) opening else 0) + moved
        } else {
            book.balances
                .filter { it.account.id == account.id && !it.pending && it.at.day <= day }
                .maxByOrNull { it.at.epochMicros }
                ?.value?.tenThousandths ?: 0
        }
        return Money(Amount(value), account.currency)
    }

    private fun heldByCurrency(day: LocalDate): List<Money> = byCurrency(accounts.map { held(it, day) })

    private fun byCurrency(money: List<Money>): List<Money> = money
        .groupBy({ it.currency }, { it.amount.tenThousandths })
        .map { (currency, values) -> Money(Amount(values.sum()), currency) }
        .sortedBy { it.currency }

    // Of all time, the day of the first balance or entry.
    private fun startOf(period: Period, to: LocalDate): LocalDate = period.bounds(TODAY)!!.from
        ?: accounts.mapNotNull { account ->
            if (account.id in history.opening) {
                HISTORY_START
            } else {
                book.balances.filter { it.account.id == account.id && !it.pending }.minOfOrNull { it.at.day }
            }
        }.minOrNull()
        ?: to

    fun balanceOfPeriod(period: Period): BalanceHistory {
        val to = period.bounds(TODAY)!!.to
        val from = startOf(period, to)
        val points = if (period is Period.AllTime) {
            generateSequence(from.yearMonth) { it.plusMonth() }
                .takeWhile { it <= to.yearMonth }
                .map { LocalDate(it.year, it.month, 1) to minOf(it.lastDay, to) }
                .toList()
        } else {
            days(from, to).map { it to it }
        }
        val before = heldByCurrency(if (period is Period.Dated) period.before else from)
        val now = heldByCurrency(to)
        val opening = sum(before)
        val closing = sum(now)
        val change = if (opening != null && closing != null) closing - opening else null
        return BalanceHistory(
            currency,
            withoutRate(now),
            // Core's `from` of all time is its month's first day; the change is still measured from [from].
            if (period is Period.AllTime) LocalDate(from.year, from.month, 1) else from,
            points.map { (start, end) -> BalanceHistory.Point(start, sum(heldByCurrency(end))?.let(::Amount)) },
            closing?.let(::Amount),
            change?.let(::Amount),
            if (change != null && opening != null && opening != 0L) ratioOf(change, abs(opening)) else null,
            shares(now),
        )
    }

    private fun shares(held: List<Money>): List<BalanceHistory.Share> {
        val converted = held.map { converted(it) }
        val values = converted.filterNotNull()
        val total = values.sum()
        val mixed = values.any { it < 0 } && values.any { it > 0 }
        return held.mapIndexed { index, money ->
            val part = converted[index]
            BalanceHistory.Share(money, if (mixed || total == 0L || part == null) null else ratioOf(part, total))
        }
    }

    fun categoriesOf(period: Period, kind: Kind): CategoryTotals {
        val bounds = period.bounds(TODAY)!!
        val kinds = book.categories.filter { it.kind == kind }
        val ids = kinds.map { it.id }.toSet()
        val entries = entries(bounds.from, bounds.to).filter { it.category in ids }
        val parents = kinds.associate { it.id to it.parentId }
        val own = entries.groupBy { it.category!! }
        val subtrees = mutableMapOf<CategoryId, MutableList<Movement>>()
        entries.forEach { entry ->
            generateSequence(entry.category) { parents[it] }.forEach { subtrees.getOrPut(it) { mutableListOf() } += entry }
        }

        fun amountOf(of: List<Movement>) = sum(of.map { it.money(abs(it.amount)) })

        fun part(amount: Long?, of: Long?) = CategoryTotals.Part(
            amount?.let(::Amount),
            if (!olderCore && amount != null && of != null && of != 0L) ratioOf(amount, of) else null,
        )

        val rows = kinds.mapNotNull { category ->
            val subtree = subtrees[category.id] ?: return@mapNotNull null
            val total = amountOf(subtree)
            CategoryTotals.Row(
                category.id,
                category.parentId,
                part(total, category.parentId?.let { amountOf(subtrees.getValue(it)) }),
                own[category.id]?.let { part(amountOf(it), total) },
            )
        }
        return CategoryTotals(currency, withoutRate(entries.map { it.money() }), rows)
    }

    fun accountsOf(period: Period): AccountBalances {
        val to = period.bounds(TODAY)!!.to
        val before = (period as? Period.Dated)?.before?.takeUnless { olderCore }
        return AccountBalances(
            to,
            accounts.map { account ->
                val now = held(account, to)
                val change = before?.let { Amount(now.amount.tenThousandths - held(account, it).amount.tenThousandths) }
                AccountBalances.Row(account.id, now, change)
            },
        )
    }

    fun weekdaysOf(period: Period): WeekdayAverages {
        val to = period.bounds(TODAY)!!.to
        val entries = entries(period.bounds(TODAY)!!.from, to).filter { it.amount < 0 }
        val days = days(period.bounds(TODAY)!!.from ?: entries.minOfOrNull { it.day } ?: to, to)

        // To the cent when converted, to Core's four decimals in the accounts' own currency.
        fun average(of: List<Movement>, over: Int): Amount? {
            val total = sum(of.map { it.money(-it.amount) }) ?: return null
            val step = if (ownCurrency != null) 1L else 100L
            return Amount(divided(total, over * step) * step)
        }

        return WeekdayAverages(
            currency,
            withoutRate(entries.map { it.money() }),
            average(entries, days.size),
            DayOfWeek.entries.map { weekday ->
                val count = days.count { it.dayOfWeek == weekday }
                val spent = entries.filter { it.day.dayOfWeek == weekday }
                WeekdayAverages.Weekday(weekday, count, if (count == 0) null else average(spent, count))
            },
        )
    }

    fun daysOf(period: Period.Dated): DailySpending {
        val to = period.bounds(TODAY)!!.to
        val entries = entries(period.first, to).filter { it.amount < 0 }
        val byDay = entries.groupBy { it.day }
        return DailySpending(
            currency,
            withoutRate(entries.map { it.money() }),
            days(period.first, to).map { day ->
                val spent = byDay[day].orEmpty().map { it.money(-it.amount) }
                val apart = if (withoutRate(spent).isEmpty()) emptyList() else byCurrency(spent)
                DailySpending.Day(day, sum(spent)?.let(::Amount), apart)
            },
        )
    }

    private fun days(from: LocalDate, to: LocalDate) = generateSequence(from) { it.plus(1, DateTimeUnit.DAY) }
        .takeWhile { it <= to }
        .toList()
}

// A half goes away from zero.
private fun divided(value: Long, by: Long): Long {
    val half = if (abs(value % by) * 2 >= abs(by)) 1 else 0
    return value / by + if ((value < 0) == (by < 0)) half else -half
}

// Digit by digit: twelve-digit amounts times ten thousand do not fit a Long.
private fun ratioOf(part: Long, whole: Long): Ratio {
    val by = abs(whole)
    var result = abs(part) / by
    var rest = abs(part) % by
    repeat(4) {
        rest *= 10
        result = result * 10 + rest / by
        rest %= by
    }
    if (rest * 2 >= by) result++
    return Ratio(if ((part < 0) == (whole < 0)) result else -result)
}
