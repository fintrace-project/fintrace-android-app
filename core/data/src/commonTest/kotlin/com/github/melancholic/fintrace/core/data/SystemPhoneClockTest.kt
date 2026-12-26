package com.github.melancholic.fintrace.core.data

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Clock
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

@OptIn(ExperimentalCoroutinesApi::class)
class SystemPhoneClockTest {
    private var time = Instant.parse("2027-02-03T21:58:30.750Z")
    private var zone = TimeZone.of("Europe/Helsinki")
    private val clock = object : Clock {
        override fun now() = time
    }

    @Test
    fun `now is to the second at the phone's offset`() = runTest {
        val now = SystemPhoneClock(backgroundScope, clock) { zone }.now()

        assertEquals("2027-02-03T23:58:30+02:00", now.toString())
    }

    @Test
    fun `a picked date takes that date's offset`() = runTest {
        val summer = SystemPhoneClock(backgroundScope, clock) { zone }.at(LocalDateTime(2027, 7, 1, 12, 0))

        assertEquals("2027-07-01T12:00:00+03:00", summer.toString())
    }

    @Test
    fun `today moves at midnight and with the zone`() = runTest {
        val phone = SystemPhoneClock(backgroundScope, clock) { zone }
        assertEquals(LocalDate(2027, 2, 3), phone.today.value)

        time += 2.minutes
        advanceTimeBy(2.minutes)
        assertEquals(LocalDate(2027, 2, 4), phone.today.value)

        zone = TimeZone.of("America/New_York")
        advanceTimeBy(2.minutes)
        assertEquals(LocalDate(2027, 2, 3), phone.today.value)
    }
}
