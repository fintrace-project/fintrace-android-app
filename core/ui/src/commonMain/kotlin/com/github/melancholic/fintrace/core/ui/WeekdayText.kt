package com.github.melancholic.fintrace.core.ui

import kotlinx.datetime.DayOfWeek

// 1 January 2024.
private const val A_MONDAY = 1_704_067_200L
private const val A_DAY = 86_400L

fun formatWeekday(day: DayOfWeek): String = formatUtc(A_MONDAY + day.ordinal * A_DAY, "cccc")

fun formatShortWeekday(day: DayOfWeek): String = formatUtc(A_MONDAY + day.ordinal * A_DAY, "ccc")
