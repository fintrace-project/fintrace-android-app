package com.github.melancholic.fintrace.core.domain

import kotlinx.coroutines.flow.StateFlow
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime

interface PhoneClock {
    fun now(): OccurredAt // to the second, at the phone's offset
    fun at(picked: LocalDateTime): OccurredAt // the offset of that date in the phone's zone
    val today: StateFlow<LocalDate> // moves at midnight and with the zone
}
