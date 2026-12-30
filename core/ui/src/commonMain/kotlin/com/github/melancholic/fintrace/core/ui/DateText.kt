package com.github.melancholic.fintrace.core.ui

import androidx.compose.runtime.Composable
import com.github.melancholic.fintrace.core.ui.resources.Res
import com.github.melancholic.fintrace.core.ui.resources.day_today
import com.github.melancholic.fintrace.core.ui.resources.day_today_long
import com.github.melancholic.fintrace.core.ui.resources.day_yesterday
import com.github.melancholic.fintrace.core.ui.resources.day_yesterday_long
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.UtcOffset
import kotlinx.datetime.YearMonth
import kotlinx.datetime.minus
import kotlinx.datetime.toInstant
import org.jetbrains.compose.resources.stringResource

// A day within a line of text: "Today", "3 Feb".
@Composable
fun shortDay(date: LocalDate, today: LocalDate): String = when (namedDay(date, today)) {
    NamedDay.TODAY -> stringResource(Res.string.day_today)
    NamedDay.YESTERDAY -> stringResource(Res.string.day_yesterday)
    null -> format(date, "dMMM", today)
}

// A day as a heading: "Today, 3 February", "Monday 1 February".
@Composable
fun dayHeading(date: LocalDate, today: LocalDate): String = when (namedDay(date, today)) {
    NamedDay.TODAY -> stringResource(Res.string.day_today_long, format(date, "dMMMM", today))
    NamedDay.YESTERDAY -> stringResource(Res.string.day_yesterday_long, format(date, "dMMMM", today))
    null -> format(date, "EEEEdMMMM", today)
}

// The date alone, whatever today is called: "10 Feb".
fun formatDate(date: LocalDate, today: LocalDate): String = format(date, "dMMM", today)

// A month on its own: "January 2027", and "Jan".
fun formatMonth(month: YearMonth): String = format(month, "yMMMM")

// The L form is the month named on its own, which some languages write unlike the one in a date.
fun formatShortMonth(month: YearMonth): String = format(month, "LLL")

private fun format(month: YearMonth, skeleton: String) =
    formatUtc(LocalDateTime(month.firstDay, LocalTime(0, 0)).toInstant(UtcOffset.ZERO).epochSeconds, skeleton)

fun formatTime(at: LocalDateTime): String = formatUtc(at.toInstant(UtcOffset.ZERO).epochSeconds, if (phoneUses24Hours()) "Hm" else "hm")

internal enum class NamedDay { TODAY, YESTERDAY }

internal fun namedDay(date: LocalDate, today: LocalDate): NamedDay? = when (date) {
    today -> NamedDay.TODAY
    today.minus(DatePeriod(days = 1)) -> NamedDay.YESTERDAY
    else -> null
}

// The year is said only when it is not this one.
internal fun skeletonFor(
    date: LocalDate,
    today: LocalDate,
    skeleton: String
) = if (date.year == today.year) skeleton else "y$skeleton"

private fun format(
    date: LocalDate,
    skeleton: String,
    today: LocalDate
) = formatUtc(
    LocalDateTime(date, LocalTime(0, 0)).toInstant(UtcOffset.ZERO).epochSeconds,
    skeletonFor(date, today, skeleton),
)

// By the platform's own formatter in the app's language, in UTC: the date and time given are already local.
internal expect fun formatUtc(epochSeconds: Long, skeleton: String): String
