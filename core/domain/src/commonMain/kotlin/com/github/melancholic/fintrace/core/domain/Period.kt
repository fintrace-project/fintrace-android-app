package com.github.melancholic.fintrace.core.domain

import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlinx.datetime.minus
import kotlinx.datetime.minusMonth
import kotlinx.datetime.plusMonth
import kotlinx.datetime.yearMonth

private const val MONTHS_BEFORE = 5

// What the statistics are read for.
sealed interface Period {
    // The days to ask Core for, none after today; null for a period not begun.
    fun bounds(today: LocalDate): Bounds?

    // Ends with the period's last month, or with the current one while the period runs.
    fun sixMonths(today: LocalDate): Bounds? = bounds(today)?.let {
        Bounds(it.to.yearMonth.minus(MONTHS_BEFORE, DateTimeUnit.MONTH).firstDay, it.to)
    }

    sealed interface Dated : Period {
        val first: LocalDate

        // After today while the period runs. An answer is kept under it: under the capped day it would be lost at midnight.
        val last: LocalDate

        // The day whose closing balance a change is measured from.
        val before: LocalDate get() = first.minus(1, DateTimeUnit.DAY)

        fun previous(): Dated

        fun next(today: LocalDate): Dated? // null: not begun

        override fun bounds(today: LocalDate): Bounds? = if (first > today) null else Bounds(first, minOf(last, today))
    }

    data class Month(
        val month: YearMonth
    ) : Dated {
        override val first get() = month.firstDay
        override val last get() = month.lastDay

        override fun previous() = Month(month.minusMonth())

        override fun next(today: LocalDate) = Month(month.plusMonth()).takeIf { it.first <= today }
    }

    data class Year(
        val year: Int
    ) : Dated {
        override val first get() = LocalDate(year, 1, 1)
        override val last get() = LocalDate(year, 12, 31)

        override fun previous() = Year(year - 1)

        override fun next(today: LocalDate) = Year(year + 1).takeIf { it.first <= today }
    }

    data object AllTime : Period {
        override fun bounds(today: LocalDate) = Bounds(null, today)
    }
}

// Both days are in it.
data class Bounds(
    val from: LocalDate?, // null: Core starts at the first entry or balance
    val to: LocalDate,
)
