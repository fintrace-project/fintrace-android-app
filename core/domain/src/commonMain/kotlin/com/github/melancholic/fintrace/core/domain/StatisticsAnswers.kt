package com.github.melancholic.fintrace.core.domain

import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth

// An answer's amounts are in its `currency`: the accounts' own when they share one, else converted. A null amount had
// no rate, which is not zero. `withoutRate` names the currencies with money that some amount leaves out.
// A null ratio or change is one Core did not give, and an older Core gives fewer: its line is left out.

data class CashFlow(
    val currency: String,
    val withoutRate: List<String>,
    val empty: Boolean, // no entry in it, whatever its currency
    val from: LocalDate, // of all time, the first month with an entry
    val total: Flows,
    val months: List<Month>, // every one, the oldest first
) {
    data class Month(
        val month: YearMonth,
        val flows: Flows
    )
}

data class Flows(
    val income: Amount?,
    val expenses: Amount?, // a magnitude, as `income`
    val net: Amount?, // signed
    val netRatio: Ratio?, // of the income, negative when more was spent; null without income
)

data class BalanceHistory(
    val currency: String,
    val withoutRate: List<String>,
    val from: LocalDate,
    val points: List<Point>,
    val closing: Amount?,
    val change: Amount?, // from the end of the day before the period; of all time, from its first day
    val changeRatio: Ratio?, // null also when it started from zero
    val byCurrency: List<Share>,
) {
    // At the end of the day; of all time, at the end of the month starting on it.
    data class Point(
        val start: LocalDate,
        val balance: Amount?
    )

    data class Share(
        val total: Money, // in its own currency
        val ratio: Ratio?, // null for all where some are debts and some savings
    )
}

data class CategoryTotals(
    val currency: String,
    val withoutRate: List<String>,
    val rows: List<Row>, // the branch's root too; none for a category with nothing in it
) {
    data class Row(
        val id: CategoryId,
        val parentId: CategoryId?,
        val total: Part, // with its subcategories, of its parent's total
        val self: Part?, // of its own total; null when nothing was put into the category itself
    )

    data class Part(
        val amount: Amount?,
        val ratio: Ratio?
    )
}

data class AccountBalances(
    val asOf: LocalDate,
    val rows: List<Row>, // those picked, or every one, the archived too
) {
    data class Row(
        val id: AccountId,
        val balance: Money, // in its own currency
        val change: Amount?
    )
}

data class WeekdayAverages(
    val currency: String,
    val withoutRate: List<String>,
    val perDay: Amount?, // of every day of the period: a weekday is marked against it
    val weekdays: List<Weekday>, // all seven, Monday first
) {
    data class Weekday(
        val weekday: DayOfWeek,
        val days: Int, // how many the period had so far; with none, the average means nothing
        val average: Amount?,
    )
}

// Transfers are never in it, also with one account picked.
data class DailySpending(
    val currency: String,
    val withoutRate: List<String>,
    val days: List<Day>, // every one up to the day it was fetched, the oldest first
) {
    data class Day(
        val day: LocalDate,
        val spent: Amount?,
        val apart: List<Money> = emptyList(), // each currency's own, where `spent` leaves one of them out
    )
}
