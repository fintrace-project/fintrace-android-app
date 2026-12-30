package com.github.melancholic.fintrace.feature.statistics

import com.github.melancholic.fintrace.core.domain.Account
import com.github.melancholic.fintrace.core.domain.Amount
import com.github.melancholic.fintrace.core.domain.CashFlow
import com.github.melancholic.fintrace.core.domain.DailySpending
import com.github.melancholic.fintrace.core.domain.Fetched
import com.github.melancholic.fintrace.core.domain.Period
import com.github.melancholic.fintrace.core.domain.Stopped
import com.github.melancholic.fintrace.core.domain.WeekdayAverages
import com.github.melancholic.fintrace.core.ui.FirstPull
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus
import kotlinx.datetime.yearMonth
import kotlin.time.Instant

data class HabitsAnswers(
    val days: Fetched<DailySpending>?,
    val weekdays: Fetched<WeekdayAverages>?,
    // The three below are read, never asked for.
    val cashFlow: Fetched<CashFlow>? = null,
    val allTime: Fetched<CashFlow>? = null,
    val lastHeld: Period.Dated? = null, // only one this page has an answer of
)

sealed interface DayState {
    // [level] is 0 for nothing spent, then 1 to 4 by quartile.
    data class Spent(
        val amount: Amount,
        val level: Int
    ) : DayState

    data object NoRate : DayState

    data object NotCome : DayState

    // Come since the answer was fetched.
    data object NotHeld : DayState
}

data class SpendingDay(
    val date: LocalDate,
    val state: DayState
)

data class Spending(
    val currency: String,
    val days: List<SpendingDay>, // every one of the month or year
)

data class HabitsState(
    val pick: StatisticsPick,
    val daysOf: Period.Dated, // what the heatmap shows: of all time, one of its years
    val spending: Spending?,
    val weekdays: WeekdayAverages?,
    val earlier: Period.Year? = null, // of all time alone
    val later: Period.Year? = null,
    val withoutRate: List<String> = emptyList(),
    val noRate: List<String>? = null, // no figure has a rate: the accounts' currencies to choose from
    val age: Age? = null,
    val withoutPending: Boolean = false,
    val refreshing: Boolean = false,
    val stopped: Stopped? = null,
    val instead: Instead? = null,
    val noEntries: NoEntries? = null,
)

internal val Fetched<CashFlow>.firstYear: Int? get() = value.takeIf { !it.empty }?.from?.year

// The year the heatmap shows of all time: the one asked for, the latest unless one is, none before [first].
internal fun shownYear(
    chosen: Int?,
    today: LocalDate,
    first: Int?
): Int = (chosen ?: today.year).coerceAtLeast(first?.coerceAtMost(today.year) ?: Int.MIN_VALUE).coerceAtMost(today.year)

// The web's rule: cuts at the quarters of the days with spending, compared and counted only.
internal fun spendingDays(
    period: Period.Dated,
    answer: DailySpending,
    today: LocalDate
): List<SpendingDay> {
    val none = Amount(0)
    val held = answer.days.associateBy { it.day }
    val spent = answer.days.mapNotNull { it.spent }.filter { it > none }.sorted()
    val cuts = if (spent.isEmpty()) emptyList() else (1..3).map { spent[(spent.size - 1) * it / 4] }
    return generateSequence(period.first) { it.plus(DatePeriod(days = 1)) }
        .takeWhile { it <= period.last }
        .map { date ->
            val day = held[date]
            val amount = day?.spent
            val state = when {
                date > today -> DayState.NotCome
                day == null -> DayState.NotHeld
                amount == null -> DayState.NoRate
                else -> DayState.Spent(amount, if (amount > none) 1 + cuts.count { amount > it } else 0)
            }
            SpendingDay(date, state)
        }
        .toList()
}

// [year] is the one of all time to show, [pulledAt] the open workspace's.
fun habitsState(
    pick: StatisticsPick,
    answers: HabitsAnswers,
    accounts: List<Account>,
    year: Int = pick.today.year,
    age: Age? = null,
    refreshing: Boolean = false,
    stopped: Stopped? = null,
    pulling: FirstPull? = null,
    pulledAt: Instant? = null,
): HabitsState {
    val days = answers.days?.value
    val weekdays = answers.weekdays?.value
    val first = answers.allTime?.firstYear
    val allTime = pick.period is Period.AllTime
    val daysOf = pick.period as? Period.Dated ?: Period.Year(shownYear(year, pick.today, first))
    val shown = (daysOf as? Period.Year)?.year?.takeIf { allTime }
    val counted = accounts.filter { pick.filter.accounts.isEmpty() || it.id in pick.filter.accounts }
    // An earlier year with neither keeps the cards: the arrows are the way back.
    val held = days != null || weekdays != null || (shown != null && shown != pick.today.year)
    val blank = weekdays?.let { it.perDay == null }
        ?: days?.days?.let { all -> all.any { it.spent == null } && all.all { it.spent == null || it.spent == Amount(0) } }
    val withoutRate = (days?.withoutRate.orEmpty() + weekdays?.withoutRate.orEmpty()).distinct().sorted()
    return HabitsState(
        pick = pick,
        daysOf = daysOf,
        spending = days?.let { Spending(it.currency, spendingDays(daysOf, it, pick.today)) },
        weekdays = weekdays,
        earlier = shown?.takeIf { first == null || it > first }?.let { Period.Year(it - 1) },
        later = shown?.takeIf { it < pick.today.year }?.let { Period.Year(it + 1) },
        withoutRate = withoutRate,
        noRate = pick.accounts.map { it.currency }.distinct().sorted().takeIf { blank == true },
        age = age,
        withoutPending = counted.any { it.balance.waiting > 0 },
        refreshing = refreshing,
        stopped = stopped,
        instead = insteadOf(pick, accounts, held, answers.lastHeld, stopped, pulling),
        noEntries = noEntriesOf(pick.period, answers, pulledAt),
    )
}

// This page does not ask for the cash flow, so one that a pull has overtaken says nothing.
private fun noEntriesOf(
    period: Period,
    answers: HabitsAnswers,
    pulledAt: Instant?
): NoEntries? {
    val cashFlow = answers.cashFlow ?: return null
    if (!cashFlow.value.empty || (pulledAt != null && cashFlow.at < pulledAt)) return null
    val first = answers.allTime?.value
        ?.takeIf { !it.empty && period is Period.Dated && period.last < it.from }
        ?.from?.yearMonth
    return NoEntries(first, alone = true)
}
